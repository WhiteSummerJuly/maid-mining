package com.gzx.maidmining.world;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;

/** 自主采矿的一次往返。独立于可随时重建的找矿计划。 */
public final class AutoReturn {
    private AutoReturn() {}
    private static final String SPOT = "maidmining_auto_spot";
    private static final String DIM = "maidmining_return_dim";
    private static final String STATION = "maidmining_return_station";
    private static final String RECALLED = "maidmining_recalled";
    private static final String PENDING = "maidmining_return_pending";
    private static final String NEW_START = "maidmining_auto_start_near_station";

    public static boolean near(BlockPos pos, BlockPos station) {
        return station != null && pos.distSqr(station) <= 16.0D;
    }

    // 新派工允许从站旁起步。离开卸货范围或开始回站后，该许可立即失效。
    public static void startMining(EntityMaid maid, BlockPos station) {
        clear(maid);
        if (near(maid.blockPosition(), station)) maid.getPersistentData().putBoolean(NEW_START, true);
    }

    public static void leaveStation(EntityMaid maid) {
        maid.getPersistentData().remove(NEW_START);
    }

    public static void requireReturn(EntityMaid maid) {
        leaveStation(maid);
        maid.getPersistentData().putBoolean(PENDING, true);
    }

    public static void begin(EntityMaid maid, BlockPos station, BlockPos spot) {
        requireReturn(maid);
        var tag = maid.getPersistentData();
        tag.putIntArray(SPOT, new int[]{spot.getX(), spot.getY(), spot.getZ()});
        tag.putString(DIM, StationAssign.dimension(maid.level()));
        tag.putLong(STATION, station.asLong());
    }

    public static boolean recalled(EntityMaid maid) {
        return maid.getPersistentData().getBoolean(RECALLED);
    }

    /** 必须在移动前保存矿点，反复召回也不允许用站顶覆盖原矿点。 */
    public static void recall(EntityMaid maid, BlockPos station) {
        if (!expected(maid,station) && !near(maid.blockPosition(),station))
            begin(maid,station,maid.blockPosition());
        else requireReturn(maid);
        maid.getPersistentData().putBoolean(RECALLED,true);
    }

    public static void resume(EntityMaid maid) {
        if (!recalled(maid)) return;
        maid.getPersistentData().remove(RECALLED);
        com.gzx.maidmining.ai.MineBehavior.forceRefresh(maid);
    }

    public static boolean pending(EntityMaid maid) {
        return maid.getPersistentData().contains(PENDING);
    }

    public static boolean expected(EntityMaid maid, BlockPos station) {
        var tag = maid.getPersistentData();
        // 兼容旧版没有 PENDING 的完整记录和残缺记录。站旁重载且来源不明时也不能开挖。
        return tag.contains(PENDING) || tag.contains(SPOT) || tag.contains(DIM) || tag.contains(STATION)
                || (near(maid.blockPosition(), station) && !tag.getBoolean(NEW_START));
    }

    public static BlockPos read(EntityMaid maid, BlockPos station) {
        var tag = maid.getPersistentData();
        var level = maid.level();
        int[] saved = tag.getIntArray(SPOT);
        if (station == null || saved.length != 3 || !StationAssign.local(maid)
                || !StationAssign.dimension(level).equals(tag.getString(DIM))
                || !tag.contains(STATION, Tag.TAG_LONG) || station.asLong() != tag.getLong(STATION)) return null;
        BlockPos spot = new BlockPos(saved[0], saved[1], saved[2]);
        if (spot.equals(station) || !level.isInWorldBounds(spot) || !level.isInWorldBounds(spot.above())) return null;
        return spot;
    }

    // 只允许玩家用御币确认丢失后的新矿点。工牌自动续派不能解除等待。
    public static boolean confirmSite(EntityMaid maid, BlockPos station) {
        if (!station.equals(StationAssign.station(maid)) || !StationAssign.local(maid)
                || !expected(maid, station) || read(maid, station) != null) return true;
        requireReturn(maid);
        if (near(maid.blockPosition(), station)) return false;
        clear(maid);
        return true;
    }

    static void clear(EntityMaid maid) {
        var tag = maid.getPersistentData();
        tag.remove(SPOT);
        tag.remove(DIM);
        tag.remove(STATION);
        tag.remove(PENDING);
        tag.remove(RECALLED);
        tag.remove(NEW_START);
    }
}
