package com.gzx.maidmining.ai;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.*;
import com.gzx.maidmining.item.EntityMaidArea;
import com.gzx.maidmining.world.AutoReturn;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** 服务端行为。大脑重建时继续原进度，只有任务、站、区域或设置改变才重新建单。 */
public class MineBehavior extends Behavior<EntityMaid> {
    public static final int DEFAULT_DEPTH = 40, DEFAULT_UP = 0;
    public static final String NBT_DEPTH = "maidmining_depth", NBT_UP = "maidmining_up";
    private static final double REACH_SQR = 9.5D;
    private static final int BREAK_INTERVAL = 3, TORCH_EVERY = 8;
    private enum Mode { CLEAR, ORE, AUTO }
    private enum Phase { MINE, RETURN_FULL, UNLOAD, RECALLED, WAIT_SITE, RETURN_DONE, SMELT, DONE }

    private record Job(String dimension, BlockPos station, BlockPos min, BlockPos max, Mode mode,
                       int bottom, int top, int tier) {
        static Job read(ServerLevel level, EntityMaid maid) {
            var tag = maid.getPersistentData();
            Mode mode = MaidMining.isAutoTask(maid) ? Mode.AUTO :
                    tag.getInt("maidmining_mode") == 1 ? Mode.ORE : Mode.CLEAR;
            BlockPos[] area = mode == Mode.AUTO ? null : EntityMaidArea.bounds(maid);
            if (mode != Mode.AUTO && area == null) return null;
            int down = tag.contains(NBT_DEPTH) ? Math.clamp(tag.getInt(NBT_DEPTH), 1, 256) : DEFAULT_DEPTH;
            int up = Math.clamp(tag.getInt(NBT_UP), 0, 128);
            int bottom = level.getMinBuildHeight(), top = level.getMaxBuildHeight()-1;
            if (mode == Mode.CLEAR) {
                bottom = Math.max(bottom, area[1].getY() - down + 1);
                top = Math.min(top, area[1].getY() + up);
            }
            return new Job(StationAssign.dimension(level), StationAssign.station(maid),
                    area == null ? null : area[0], area == null ? null : area[1], mode, bottom, top,
                    tag.getInt("maidmining_ore_tier"));
        }

        boolean contains(BlockPos pos) {
            return pos.getY() >= bottom && pos.getY() <= top && (min == null ||
                    (pos.getX() >= min.getX() && pos.getX() <= max.getX()
                     && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()));
        }
    }

    private static final Map<UUID, Progress> PROGRESS = new HashMap<>();
    private record Cell(String dimension, BlockPos pos) {}
    private record Claim(UUID owner, long expires) {}
    private static final Map<Cell, Claim> CLAIMS = new HashMap<>();

    private static final class Progress {
        Job job;
        final BlockPos[] bounds;
        Phase phase = Phase.MINE;
        final Set<BlockPos> remaining = new LinkedHashSet<>();
        final Set<BlockPos> deferred = new LinkedHashSet<>();
        final Map<BlockPos, Long> skipUntil = new HashMap<>();
        final Set<BlockPos> stairCells = new HashSet<>();
        final LinkedHashSet<BlockPos> stairFill = new LinkedHashSet<>();
        final List<BlockPos> stairPath = new ArrayList<>();
        int stairIndex = -1, stairWaitTicks;
        long cursor;
        int layer, waitTicks, mined, heartbeat, idle, full, smeltIdle, stationWait, returnTicks;
        long nextScan, nextAction, lastActive = Long.MIN_VALUE, nextMove;
        BlockPos target, lastGoal, autoSpot, wander;
        String lastReason = "";
        double closest = Double.MAX_VALUE;
        boolean held, scanned, needsTool, oreTarget;
        ItemStack tool = ItemStack.EMPTY;

        Progress(Job job, EntityMaid maid) {
            this.job = job;
            bounds = job.min == null ? null : new BlockPos[]{job.min, job.max};
            layer = job.top;
            if (job.mode == Mode.AUTO && AutoReturn.expected(maid, job.station)) {
                AutoReturn.requireReturn(maid);
                autoSpot = AutoReturn.read(maid, job.station);
                phase = AutoReturn.recalled(maid) ? Phase.RECALLED
                        : autoSpot == null ? Phase.WAIT_SITE : Phase.RETURN_FULL;
            }
            if (job.mode == Mode.CLEAR) {
                stairCells.addAll(stairKeepSet(maid, bounds, job.bottom, stairPath));
            }
        }
    }

    public MineBehavior() { super(Map.of()); }
    @Override protected boolean checkExtraStartConditions(ServerLevel l, EntityMaid m) { return true; }
    @Override protected boolean canStillUse(ServerLevel l, EntityMaid m, long time) { return true; }

    public static int remainingCount(EntityMaid maid) {
        Progress p = PROGRESS.get(maid.getUUID());
        return p == null ? -1 : p.remaining.size();
    }
    public static String status(EntityMaid maid) {
        Progress p = PROGRESS.get(maid.getUUID());
        if (p == null) return "未开始";
        return switch (p.phase) {
            case RECALLED -> "已召回，等待复工";
            case WAIT_SITE -> "返程点缺失，用御币重派";
            case DONE -> "已完工";
            case RETURN_FULL, RETURN_DONE -> "回站中";
            case UNLOAD -> p.lastReason.isEmpty() ? "卸货中" : p.lastReason;
            case SMELT -> p.lastReason.isEmpty() ? "熔炼中" : p.lastReason;
            case MINE -> !p.lastReason.isEmpty() ? p.lastReason : switch (p.job.mode) {
                case AUTO -> "自主采矿";
                case ORE -> "找矿 " + p.remaining.size() + " 格";
                case CLEAR -> "Y=" + p.layer + " 本层剩 " + p.remaining.size() + " 格";
            };
        };
    }
    public static void clearAll() { PROGRESS.clear(); CLAIMS.clear(); PlacedTracker.clear(); }
    public static void forgetMaid(UUID uuid, int entityId) {
        PROGRESS.remove(uuid);
        CLAIMS.values().removeIf(c -> c.owner.equals(uuid));
    }
    /** 仅清理计划和寻路。返程记录由实际换站、换任务或成功落地清理。 */
    public static void forceRefresh(EntityMaid maid) {
        forgetMaid(maid.getUUID(), maid.getId());
        maid.getNavigation().stop();
        maid.getPersistentData().remove("maidmining_done_reset");
    }

