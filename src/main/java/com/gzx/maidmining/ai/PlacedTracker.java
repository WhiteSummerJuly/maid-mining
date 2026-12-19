package com.gzx.maidmining.ai;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** 只跟踪临时垫脚块。正式台阶和封液块不进拆除队列。仅服务端线程访问。 */
public final class PlacedTracker {
    /** 即使下一次放回完全相同的方块，也不再归原搭建者所有。 */
    public static void changed(ServerLevel level, BlockPos pos) {
        if (BY_LEVEL.isEmpty()) return;
        var map = BY_LEVEL.get(level);
        if (map != null) map.remove(pos);
    }

    private record Info(BlockState state, UUID owner) {}
    private static final Map<ServerLevel,Map<BlockPos,Info>> BY_LEVEL = new WeakHashMap<>();

    static void record(ServerLevel level, BlockPos pos, BlockState state, UUID owner) {
        BY_LEVEL.computeIfAbsent(level, l -> new HashMap<>()).put(pos.immutable(), new Info(state, owner));
    }

    static boolean isOurs(ServerLevel level, BlockPos pos) {
        var map = BY_LEVEL.get(level);
        Info info = map == null ? null : map.get(pos);
        if (info == null) return false;
        if (level.hasChunkAt(pos) && level.getBlockState(pos) != info.state()) {
            map.remove(pos);
            return false;
        }
        return true;
    }

    static int cleanup(ServerLevel level, UUID owner) {
        var map = BY_LEVEL.get(level);
        if (map == null) return 0;
        int removed = 0;
        for (var e : new ArrayList<>(map.entrySet())) {
            BlockPos pos = e.getKey();
            Info info = e.getValue();
            if (!info.owner().equals(owner) || !level.hasChunkAt(pos)) continue;
            if (level.getBlockState(pos) == info.state() && !info.state().hasBlockEntity()
                    && level.getEntities(null, new net.minecraft.world.phys.AABB(pos.above())).isEmpty()
                    && level.destroyBlock(pos, false)) removed++;
            map.remove(pos);
        }
        return removed;
    }

    static void clear() { BY_LEVEL.clear(); }
}
