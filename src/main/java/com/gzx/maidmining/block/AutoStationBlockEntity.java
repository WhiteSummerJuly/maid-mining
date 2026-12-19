package com.gzx.maidmining.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 自主采矿站的方块实体：复用矿业工作站的全部存储/状态，只标记「我是自主站」。
 */
public class AutoStationBlockEntity extends MiningStationBlockEntity {

    public AutoStationBlockEntity(BlockPos pos, BlockState state) {
        super(com.gzx.maidmining.MaidMining.AUTO_STATION_BE.get(), pos, state);
    }

    @Override
    public boolean isAutoStation() {
        return true;
    }
}