    public static boolean recall(EntityMaid maid, BlockPos station) {
        if (!(maid.level() instanceof ServerLevel level) || !StationAssign.boundTo(maid, station)
                || !(level.getBlockEntity(station) instanceof com.gzx.maidmining.block.MiningStationBlockEntity be))
            return false;
        // 落点确认前不改任务、工牌和返程记录。
        BlockPos landing = findLanding(level, maid, station, null, true);
        if (landing == null) return false;
        boolean pending = StationAssign.hasPendingBadge(maid);
        boolean direct = !pending && maid.getPersistentData().getBoolean(EntityMaidArea.DIRECT);
        if (be.isAutoStation() && !direct) {
            // 在原地兑现新工牌，避免首次工牌轮询把召回等待当成新任务清除。
            if (pending || StationAssign.station(maid) == null || !MaidMining.isAutoTask(maid))
                StationAssign.assignAuto(maid, station);
            AutoReturn.recall(maid, station);
            forceRefresh(maid);
        } else if (!be.isAutoStation() && (pending || StationAssign.station(maid) == null)) {
            // 从自主站切到普通站时也要先停下原任务，再把女仆移到新站。
            StationAssign.bind(maid, station);
            if (pending) maid.getPersistentData().remove(EntityMaidArea.DIRECT);
        }
        return land(maid, landing);
    }

    private static boolean claimed(Progress p, BlockPos pos, EntityMaid maid, long now) {
        Claim claim = CLAIMS.get(new Cell(p.job.dimension, pos));
        return claim != null && claim.expires > now && !claim.owner.equals(maid.getUUID());
    }
    private static void release(Progress p, EntityMaid maid) {
        if (p.target != null) {
            CLAIMS.computeIfPresent(new Cell(p.job.dimension, p.target),
                    (k,v) -> v.owner.equals(maid.getUUID()) ? null : v);
        }
        p.target = null;
        p.oreTarget = false;
        p.waitTicks = 0;
        p.closest = Double.MAX_VALUE;
        p.lastGoal = null;
    }
    private static void idle(EntityMaid maid, Progress p, String reason) {
        if (!reason.equals(p.lastReason) || p.heartbeat % 300 == 0) {
            MaidMining.debug("[诊断] {} {} pos={} phase={} 剩={} 半径={}", maid.getUUID(), reason,
                    maid.blockPosition(), p.phase, p.remaining.size(), maid.getRestrictRadius());
        }
        p.lastReason = reason;
    }

    /** TLM 每 40 tick 在同一次调用中先重算范围再检查越界。仅在采矿工作时段覆盖。 */
    public static void restoreWorkRange(EntityMaid maid) {
        if (!(maid.level() instanceof ServerLevel level)) return;
        Progress p = PROGRESS.get(maid.getUUID());
        if (p == null || p.job.station == null || p.phase == Phase.DONE
                || p.lastActive < level.getGameTime() - 40 || !MaidMining.isMiningTask(maid)
                || !maid.isHomeModeEnable() || maid.getScheduleDetail() != Activity.WORK
                || !StationAssign.local(maid) || StationAssign.paused(maid)) return;
        applyRange(maid, p.job);
    }
    private static void applyRange(EntityMaid maid, Job job) {
        BlockPos station = job.station;
        int radius = 256;
        if (job.min != null) {
            double x = Math.max(Math.abs(station.getX()-job.min.getX()), Math.abs(station.getX()-job.max.getX()));
            double z = Math.max(Math.abs(station.getZ()-job.min.getZ()), Math.abs(station.getZ()-job.max.getZ()));
            double y = Math.max(Math.abs(station.getY()-job.bottom), Math.abs(station.getY()-job.top));
            radius = Math.max(radius, (int)Math.ceil(Math.sqrt(x*x+y*y+z*z)) + 8);
        }
        if (!station.equals(maid.getRestrictCenter()) || maid.getRestrictRadius() < radius) {
            maid.restrictTo(station, radius);
        }
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        long now = level.getGameTime();
        if (!MaidMining.isMiningTask(maid)) return;
        if (StationAssign.paused(maid)) {
            Progress stopped = PROGRESS.get(maid.getUUID());
            if (stopped != null) {
                release(stopped, maid);
                stopped.lastActive = Long.MIN_VALUE;
            }
            maid.getNavigation().stop();
            return;
        }
        Job job = Job.read(level, maid);
        UUID id = maid.getUUID();
        Progress p = PROGRESS.get(id);
        if (job == null) {
            if (p != null) forceRefresh(maid);
            return;
        }
        // 同一自主站调整矿种时只撤销旧目标，保留卸货计时、回程点和等待状态。
        if (p != null && job.mode == Mode.AUTO && p.job.mode == Mode.AUTO
                && p.job.dimension.equals(job.dimension) && Objects.equals(p.job.station, job.station)
                && p.job.tier != job.tier) {
            release(p, maid);
            p.remaining.clear();
            p.skipUntil.clear();
            p.nextScan = 0;
            p.job = job;
            if (p.phase == Phase.MINE) maid.getNavigation().stop();
        }
        if (p == null || !p.job.equals(job)
                || (job.mode == Mode.AUTO && p.phase == Phase.MINE && AutoReturn.pending(maid))) {
            if (p != null) forceRefresh(maid);
            p = new Progress(job, maid);
            PROGRESS.put(id, p);
        }
        p.heartbeat++;
        if (p.phase == Phase.DONE) return; // 等待重新派活
        if (p.heartbeat % 200 == 1) {
            CLAIMS.values().removeIf(c -> c.expires <= now);
            p.skipUntil.values().removeIf(expiry -> expiry <= now);
        }
        p.lastActive = now;
        if (job.station != null && p.heartbeat % 40 == 1) {
            if (!maid.isHomeModeEnable()) maid.setHomeModeEnable(true);
            var schedule = maid.getSchedulePos();
            if (schedule != null && !job.station.equals(schedule.getWorkPos())) schedule.setWorkPos(job.station);
            applyRange(maid, job);
        }
        if (job.mode == Mode.AUTO) {
            if (p.phase == Phase.WAIT_SITE || p.phase == Phase.RECALLED) {
                maid.getNavigation().stop();
                return;
            }
            if (p.phase == Phase.MINE && !AutoReturn.near(maid.blockPosition(), job.station)) {
                AutoReturn.leaveStation(maid);
            }
        }
        if (p.phase == Phase.MINE && StationStorage.bagFull(maid)) {
            if (job.station == null) {
                release(p, maid);
                maid.getNavigation().stop();
                idle(maid, p, "背包已满，请腾空或绑定工作站");
                return;
            }
            beginReturn(level, maid, p, true);
            return;
        }
        if (p.phase != Phase.MINE) {
            handleStation(level, maid, p, now);
            return;
        }
        if (!MiningTask.hasPickaxe(maid)) {
            idle(maid, p, "主手缺镐");
            return;
        }
        if (!ItemStack.isSameItemSameComponents(p.tool, maid.getMainHandItem())) {
            if (!p.tool.isEmpty()) {
                release(p,maid);
                p.remaining.clear();
                p.skipUntil.clear();
                p.nextScan = p.nextAction = p.cursor = 0;
                p.scanned = p.needsTool = false;
                p.layer = job.top;
                maid.getNavigation().stop();
            }
            p.tool = maid.getMainHandItem().copy();
        }
        if (maid.isMaidInSittingPose()) maid.setInSittingPose(false);
        if (maid.tickCount % 20 == 0) {
            if (maid.isOnFire()) maid.clearFire();
            maid.setAirSupply(maid.getMaxAirSupply());
        }
        BlockPos here = maid.blockPosition();
        if (AutoReturn.near(here, job.station) && p.heartbeat % 40 == 0) {
            unload(level, maid, job.station);
        }
        if (job.mode == Mode.ORE && !inFootprint(here, p.bounds)) {
            BlockPos center = new BlockPos((job.min.getX()+job.max.getX())/2, here.getY(),
                    (job.min.getZ()+job.max.getZ())/2);
            walk(maid, p, center, now, "进区");
            return;
        }
        // 等扫尾复扫时，仍应补上刚挖掉的最后一级台阶。
        if (job.mode == Mode.CLEAR && p.heartbeat % 10 == 0 && fillStairStep(level, maid, p)) {
            p.nextAction = Math.max(p.nextAction, now + 3);
            return;
        }
        if (now < p.nextAction) return;
        // 拾取不会中断已有的采矿路径或回站状态。
        if (p.target == null && maid.getNavigation().isDone() && p.heartbeat % 20 == 0
                && !StationStorage.bagNearlyFull(maid) && CollectItems.step(level, maid)) return;

        if (p.target != null && p.oreTarget && level.hasChunkAt(p.target)) {
            var current = level.getBlockState(p.target);
            if (!OreHunter.isOre(current) || !OreHunter.passTier(current,job.tier)) {
                p.remaining.remove(p.target);
                p.skipUntil.put(p.target, now+200);
                release(p,maid);
                maid.getNavigation().stop();
                return;
            }
        }
        if (p.target != null && (!mayBreak(level, maid, p.target) || claimed(p,p.target,maid,now))) {
            p.remaining.remove(p.target);
            release(p, maid);
        }
        if (p.target == null) {
            if (job.mode == Mode.CLEAR) {
                if (!prepareLayer(level, maid, p)) return;
            } else if (now >= p.nextScan) {
                scan(level, maid, p, now);
            }
            BlockPos best = pick(level, maid, p, now);
            if (best == null && job.mode == Mode.AUTO && !p.held) {
                best = probe(level, maid, p, now);
            }
            if (best == null) {
                noTarget(level, maid, p, now);
                return;
            }
            p.target = best;
            p.oreTarget = job.mode != Mode.CLEAR && OreHunter.isOre(level.getBlockState(best));
            p.lastReason = "";
            p.idle = 0;
            p.wander = null;
        }
        CLAIMS.put(new Cell(job.dimension, p.target), new Claim(id, now + 100));
        workTarget(level, maid, p, now);
    }

