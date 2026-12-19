package com.gzx.maidmining.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 「自主采矿站」—— 给「自主采矿」任务用的独立工作站。
 *
 * <p>和「女仆矿业工作站」分开，是因为两者的玩法完全不同：</p>
 * <ul>
 *   <li>矿业工作站：按区域挖 → 需要「重新发放工作区」</li>
 *   <li>自主采矿站：不圈地 → 只当"家"和卸货点，不该有区域概念</li>
 * </ul>
 * <p>方块本体和行为逻辑复用父类，只把「是不是自主站」标出来。</p>
 */
public class AutoStationBlock extends MiningStationBlock {

    public AutoStationBlock(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isAutoStation() {
        return true;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AutoStationBlockEntity(pos, state);
    }
}
