package com.gzx.maidmining.ai;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;

/**
 * 从女仆背包里挑一个"便宜又合适"的方块来用（堵岩浆、垫脚、搭台阶）。
 *
 * <p>优先：圆石 / 泥土 / 石头 / 花岗岩…这些烂大街的；
 * 避免：钻石块、铁块、下界合金、刷怪笼、箱子、工作台之类有价值的。</p>
 */
final class BlockPicking {

    private BlockPicking() {
    }

    private static final java.util.List<Block> PREFER = java.util.List.of(
            Blocks.COBBLESTONE, Blocks.DIRT, Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE,
            Blocks.ANDESITE, Blocks.COBBLED_DEEPSLATE, Blocks.DEEPSLATE, Blocks.TUFF,
            Blocks.NETHERRACK, Blocks.BLACKSTONE, Blocks.BASALT);

    static int findSlot(IItemHandler inv) {
        int slot = -1, rank = PREFER.size();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem item)) continue;
            int index = PREFER.indexOf(item.getBlock());
            if (index >= 0 && index < rank && !OreHunter.isOre(item.getBlock().defaultBlockState())) {
                slot = i;
                rank = index;
            }
        }
        return slot;
    }
}