    /** 按层、分批建单。没有加载的格子稍后重试，避免把未扫描区域报告成完工。 */
    private static boolean prepareLayer(ServerLevel level, EntityMaid maid, Progress p) {
        if (!p.remaining.isEmpty()) return true;
        Job job = p.job;
        long width = (long) job.max.getZ() - job.min.getZ() + 1;
        long count = width * ((long) job.max.getX() - job.min.getX() + 1);
        int budget = 4096;
        while (p.layer >= job.bottom && budget-- > 0) {
            if (p.cursor >= count) {
                if (!p.remaining.isEmpty()) return true;
                p.layer--;
                p.cursor = 0;
                continue;
            }
            BlockPos pos = new BlockPos(job.min.getX() + (int)(p.cursor / width), p.layer,
                    job.min.getZ() + (int)(p.cursor % width));
            if (!level.hasChunkAt(pos)) {
                if (!p.remaining.isEmpty()) return true;
                idle(maid, p, "等待矿区加载");
                p.nextAction = level.getGameTime() + 40;
                return false;
            }
            p.cursor++;
            BlockState st = level.getBlockState(pos);
            if (p.stairCells.contains(pos)) {
                if (isStableStep(st)) continue;
                p.stairFill.add(pos);
            }
            if (mayBreak(level, maid, pos)) p.remaining.add(pos);
        }
        if (!p.remaining.isEmpty()) return true;
        if (p.layer < job.bottom) {
            if (!p.scanned) {
                p.scanned = true;
                p.needsTool = false;
                p.skipUntil.clear();
                p.deferred.clear();
                p.layer = job.top;
                p.cursor = 0;
                p.nextAction = level.getGameTime() + 10;
            } else if (p.needsTool && p.deferred.isEmpty()) {
                idle(maid,p,"镐等级不足，请换镐");
                p.needsTool = false;
                p.layer = job.top;
                p.cursor = 0;
                p.nextAction = level.getGameTime()+200;
            } else if (!p.deferred.isEmpty()) {
                p.deferred.removeIf(pos -> level.hasChunkAt(pos) && !mayBreak(level, maid, pos));
                if (!p.deferred.isEmpty()) {
                    p.remaining.addAll(p.deferred);
                    p.deferred.clear();
                    idle(maid, p, "扫尾暂不可达 " + p.remaining.size() + " 格");
                    p.nextAction = level.getGameTime() + 200;
                }
            } else {
                beginReturn(level, maid, p, false);
            }
        }
        return false;
    }

