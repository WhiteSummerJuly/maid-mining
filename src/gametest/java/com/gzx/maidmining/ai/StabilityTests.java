package com.gzx.maidmining.ai;

import com.gzx.maidmining.*;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.world.AutoReturn;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.neoforge.gametest.*;
import static com.gzx.maidmining.ai.MiningTests.*;

@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class StabilityTests {
    @GameTest(template="field",batch="tiers")
    public static void vanillaTiersAndWear(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        Item[] tools={Items.WOODEN_PICKAXE,Items.GOLDEN_PICKAXE,Items.STONE_PICKAXE,
                Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE};
        Block[] blocks={Blocks.STONE,Blocks.IRON_ORE,Blocks.DIAMOND_ORE,Blocks.ANCIENT_DEBRIS};
        int[] tiers={0,0,1,2,3,3};
        for (int i=0;i<tools.length;i++) for(int j=0;j<blocks.length;j++) {
            var pos=p.offset(i,0,j);
            var m=miner(h,pos.west());
            var tool=new ItemStack(tools[i]);
            tool.setDamageValue(3);
            m.setItemInHand(InteractionHand.MAIN_HAND,tool);
            l.setBlockAndUpdate(pos,blocks[j].defaultBlockState());
            StationAssign.assign(m,null,pos,pos);
            tick(h,m);
            boolean ok=tiers[i]>=j;
            h.assertTrue(l.getBlockState(pos).isAir()==ok,"tier mismatch "+tools[i]+" "+blocks[j]);
            h.assertTrue(m.getMaidInv().getStackInSlot(0).isEmpty()!=ok,"drop mismatch "+tools[i]+" "+blocks[j]);
            h.assertTrue(m.getMainHandItem().is(tools[i]) && m.getMainHandItem().getDamageValue()==3,"tool worn down");
        }
        h.succeed();
    }

    @GameTest(template="field",batch="upgrade")
    public static void upgradePick(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        var ore=p.east();
        l.setBlockAndUpdate(ore,Blocks.DIAMOND_ORE.defaultBlockState());
        StationAssign.assign(m,null,ore,ore);
        m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE_PICKAXE));
        tick(h,m);
        h.runAfterDelay(12,()->{
            tick(h,m);
            h.assertTrue(l.getBlockState(ore).is(Blocks.DIAMOND_ORE) && MineBehavior.status(m).contains("镐等级"),"clear skipped ore");
            m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.IRON_PICKAXE));
            tick(h,m);
            h.assertTrue(l.getBlockState(ore).isAir() && m.getMaidInv().getStackInSlot(0).is(Items.DIAMOND),"did not resume");
            h.assertTrue(m.getMainHandItem().getDamageValue()==0,"upgrade wore out");
            h.succeed();
        });
    }

    @GameTest(template="field",batch="autoTool")
    public static void oreModesAndTunnel(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        for(int i=0;i<2;i++){
            var pos=p.south(i*6);
            var m=miner(h,pos);
            if(i==0) m.setTask(MaidMining.AUTO_MINING_TASK);
            else {
                m.getPersistentData().putInt("maidmining_mode",1);
                StationAssign.assign(m,null,pos,pos.east(5));
            }
            l.setBlockAndUpdate(pos.east(),Blocks.DIAMOND_ORE.defaultBlockState());
            m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.GOLDEN_PICKAXE));
            tick(h,m);
            h.assertTrue(!OreTunnel.step(l,m,pos.east(5)) && MineBehavior.harvest(l,m,pos.east())==0
                    && l.getBlockState(pos.east()).is(Blocks.DIAMOND_ORE),"wrong-tool tunnelling or probe");
            m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.IRON_PICKAXE));
            tick(h,m);
            h.assertTrue(l.getBlockState(pos.east()).isAir() && m.getMainHandItem().getDamageValue()==0,"ore mode pick upgrade");
        }
        h.succeed();
    }

    @GameTest(template="field",batch="oven")
    public static void furnaceAndBlast(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.FURNACE.defaultBlockState());
        l.setBlockAndUpdate(p.west(),Blocks.BLAST_FURNACE.defaultBlockState());
        l.setBlockAndUpdate(p.north(),Blocks.FURNACE.defaultBlockState());
        var a=(AbstractFurnaceBlockEntity)l.getBlockEntity(p.east());
        var b=(AbstractFurnaceBlockEntity)l.getBlockEntity(p.west());
        var other=(AbstractFurnaceBlockEntity)l.getBlockEntity(p.north());
        other.setItem(0,new ItemStack(Items.RAW_GOLD,3));
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.WOODEN_SWORD));
        m.getMaidInv().setStackInSlot(1,new ItemStack(Items.COAL,32));
        m.getMaidInv().setStackInSlot(2,new ItemStack(Items.RAW_IRON,32));
        Smelting.tick(l,m,p,4);
        for(var f: new AbstractFurnaceBlockEntity[]{a,b}){
            h.assertTrue(f.getItem(0).is(Items.RAW_IRON) && f.getItem(1).is(Items.COAL),"did not supply furnace");
            f.setItem(0,ItemStack.EMPTY);
            f.setItem(2,new ItemStack(Items.IRON_INGOT,16));
        }
        Smelting.tick(l,m,p,4);
        int iron=0;
        for(int i=0;i<m.getAvailableBackpackInv().getSlots();i++){
            var stack=m.getMaidInv().getStackInSlot(i);
            if(stack.is(Items.IRON_INGOT))iron+=stack.getCount();
        }
        h.assertTrue(iron==32 && m.getMaidInv().getStackInSlot(0).is(Items.WOODEN_SWORD),"lost iron or burned sword");
        h.assertTrue(other.getItem(1).isEmpty() && other.getItem(0).getCount()==3,"interfered with occupied furnace");
        h.succeed();
    }

    @GameTest(template="field",batch="repeatedRecall")
    public static void recalledRoundTrip(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var st=p.east(11);
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.below(),Blocks.BEDROCK.defaultBlockState());
        StationAssign.assignAuto(m,st);
        MineBehavior.recall(m,st);
        MineBehavior.recall(m,st);
        StationAssign.assignAuto(m,st);
        var copy=new com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid(l);
        copy.load(m.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        for(int i=0;i<80;i++)tick(h,copy);
        h.assertTrue(AutoReturn.recalled(copy) && p.equals(AutoReturn.read(copy,st))
                && copy.blockPosition().equals(st.above()),"lost recall on repeat or reload");
        AutoReturn.resume(copy);
        for(int i=0;i<41;i++)tick(h,copy);
        h.assertTrue(!AutoReturn.pending(copy) && copy.blockPosition().equals(p),"did not leave station safely");
        h.succeed();
    }
}
