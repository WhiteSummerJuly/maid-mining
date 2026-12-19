package com.gzx.maidmining.world;

import com.github.tartaricacid.touhoulittlemaid.api.task.IAttackTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.MaidMining;
import com.gzx.maidmining.ai.MineBehavior;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.item.EntityMaidArea;
import com.gzx.maidmining.item.MiningBadgeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** 站的绑定只在这里提交。兼容 0.3.0 只有 xyz 的存档。 */
public final class StationAssign {
    private StationAssign() {}
    private static final String KEY = "maidmining_station";
    private static final String DIM = "maidmining_station_dim";

    private static final String ID = "maidmining_station_id";
    private static final String TYPE = "maidmining_auto_station_type";

    public static boolean replaced(EntityMaid maid, MiningStationBlockEntity be) {
        var tag = maid.getPersistentData();
        if (tag.hasUUID(ID)) return !be.stationId().equals(tag.getUUID(ID));
        return station(maid) != null && !be.acceptsLegacyBinding();
    }

    public static boolean wrongType(EntityMaid maid, MiningStationBlockEntity be) {
        var tag = maid.getPersistentData();
        if (tag.contains(TYPE)) return tag.getBoolean(TYPE) != be.isAutoStation();
        // 未记录站型的旧存档优先采用旧任务类型，防止原址换站后擅自开工。
        if (MaidMining.isAutoTask(maid)) return !be.isAutoStation();
        return tag.contains(EntityMaidArea.TAG) && be.isAutoStation();
    }

    public static BlockPos station(EntityMaid maid) {
        int[] s = maid.getPersistentData().getIntArray(KEY);
        return s.length == 3 ? new BlockPos(s[0], s[1], s[2]) : null;
    }

    public static String dimension(Level level) {
        return level.dimension().location().toString();
    }

    public static boolean local(EntityMaid maid) {
        String dim = maid.getPersistentData().getString(DIM);
        return dim.isEmpty() || dim.equals(dimension(maid.level()));
    }

    public static boolean hasPendingBadge(EntityMaid maid) {
        var inv = maid.getMaidBauble();
        for (int i=0; i<inv.getSlots(); i++) {
            var badge = inv.getStackInSlot(i);
            if (badge.is(MaidMining.MINING_BADGE.get()) && MiningBadgeItem.pending(badge)) return true;
        }
        return false;
    }

    public static boolean boundTo(EntityMaid maid, BlockPos pos) {
        if (!maid.level().hasChunkAt(pos)
                || !(maid.level().getBlockEntity(pos) instanceof MiningStationBlockEntity be)) return false;
        var inv = maid.getMaidBauble();
        BlockPos current = station(maid);
        boolean byBadge = false;
        for (int i=0; i<inv.getSlots(); i++) {
            var badge=inv.getStackInSlot(i);
            if (!badge.is(MaidMining.MINING_BADGE.get())) continue;
            boolean match=MiningBadgeItem.local(badge,maid.level()) && pos.equals(MiningBadgeItem.stationOf(badge))
                    && MiningBadgeItem.matches(badge,be);
            if (MiningBadgeItem.pending(badge)) return match;
            byBadge |= match;
        }
        if (current != null) return local(maid) && current.equals(pos) && !wrongType(maid,be) && !replaced(maid,be);
        if (byBadge && !maid.getPersistentData().getBoolean(EntityMaidArea.DIRECT)) return true;
        return false;
    }