    private static void scan(ServerLevel level, EntityMaid maid, Progress p, long now) {
        boolean auto = p.job.mode == Mode.AUTO;
        p.remaining.clear();
        p.needsTool = false;
        for (BlockPos ore : OreHunter.scan(level, maid.blockPosition(), auto ? 20 : 32, p.bounds, p.job.tier)) {
            if (mayBreak(level, maid, ore)) p.remaining.add(ore);
        }
        p.nextScan = now + (p.remaining.isEmpty() ? 60 : 40);
        MaidMining.debug("[找矿] {} 模式={} 目标={}", maid.getUUID(), p.job.mode, p.remaining.size());
    }

    private static BlockPos pick(ServerLevel level, EntityMaid maid, Progress p, long now) {
        BlockPos best = null;
        double score = Double.MAX_VALUE;
        p.held = false;
        var it = p.remaining.iterator();
        // 暂时占用与永久不可挖分开；别人放弃后仍可继续。
        while (it.hasNext()) {
            BlockPos pos = it.next();
            if (!level.hasChunkAt(pos)) { p.held = true; continue; }
            if (!mayBreak(level, maid, pos)) {
                it.remove();
                continue;
            }
            if (claimed(p, pos, maid, now)) { p.held = true; continue; }
            if (p.skipUntil.getOrDefault(pos, 0L) > now) continue;
            double cost = pos.distSqr(maid.blockPosition());
            if (p.job.mode != Mode.CLEAR) {
                var st = level.getBlockState(pos);
                if (!OreHunter.isOre(st) || !OreHunter.passTier(st, p.job.tier)) {
                    it.remove();
                    continue;
                }
                cost = (cost + 1) / (10 + OreHunter.value(st));
            }
            if (cost < score) {
                best = pos;
                score = cost;
            }
        }
        return best;
    }

