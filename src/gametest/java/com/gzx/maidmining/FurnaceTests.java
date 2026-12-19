package com.gzx.maidmining;

import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.List;

@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class FurnaceTests {
    @GameTest(template="sandbox")
    public static void rejectFuel(GameTestHelper h) {
        var full = new ItemStackHandler(1);
        full.setStackInSlot(0, new ItemStack(Items.DIAMOND,64));
        var source = new ItemStackHandler(1);
        source.setStackInSlot(0,new ItemStack(Items.COAL,16));
        var furnace = new ItemStackHandler(3) {
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return simulate ? ItemStack.EMPTY : stack;
            }
        };
        boolean moved = Smelting.transfer(h.getLevel(),h.absolutePos(net.minecraft.core.BlockPos.ZERO),
                full, List.of(source),furnace,1,true);
        h.assertTrue(!moved && source.getStackInSlot(0).getCount()==16 && full.getStackInSlot(0).getCount()==64,
                "fuel lost after refusal");
        h.succeed();
    }
}
