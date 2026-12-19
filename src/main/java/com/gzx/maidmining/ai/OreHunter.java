package com.gzx.maidmining.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「找矿脉」模式的扫描器。
 *
 * <p>只认矿石：优先高价值的（钻石/远古残骸/绿宝石/金/铁…），
 * 按「价值高 + 距离近」排序。挖到一块会把同类相邻的矿一起加进来（顺着矿脉挖）。</p>
 */
final class OreHunter {

    private OreHunter() {
    }

    /** 公共矿石标签只查一次（每次调用都 create 会一直分配对象，扫描时非常费） */
    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> C_ORES =
            net.minecraft.tags.BlockTags.create(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("c", "ores"));

    /** 这个方块算不算矿 */
    static boolean isOre(BlockState state) {
        return state.is(C_ORES) || state.is(net.minecraft.tags.BlockTags.COPPER_ORES)
                || state.is(net.minecraft.tags.BlockTags.IRON_ORES)
                || state.is(net.minecraft.tags.BlockTags.GOLD_ORES)
                || state.is(net.minecraft.tags.BlockTags.DIAMOND_ORES)
                || state.is(net.minecraft.tags.BlockTags.REDSTONE_ORES)
                || state.is(net.minecraft.tags.BlockTags.LAPIS_ORES)
                || state.is(net.minecraft.tags.BlockTags.EMERALD_ORES)
                || state.is(net.minecraft.tags.BlockTags.COAL_ORES);
    }

    /**
     * 挡位过滤：0 = 全部矿，1 = 铁以上，2 = 稀有（钻石/绿宝石/远古残骸/金）。
     */
    static boolean passTier(BlockState state, int tier) {
        if (tier <= 0) {
            return true;
        }
        int v = value(state);
        return tier == 1 ? v >= 50 : v >= 60;
    }

    /** 粗略的"值不值得跑一趟"评分 */
    static int value(BlockState state) {
        String n = state.getBlock().toString().toLowerCase();
        if (n.contains("ancient_debris")) {
            return 100;
        }
        if (n.contains("diamond")) {
            return 90;
        }
        if (n.contains("emerald")) {
            return 80;
        }
        if (n.contains("gold")) {
            return 60;
        }
        if (n.contains("iron")) {
            return 50;
        }
        if (n.contains("lapis")) {
            return 40;
        }
        if (n.contains("redstone")) {
            return 35;
        }
        if (n.contains("copper")) {
            return 20;
        }
        if (n.contains("coal")) {
            return 15;
        }
        return 10;
    }

    /**
     * 在给定范围里扫矿（会限制在区域边界内）。
     *
     * @param radius 水平搜索半径
     */
    static List<BlockPos> scan(ServerLevel level, BlockPos center, int radius, BlockPos[] bounds, int tier) {
        radius = Math.min(radius, 32);
        List<BlockPos> found = new ArrayList<>();
        int yDown = Math.max(level.getMinBuildHeight(), center.getY() - 20);
        int yUp = Math.min(level.getMaxBuildHeight() - 1, center.getY() + 20);

        int x0 = center.getX() - radius, x1 = center.getX() + radius;
        int z0 = center.getZ() - radius, z1 = center.getZ() + radius;
        if (bounds != null) {
            x0 = Math.max(x0, bounds[0].getX());
            x1 = Math.min(x1, bounds[1].getX());
            z0 = Math.max(z0, bounds[0].getZ());
            z1 = Math.min(z1, bounds[1].getZ());
        }
        // 每列只检查一次区块。扫描时复用坐标，加入清单时再复制。
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!level.hasChunkAt(cell.set(x, yDown, z))) continue;
                for (int y = yDown; y <= yUp; y++) {
                    BlockState st = level.getBlockState(cell.set(x, y, z));
                    if (!st.isAir() && isOre(st) && passTier(st, tier)) found.add(cell.immutable());
                }
            }
        }
        found.sort(Comparator
                .comparingInt((BlockPos pos) -> -value(level.getBlockState(pos)))
                .thenComparingDouble(pos -> pos.distSqr(center)));
        return found;
    }

    /** 顺着矿脉扩：把这块周围同类型的矿都加进去 */
    static void expandVein(ServerLevel level, BlockPos pos, BlockState before, Set<BlockPos> out, int limit, BlockPos[] bounds) {
        if (!isOre(before)) return;
        Set<BlockPos> seen = new HashSet<>();
        var queue = new java.util.ArrayDeque<BlockPos>();
        queue.add(pos);
        seen.add(pos);
        int added = 0;
        while (!queue.isEmpty() && added < limit) {
            BlockPos cur = queue.removeFirst();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos n = cur.offset(dx, dy, dz);
                        if (!seen.add(n) || !level.hasChunkAt(n) || !MineBehavior.inFootprint(n, bounds)) continue;
                        if (level.getBlockState(n).is(before.getBlock())) {
                            if (out.add(n) && ++added >= limit) return;
                            queue.addLast(n);
                        }
                    }
                }
            }
        }
    }
}