    /** 探挖只选可直接触及的方块，绝不穿过基岩、机器或未加载区块。 */
    private static BlockPos probe(ServerLevel level, EntityMaid maid, Progress p, long now) {
        BlockPos feet = maid.blockPosition();
        for (Direction dir : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH,
                Direction.EAST, Direction.WEST, Direction.UP}) {
            BlockPos pos = dir == Direction.UP ? feet.above(2) : feet.relative(dir);
            if (!mayBreak(level, maid, pos) || claimed(p, pos, maid, now)
                    || p.skipUntil.getOrDefault(pos,0L) > now) continue;
            if (dir == Direction.DOWN && !safeFloor(level, pos)) continue;
            if (OreHunter.isOre(level.getBlockState(pos)) && !OreHunter.passTier(level.getBlockState(pos), p.job.tier)) continue;
            return pos;
        }
        return null;
    }
    private static boolean safeFloor(ServerLevel level, BlockPos pos) {
        for (int i=1; i<=3; i++) {
            BlockState below = level.getBlockState(pos.below(i));
            if (!below.getFluidState().isEmpty()) return false;
            if (below.isSolid()) return true;
        }
        return false;
    }

    private static void noTarget(ServerLevel level, EntityMaid maid, Progress p, long now) {
        if (p.held) {
            idle(maid, p, "等待认领或区块");
            p.nextAction = now + 10;
        } else if (p.needsTool && p.remaining.isEmpty()) {
            idle(maid,p,"镐等级不足，请换镐");
            p.nextAction = now+20;
        } else if (p.job.mode == Mode.AUTO) {
            idle(maid, p, "等待安全探挖点");
            p.nextAction = now + 20;
        } else if (p.job.mode == Mode.CLEAR) {
            if (!p.remaining.isEmpty()) {
                idle(maid, p, "暂不可达 " + p.remaining.size() + " 格");
                p.nextAction = now + 10;
            }
        } else {
            // 找矿模式只有连续空扫且没有待重试目标时才收工。
            if (p.remaining.isEmpty() && ++p.idle >= 600) {
                beginReturn(level, maid, p, false);
                return;
            }
            if (p.wander == null || p.heartbeat % 60 == 0 || p.wander.distSqr(maid.blockPosition()) < 4)
                p.wander = randomSpotIn(p.bounds);
            walk(maid, p, p.wander, now, "找矿");
            idle(maid, p, "搜索矿石");
        }
    }

    private static void walk(EntityMaid maid, Progress p, BlockPos goal, long now, String source) {
        if (now < p.nextMove && goal.equals(p.lastGoal)) return;
        if (!goal.equals(p.lastGoal) || maid.getNavigation().isDone() || now >= p.nextMove + 20) {
            p.nextMove = now + 10;
            p.lastGoal = goal;
            maid.getNavigation().moveTo(goal.getX()+0.5D, goal.getY(), goal.getZ()+0.5D, 0.65D);
            MaidMining.debug("[导航] {} t={} {} → {} 站={} 半径={} 目标={}", maid.getUUID(), now, source, goal,
                    p.job.station, maid.getRestrictRadius(), p.target);
        }
    }

    private static void workTarget(ServerLevel level, EntityMaid maid, Progress p, long now) {
        BlockPos goal = p.target;
        BlockPos here = maid.blockPosition();
        double dist = goal.distSqr(here);
        if (dist <= REACH_SQR) {
            BlockState before = level.getBlockState(goal);
            int result = harvest(level, maid, goal);
            p.remaining.remove(goal);
            release(p, maid);
            if (result == 0) {
                p.skipUntil.put(goal, now + 100);
                if (p.job.mode == Mode.CLEAR) p.deferred.add(goal);
                return;
            }
            maid.getNavigation().stop();
            p.nextAction = now + BREAK_INTERVAL + 1;
            sealFluids(level, maid, goal);
            if (p.job.mode != Mode.CLEAR && OreHunter.isOre(before)) {
                OreHunter.expandVein(level, goal, before, p.remaining, 64, p.bounds);
                p.nextScan = Math.min(p.nextScan, now + 20);
            }
            p.mined++;
            var tag = maid.getPersistentData();
            if (p.mined % TORCH_EVERY == 0 && (!tag.contains("maidmining_torch_enabled")
                    || tag.getBoolean("maidmining_torch_enabled"))) {
                placeWallTorch(level, goal, p.remaining, p.bounds);
            }
            if (p.full >= (p.job.mode == Mode.AUTO ? 2 : 5)) beginReturn(level, maid, p, true);
            return;
        }
        if (dist < p.closest) {
            p.closest = dist;
            p.waitTicks = 0;
        }
        if (++p.waitTicks > 80) {
            p.skipUntil.put(goal, now + 200);
            if (p.job.mode == Mode.CLEAR) {
                p.remaining.remove(goal);
                p.deferred.add(goal);
            }
            MaidMining.debug("[跳过] {} 暂时无法到达 {}", maid.getUUID(), goal);
            release(p, maid);
            maid.getNavigation().stop();
            return;
        }
        if (p.job.mode != Mode.CLEAR && p.waitTicks > 15 && p.waitTicks % 5 == 0
                && OreTunnel.step(level, maid, goal)) {
            p.nextAction = now + 5;
            p.lastGoal = null;
            if (p.full >= (p.job.mode == Mode.AUTO ? 2 : 5)) beginReturn(level, maid, p, true);
            return;
        }
        BlockPos stand = standPos(level, goal, here);
        walk(maid, p, stand == null ? goal.above() : stand, now, "开挖");
    }

    private static void unload(ServerLevel level, EntityMaid maid, BlockPos station) {
        StationStorage.deposit(level, maid, station);
        StationStorage.feed(level, maid, station, 32, 64);
    }

    private static void beginReturn(ServerLevel level, EntityMaid maid, Progress p, boolean full) {
        release(p, maid);
        maid.getNavigation().stop();
        p.full = 0;
        BlockPos station = p.job.station;
        if (station == null) {
            if (!full) p.phase = Phase.DONE;
            else p.nextAction = level.getGameTime() + 40;
            return;
        }
        p.phase = full ? Phase.RETURN_FULL : Phase.RETURN_DONE;
        p.returnTicks = p.stationWait = p.smeltIdle = 0;
        p.lastReason = "";
        p.stairIndex = -1;
        p.stairWaitTicks = 0;
        if (p.job.mode == Mode.AUTO) {
            p.autoSpot = maid.blockPosition();
            AutoReturn.begin(maid, station, p.autoSpot);
            teleportSafe(level, maid, station);
        }
        MaidMining.debug("[回站] {} 原因={} 站={}", maid.getUUID(), p.phase, station);
    }

    private static boolean teleportSafe(ServerLevel level, EntityMaid maid, BlockPos around) {
        return teleportSafe(level, maid, around, null);
    }

    private static boolean teleportSafe(ServerLevel level, EntityMaid maid, BlockPos around, BlockPos avoid) {
        BlockPos pos = findLanding(level, maid, around, avoid, false);
        return pos != null && land(maid, pos);
    }

    private static BlockPos findLanding(ServerLevel level, EntityMaid maid, BlockPos around, BlockPos avoid,
                                        boolean recall) {
        if (!level.hasChunkAt(around)) return null;
        BlockPos first = recall ? around.above() : around;
        if (!AutoReturn.near(first, avoid) && canLand(level, maid, first)) return first;
        for (int dy : new int[]{0,1,-1,2,-2,3,-3}) {
            for (BlockPos pos : BlockPos.betweenClosed(around.offset(-1,dy,-1), around.offset(1,dy,1))) {
                if (!pos.equals(first) && !AutoReturn.near(pos, avoid) && canLand(level, maid, pos))
                    return pos.immutable();
            }
        }
        return null;
    }

    private static boolean canLand(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!level.isInWorldBounds(pos.below()) || !level.isInWorldBounds(pos.above())
                || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)
                || !free(level, pos) || !free(level, pos.above()) || !level.getBlockState(pos.below()).isSolid()
                || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) return false;
        var box = maid.getBoundingBox().move(pos.getX()+0.5D-maid.getX(),pos.getY()-maid.getY(),
                pos.getZ()+0.5D-maid.getZ());
        return level.noCollision(maid, box);
    }

    private static boolean land(EntityMaid maid, BlockPos pos) {
        maid.teleportTo(pos.getX()+0.5D,pos.getY(),pos.getZ()+0.5D);
        maid.getNavigation().stop();
        maid.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        maid.fallDistance = 0;
        return maid.blockPosition().equals(pos);
    }

    private static void handleStation(ServerLevel level, EntityMaid maid, Progress p, long now) {
        BlockPos station = p.job.station;
        if (p.job.mode == Mode.AUTO && (p.autoSpot == null || !p.autoSpot.equals(AutoReturn.read(maid, station)))) {
            AutoReturn.requireReturn(maid);
            p.phase = Phase.WAIT_SITE;
            maid.getNavigation().stop();
            return;
        }
        if (!AutoReturn.near(maid.blockPosition(), station)) {
            if (++p.returnTicks >= 1200) {
                p.returnTicks = 0;
                teleportSafe(level, maid, station);
                return;
            }
            if (maid.blockPosition().getY() < station.getY() && stairNavigate(level, maid, p, station)) return;
            if (p.returnTicks % 20 == 0 && maid.getNavigation().isDone() && BridgeUp.step(level, maid, station)) return;
            walk(maid, p, station, now, "回站");
            return;
        }
        if (p.phase == Phase.RETURN_DONE || p.phase == Phase.RETURN_FULL) {
            maid.getNavigation().stop();
            p.phase = p.phase == Phase.RETURN_FULL ? Phase.UNLOAD : Phase.SMELT;
            p.lastGoal = null;
        }
        if (p.stationWait++ % 40 != 0) return;
        if (p.job.mode == Mode.CLEAR) fillStairStep(level, maid, p);
        unload(level, maid, station);
        if (p.phase == Phase.UNLOAD) {
            if (p.stationWait <= 40) return;
            if (StationStorage.bagFull(maid)) {
                idle(maid,p,"等待储物空间");
                return;
            }
            if (p.job.mode == Mode.AUTO) {
                // 远处的矿点被堵时，不能把卸货区内的相邻空位当成返回成功。
                BlockPos avoid = AutoReturn.near(p.autoSpot, station) ? null : station;
                if (!teleportSafe(level, maid, p.autoSpot, avoid)) {
                    idle(maid,p,"等待安全返回点");
                    return;
                }
                p.autoSpot = null;
                AutoReturn.startMining(maid, station);
            }
            PlacedTracker.cleanup(level, maid.getUUID());
            p.phase = Phase.MINE;
            p.lastReason = "";
            p.nextScan = 0;
        } else if (p.phase == Phase.SMELT) {
            var result = Smelting.process(level, maid, station, 4);
            p.lastReason = result.waiting();
            if (result.work() > 0 || !p.lastReason.isEmpty()) p.smeltIdle = 0;
            else if (++p.smeltIdle >= 8) {
                unload(level, maid, station);
                PlacedTracker.cleanup(level, maid.getUUID());
                p.phase = Phase.DONE;
                maid.getNavigation().stop();
            }
        }
    }

    static boolean inFootprint(BlockPos pos, BlockPos[] bounds) {
        return bounds == null || pos.getX() >= bounds[0].getX() && pos.getX() <= bounds[1].getX()
                && pos.getZ() >= bounds[0].getZ() && pos.getZ() <= bounds[1].getZ();
    }

    static boolean allowPlacement(ServerLevel level, EntityMaid maid, BlockPos pos) {
        Progress p = PROGRESS.get(maid.getUUID());
        return p != null && (p.job.mode != Mode.AUTO || p.phase == Phase.MINE)
                && p.job.contains(pos) && level.hasChunkAt(pos)
                && level.getWorldBorder().isWithinBounds(pos)
                && !pos.equals(p.job.station) && !level.getBlockState(pos).hasBlockEntity();
    }

    static boolean mayBreak(ServerLevel level, EntityMaid maid, BlockPos pos) {
        Progress p = PROGRESS.get(maid.getUUID());
        if (!allowPlacement(level, maid, pos) || PlacedTracker.isOurs(level, pos)) return false;
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || !st.getFluidState().isEmpty() || st.getDestroySpeed(level, pos) < 0
                || st.is(Blocks.OBSIDIAN) || st.is(Blocks.CRYING_OBSIDIAN)
                || st.getBlock() instanceof com.gzx.maidmining.block.MiningStationBlock
                || st.getBlock() instanceof TorchBlock) return false;
        if (p.stairCells.contains(pos) && (!p.stairFill.contains(pos) || isStableStep(st))) return false;
        // 与原版相同，只有标记为需要合适工具的方块才校验采掘等级。
        if (st.requiresCorrectToolForDrops() && !maid.getMainHandItem().isCorrectToolForDrops(st)) {
            p.needsTool = true;
            return false;
        }
        return true;
    }

    /** 所有破坏入口共用最后一道校验。只有实际破坏成功才发掉落。 */
    static int harvest(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!mayBreak(level, maid, pos) || !MiningTask.hasPickaxe(maid)
                || claimed(PROGRESS.get(maid.getUUID()), pos, maid, level.getGameTime())) return 0;
        Progress p = PROGRESS.get(maid.getUUID());
        BlockState before = level.getBlockState(pos);
        if (p.job.station == null && StationStorage.bagFull(maid)) return 0;
        if (p.oreTarget && pos.equals(p.target)
                && (!OreHunter.isOre(before) || !OreHunter.passTier(before,p.job.tier))) return 0;
        // 按实持镐计算战利品（含时运、精准采集），不执行扣耐久的 mineBlock。
        List<ItemStack> drops = Block.getDrops(before, level, pos, null, maid, maid.getMainHandItem());
        if (!level.destroyBlock(pos, false)) return 0;
        // 刚刚挖掉的台阶先补；不要让更深处的天然洞穴耗尽补路材料。
        if (p.stairCells.contains(pos)) p.stairFill.addFirst(pos);
        maid.swing(InteractionHand.MAIN_HAND);
        boolean full = false;
        for (var item : drops) {
            ItemStack rest = StationStorage.give(maid, item);
            if (!rest.isEmpty()) {
                Block.popResource(level, pos, rest);
                full = true;
            }
        }
        p.full = full ? p.full + 1 : 0;
        return full ? 2 : 1;
    }

    private static boolean isStableStep(BlockState st) {
        return st.isSolid() && !st.hasBlockEntity() && st.getFluidState().isEmpty()
                && !(st.getBlock() instanceof FallingBlock) && !OreHunter.isOre(st);
    }

    private static boolean fillStairStep(ServerLevel level, EntityMaid maid, Progress p) {
        if (p.stairFill.isEmpty()) return false;
        var inv = maid.getAvailableBackpackInv();
        int slot = BlockPicking.findSlot(inv);
        if (slot < 0) return false;
        ItemStack stack = inv.getStackInSlot(slot);
        BlockState state = ((BlockItem)stack.getItem()).getBlock().defaultBlockState();
        var iter = p.stairFill.iterator();
        while (iter.hasNext()) {
            BlockPos pos = iter.next();
            if (pos.distSqr(maid.blockPosition()) > 36 || !allowPlacement(level, maid, pos)) continue;
            if (isStableStep(level.getBlockState(pos))) {
                iter.remove();
                continue;
            }
            if (!level.getBlockState(pos).isAir()
                    || !level.getEntities(null, new net.minecraft.world.phys.AABB(pos)).isEmpty()) continue;
            if (!level.setBlock(pos, state, 3)) continue;
            stack.shrink(1);
            iter.remove();
            return true;
        }
        return false;
    }

    /** 每跑最多几级 */
    private static final int STAIR_RUN_MAX = 8;

    /**
     * 算出「双跑回转楼梯」要保留的方块。
     *
     * <p>形状：两条跑道各 2 格宽、紧贴（共 4 格宽），贴着离工作站最近的那面墙；
     * 从靠工作站那一头出发，一跑降 1 格/格，跑到头放平台、掉头换跑道，一直折到底。</p>
     *
     * <p><b>每跑几级不是写死的</b>：从 8 往下试，取第一个"不叠方块、且上下都能走通"的
     * （在本地用同样算法验证过：同列不会出现相邻两层、任意两块之间落差为 1 可通行）。</p>
     */
    private static java.util.Set<BlockPos> stairKeepSet(EntityMaid maid, BlockPos[] bnd, int bottomY, List<BlockPos> waypoints) {
        java.util.Set<BlockPos> keep = new java.util.HashSet<>();
        int minX = Math.min(bnd[0].getX(), bnd[1].getX());
        int maxX = Math.max(bnd[0].getX(), bnd[1].getX());
        int minZ = Math.min(bnd[0].getZ(), bnd[1].getZ());
        int maxZ = Math.max(bnd[0].getZ(), bnd[1].getZ());

        int[] st = maid.getPersistentData().getIntArray("maidmining_station");
        int sx = (minX + maxX) / 2;
        int sz = (minZ + maxZ) / 2;
        if (st.length == 3) {
            sx = st[0];
            sz = st[2];
        }

        // 选离工作站最近的那面墙
        boolean alongZ = Math.min(Math.abs(sx - minX), Math.abs(sx - maxX))
                <= Math.min(Math.abs(sz - minZ), Math.abs(sz - maxZ));
        boolean nearMin = alongZ
                ? Math.abs(sx - minX) <= Math.abs(sx - maxX)
                : Math.abs(sz - minZ) <= Math.abs(sz - maxZ);

        int aMin = alongZ ? minZ : minX;
        int aMax = alongZ ? maxZ : maxX;
        int len = aMax - aMin + 1;
        if (len < 6 || (!alongZ && maxZ - minZ + 1 < 4) || (alongZ && maxX - minX + 1 < 4)) {
            return keep;                                  // 区域太窄，不做楼梯
        }

        boolean startAtMin = alongZ ? (sz <= (minZ + maxZ) / 2) : (sx <= (minX + maxX) / 2);
        int dir = startAtMin ? 1 : -1;
        int a0 = startAtMin ? 1 : len - 2;                // 0 基坐标，楼梯口留一格

        int edge = nearMin ? (alongZ ? minX : minZ) : (alongZ ? maxX : maxZ);
        int inward = nearMin ? 1 : -1;
        int[] bands = {edge, edge + inward, edge + inward * 2, edge + inward * 3};
        for (int b : bands) {
            int c = alongZ ? b : b;                        // 同一套判定
            if (alongZ ? (c < minX || c > maxX) : (c < minZ || c > maxZ)) {
                return keep;
            }
        }

        int stairTop = Math.max(bnd[0].getY(), bnd[1].getY());

        for (int run = Math.min(STAIR_RUN_MAX, len - 2); run >= 3; run--) {
            java.util.List<int[]> path = new java.util.ArrayList<>();
            java.util.List<int[]> cells = buildStairCells(len, run, stairTop, bottomY, a0, dir, path);
            if (cells.isEmpty()) {
                continue;
            }
            if (!stairValid(cells, len, aMin)) {
                continue;
            }
            for (int[] c : cells) {
                int along = aMin + c[0];
                int level = c[1];
                int w = c[2];
                int bandCoord = bands[w];
                int px = alongZ ? bandCoord : along;
                int pz = alongZ ? along : bandCoord;
                if (px < minX || px > maxX || pz < minZ || pz > maxZ) {
                    continue;
                }
                keep.add(new BlockPos(px, level, pz));
            }
            // 有序路点：从楼梯口（顶部）到底部
            java.util.List<BlockPos> ordered = new java.util.ArrayList<>();
            for (int[] c : path) {
                int along = aMin + c[0];
                int bandCoord = bands[c[2]];
                int px = alongZ ? bandCoord : along;
                int pz = alongZ ? along : bandCoord;
                if (px < minX || px > maxX || pz < minZ || pz > maxZ) {
                    continue;
                }
                ordered.add(new BlockPos(px, c[1], pz));
            }
            waypoints.addAll(ordered);
            return keep;
        }
        return keep;
    }

    /** 生成台阶格：{along, level, width 0..3} —— 转角放一整排 4 格宽的平台 */
    private static java.util.List<int[]> buildStairCells(int len, int run, int top, int bottom,
                                                         int a0, int dir,
                                                         java.util.List<int[]> path) {
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        int level = top;
        int a = a0;
        int d = dir;
        int band = 0;
        int guard = 0;
        while (level > bottom && guard++ < 400) {
            int steps = 0;
            while (steps < run && level > bottom && a >= 0 && a < len) {
                for (int w = 0; w < 2; w++) {
                    cells.add(new int[]{a, level, band * 2 + w});
                }
                path.add(new int[]{a, level, band * 2});        // 走路用的中心格
                level--;
                a += d;
                steps++;
            }
            if (level <= bottom) {
                break;
            }
            if (a < 0 || a >= len) {
                a -= d;                                // 回到边界那一格
            }
            // 转角平台：4 格宽（两条跑道全铺），比上一级低 1
            for (int w = 0; w < 4; w++) {
                cells.add(new int[]{a, level, w});
            }
            path.add(new int[]{a, level, 0});                    // 平台上取一格作路点
            // 下一跑：退回一格、再降一格、换跑道掉头
            a -= d;
            level--;
            d = -d;
            band = 1 - band;
        }
        return cells;
    }

    /**
     * 顺着台阶一级一级走。
     *
     * <p>为什么不用原版寻路：楼梯第一段往往"背离"目标（往下走才是楼梯），
     * 寻路按距离算分时认为这一步在走远 → 不肯走 / 在转角打转。
     * 这里改成我们自己按顺序喂路点，每次只让它走 1~3 格。</p>
     *
     * @return true 表示这一步已经接管了移动
     */
    private static boolean stairNavigate(ServerLevel level, EntityMaid maid, Progress p, BlockPos goal) {
        if (p.stairPath.isEmpty()) {
            return false;
        }
        int size = p.stairPath.size();
        BlockPos from = maid.blockPosition();

        // 已经离工作站很近了 → 交给普通寻路（它擅长最后这几步）
        if (from.distSqr(goal) <= 64.0D) {
            p.stairIndex = -1;
            return false;
        }

        if (p.stairIndex < 0 || p.stairIndex >= size) {
            int best = 0;
            double bd = Double.MAX_VALUE;
            for (int i = 0; i < size; i++) {
                double d = p.stairPath.get(i).distSqr(from);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            p.stairIndex = best;
        }

        BlockPos cur = p.stairPath.get(p.stairIndex);
        if (cur.distSqr(from) < 2.25D) {
            boolean goingUp = goal.getY() > from.getY();
            int next = p.stairIndex + (goingUp ? -1 : 1);
            if (next < 0 || next >= size) {
                // 走到楼梯尽头了 → 交还给普通寻路（不要再原地打转）
                p.stairIndex = -1;
                p.stairWaitTicks = 0;
                return false;
            }
            p.stairIndex = next;
            p.stairWaitTicks = 0;
            cur = p.stairPath.get(next);
        }

        // 路点走不到太久 → 跳过这一级继续往前走（绝不清零重找，否则会倒退打转）
        p.stairWaitTicks++;
        if (p.stairWaitTicks > 60) {
            p.stairWaitTicks = 0;
            boolean up = goal.getY() > from.getY();
            int skip = p.stairIndex + (up ? -2 : 2);
            if (skip >= 0 && skip < size) {
                p.stairIndex = skip;
            } else {
                p.stairIndex = -1;          // 真到头了 → 交还普通寻路
                return false;
            }
        }

        if (p.heartbeat % 8 == 0 || maid.getNavigation().isDone()) {
            maid.getNavigation().moveTo(cur.getX() + 0.5D, cur.getY() + 1, cur.getZ() + 0.5D, 0.6D);
        }
        return true;
    }

    /** 她是不是站在台阶的某一端（顶端/底端）——这一段允许垫高，因为常常差 1~2 格跳不上来 */
    static boolean nearStairEnd(EntityMaid maid) {
        Progress p = PROGRESS.get(maid.getUUID());
        if (p == null || p.stairPath.isEmpty()) {
            return false;
        }
        BlockPos from = maid.blockPosition();
        BlockPos top = p.stairPath.get(0);
        BlockPos bottom = p.stairPath.get(p.stairPath.size() - 1);
        return from.distSqr(top) <= 25.0D || from.distSqr(bottom) <= 25.0D;
    }

    /** 这格是不是我们留的台阶（是的话任何情况都不许挖） */
    static boolean isStairCell(EntityMaid maid, BlockPos pos) {
        Progress p = PROGRESS.get(maid.getUUID());
        return p != null && p.stairCells.contains(pos);
    }

    /** 这块区域有没有留下台阶（有的话就不许垫高，逼她走台阶） */
    static boolean hasStairs(EntityMaid maid) {
        Progress p = PROGRESS.get(maid.getUUID());
        return p != null && !p.stairCells.isEmpty();
    }

    /** 校验：不越界、同列不叠相邻层、上下都能走通 */
    private static boolean stairValid(java.util.List<int[]> cells, int len, int aMin) {
        java.util.Set<String> all = new java.util.HashSet<>();
        java.util.Map<String, java.util.TreeSet<Integer>> cols = new java.util.HashMap<>();
        for (int[] c : cells) {
            if (c[0] < 0 || c[0] >= len || c[2] < 0 || c[2] > 3) {
                return false;
            }
            all.add(c[0] + "," + c[1] + "," + c[2]);
            cols.computeIfAbsent(c[0] + "," + c[2], k -> new java.util.TreeSet<>()).add(c[1]);
        }
        for (var e : cols.entrySet()) {
            var lv = e.getValue();
            Integer prev = null;
            for (int v : lv) {
                if (prev != null && Math.abs(v - prev) <= 1) {
                    return false;                        // 同列相邻两层 = 2 格高的墙
                }
                prev = v;
            }
        }
        // 连通性：从最高的那块出发，8 邻域 + 落差 1 走遍全部
        int[] top = null;
        for (int[] c : cells) {
            if (top == null || c[1] > top[1]) {
                top = c;
            }
        }
        if (top == null) {
            return false;
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Deque<int[]> stack = new java.util.ArrayDeque<>();
        stack.push(top);
        seen.add(top[0] + "," + top[1] + "," + top[2]);
        while (!stack.isEmpty()) {
            int[] c = stack.pop();
            for (int da = -1; da <= 1; da++) {
                for (int dw = -1; dw <= 1; dw++) {
                    for (int dl = -1; dl <= 1; dl += 2) {
                        if (da == 0 && dw == 0) {
                            continue;
                        }
                        String key = (c[0] + da) + "," + (c[1] + dl) + "," + (c[2] + dw);
                        if (all.contains(key) && seen.add(key)) {
                            stack.push(new int[]{c[0] + da, c[1] + dl, c[2] + dw});
                        }
                    }
                }
            }
        }
        return seen.size() == all.size();
    }

    private static BlockPos standPos(ServerLevel level, BlockPos target, BlockPos from) {
        int ty = target.getY();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            BlockPos side = new BlockPos(target.getX() + d[0], ty, target.getZ() + d[1]);
            if (!free(level, side) || !free(level, side.above())) {
                continue;
            }
            if (!level.getBlockState(side.below()).isSolid()) {
                continue;
            }
            double dd = side.distSqr(from);
            if (dd < bestD) {
                bestD = dd;
                best = side;
            }
        }
        return best;
    }

    private static boolean free(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static BlockPos randomSpotIn(BlockPos[] bnd) {
        int minX = Math.min(bnd[0].getX(), bnd[1].getX());
        int maxX = Math.max(bnd[0].getX(), bnd[1].getX());
        int minZ = Math.min(bnd[0].getZ(), bnd[1].getZ());
        int maxZ = Math.max(bnd[0].getZ(), bnd[1].getZ());
        var rnd = java.util.concurrent.ThreadLocalRandom.current();
        return new BlockPos(rnd.nextInt(minX, maxX + 1),
                Math.max(bnd[0].getY(), bnd[1].getY()),
                rnd.nextInt(minZ, maxZ + 1));
    }

    private static void sealFluids(ServerLevel level, EntityMaid maid, BlockPos mined) {
        var inv = maid.getAvailableBackpackInv();
        int slot = BlockPicking.findSlot(inv);
        if (slot < 0) {
            return;
        }
        ItemStack stack = inv.getStackInSlot(slot);
        if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
            return;
        }
        int plugged = 0;
        for (Direction d : Direction.values()) {
            if (plugged >= 2) {
                break;
            }
            BlockPos n = mined.relative(d);
            var st = level.getBlockState(n);
            if (st.getBlock() instanceof LiquidBlock && st.getFluidState().isSource() && allowPlacement(level, maid, n)) {
                if (!level.setBlock(n, bi.getBlock().defaultBlockState(), 3)) continue;
                stack.shrink(1);
                plugged++;
                if (stack.isEmpty()) {
                    inv.setStackInSlot(slot, ItemStack.EMPTY);
                    break;
                }
            }
        }
    }

    /** 壁挂火把：贴在「区域之外、以后不会挖掉」的墙上 */
    private static void placeWallTorch(ServerLevel level, BlockPos pos, Set<BlockPos> remaining, BlockPos[] area) {
        if (!level.getBlockState(pos).isAir()) {
            return;
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos wall = pos.relative(dir);
            if (remaining.contains(wall)) {
                continue;
            }
            if (area != null && inside(wall, area)) {
                continue;
            }
            if (!level.getBlockState(wall).isFaceSturdy(level, wall, dir.getOpposite())) {
                continue;
            }
            level.setBlockAndUpdate(pos, Blocks.WALL_TORCH.defaultBlockState()
                    .setValue(WallTorchBlock.FACING, dir.getOpposite()));
            return;
        }
    }

    private static boolean inside(BlockPos p, BlockPos[] bounds) {
        return p.getX() >= bounds[0].getX() && p.getX() <= bounds[1].getX()
                && p.getY() >= bounds[0].getY() && p.getY() <= bounds[1].getY()
                && p.getZ() >= bounds[0].getZ() && p.getZ() <= bounds[1].getZ();
    }
}