    /** 不强制加载远处区块。站暂不可读时暂停，不让陈旧的 NBT 启动采矿。 */
    public static boolean paused(EntityMaid maid) {
        if (!EntityMaidArea.local(maid)) return true;
        BlockPos pos = station(maid);
        if (pos == null) return false;
        var level = maid.level();
        if (!local(maid) || !level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof MiningStationBlockEntity be)) return true;
        var tag = maid.getPersistentData();
        if (replaced(maid,be) || wrongType(maid,be) || (MaidMining.isAutoTask(maid) && !be.isAutoStation())) return true;
        if (!tag.hasUUID(ID)) tag.putUUID(ID,be.stationId());
        if (!tag.contains(TYPE)) tag.putBoolean(TYPE,be.isAutoStation());
        if (tag.contains(EntityMaidArea.TAG) && !tag.contains(EntityMaidArea.DIM))
            tag.putString(EntityMaidArea.DIM,dimension(level));
        if (!tag.contains(DIM)) tag.putString(DIM, dimension(level));
        tag.remove("maidmining_paused");
        return be.paused();
    }

    public static void bind(EntityMaid maid, BlockPos pos) {
        var tag = maid.getPersistentData();
        if (!(maid.level().getBlockEntity(pos) instanceof MiningStationBlockEntity block)) return;
        boolean changed = !pos.equals(station(maid)) || !local(maid) || wrongType(maid,block) || replaced(maid,block);
        if (changed) {
            EntityMaidArea.clear(maid);
            MineBehavior.forceRefresh(maid);
            if (block.isAutoStation()) {
                AutoReturn.startMining(maid, pos);
            } else {
                AutoReturn.clear(maid);
                // 从自主站改绑空的普通站时，不允许继续在站附近自由探挖。
                if (MaidMining.isAutoTask(maid))
                    maid.setTask(MaidMining.MINING_TASK);
            }
        }
        tag.putUUID(ID,block.stationId());
        tag.putBoolean(TYPE,block.isAutoStation());
        tag.putIntArray(KEY, new int[]{pos.getX(), pos.getY(), pos.getZ()});
        tag.putString(DIM, dimension(maid.level()));
        tag.remove("maidmining_paused");
        var inv = maid.getMaidBauble();
        for (int i = 0; i < inv.getSlots(); i++) {
            var badge = inv.getStackInSlot(i);
            if (badge.is(MaidMining.MINING_BADGE.get())) {
                MiningBadgeItem.setStation(badge, pos, maid.level());
            }
        }
    }

    // 手持御币派工的优先级高于站内旧御币。显式发放或重绑可以替换它。
    public static void assignDirect(EntityMaid maid, BlockPos station, BlockPos a, BlockPos b) {
        assign(maid,station,a,b);
        maid.getPersistentData().putBoolean(EntityMaidArea.DIRECT,true);
    }

    private static void detachIfInvalid(EntityMaid maid) {
        BlockPos old = station(maid);
        if (old == null) return;
        var level = maid.level();
        if (local(maid) && level.hasChunkAt(old) && level.getBlockEntity(old) instanceof MiningStationBlockEntity be
                && !wrongType(maid,be) && !replaced(maid,be)) return;
        var tag = maid.getPersistentData();
        tag.remove(KEY);
        tag.remove(TYPE);
        tag.remove(DIM);
        tag.remove(ID);
        tag.remove("maidmining_paused");
        if (old.equals(maid.getRestrictCenter())) maid.clearRestriction();
        var schedule = maid.getSchedulePos();
        if (schedule != null && old.equals(schedule.getWorkPos())) schedule.setWorkPos(maid.blockPosition());
    }

    public static void assign(EntityMaid maid, BlockPos station, BlockPos a, BlockPos b) {
        if (station != null) bind(maid, station);
        else detachIfInvalid(maid);
        maid.getPersistentData().putString(EntityMaidArea.DIM, dimension(maid.level()));
        maid.getPersistentData().putBoolean(EntityMaidArea.DIRECT, station == null);
        maid.getPersistentData().putIntArray(EntityMaidArea.TAG, EntityMaidArea.of(a, b));
        AutoReturn.clear(maid);
        start(maid, station, false);
    }

    public static void assignAuto(EntityMaid maid, BlockPos station) {
        bind(maid, station);
        EntityMaidArea.clear(maid);
        start(maid, station, true);
    }

    private static void start(EntityMaid maid, BlockPos station, boolean auto) {
        if (!(maid.getTask() instanceof IAttackTask)) {
            var task = auto ? MaidMining.AUTO_MINING_TASK : MaidMining.MINING_TASK;
            if (maid.getTask() == null || !task.getUid().equals(maid.getTask().getUid())) maid.setTask(task);
        }
        if (station != null) {
            if (!maid.isHomeModeEnable()) maid.setHomeModeEnable(true);
            maid.restrictTo(station, 256);
        }
        MineBehavior.forceRefresh(maid);
    }
}
