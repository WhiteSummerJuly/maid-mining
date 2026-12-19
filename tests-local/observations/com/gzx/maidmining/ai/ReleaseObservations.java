package com.gzx.maidmining.ai;

import com.gzx.maidmining.MaidMining;
import com.gzx.maidmining.Smelting;
import com.gzx.maidmining.world.AutoReturn;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 仅记录现状。测试完成表示场景正常运行，观察到的行为不一定是预期行为。 */
@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class ReleaseObservations {
    // 对照：同一个位置有支撑时回到原位，脚下悬空时尝试安全邻格。保留原 livePaused 断言。
    @GameTest(template="field", batch="observationReturn")
    public static void unsupportedOrigin(GameTestHelper h) {
        var level = h.getLevel();
        var p = FurtherTests.center(h);
        var station = p.east(11);
        var alternate = p.west().north();
        level.setBlockAndUpdate(station, MaidMining.AUTO_STATION.get().defaultBlockState());
        level.setBlockAndUpdate(station.above().north(), Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(alternate.below(), Blocks.BEDROCK.defaultBlockState());
        for (boolean supported : new boolean[]{true, false}) {
            level.setBlockAndUpdate(p.below(), (supported ? Blocks.BEDROCK : Blocks.AIR).defaultBlockState());
            var m = FurtherTests.miner(h,p);
            StationAssign.assignAuto(m,station);
            h.assertTrue(MineBehavior.recall(m,station) && p.equals(AutoReturn.read(m,station)),
                    "original coordinate not recorded");
            AutoReturn.resume(m);
            for (int i=0; i<41; i++) FurtherTests.tick(h,m);
            var arrived = m.blockPosition();
            boolean safe = level.getBlockState(arrived.below()).isSolid()
                    && level.noCollision(m,m.getBoundingBox()) && !AutoReturn.near(arrived,station);
            System.out.println("OBSERVATION return-floor supported="+supported
                    +" offset="+arrived.subtract(p)+" safe="+safe);
            h.assertTrue(arrived.equals(supported ? p : alternate) && safe && !AutoReturn.pending(m)
                    && level.getBlockState(station.above().north()).is(Blocks.STONE_BRICKS), "unintended landing");
            MineBehavior.forgetMaid(m.getUUID(), m.getId());
        }
        h.succeed();
    }

    @GameTest(template="field", batch="observationStation")
    public static void unloadedBinding(GameTestHelper h) {
        var level = h.getLevel();
        var p = FurtherTests.center(h);
        var m = FurtherTests.miner(h,p);
        var station = p.east(3);
        level.setBlockAndUpdate(station, MaidMining.MINING_STATION.get().defaultBlockState());
        StationAssign.assign(m,station,p,p);
        var area = FurtherTests.select(h,p.north(),p.north(),null);
        FurtherTests.use(h,area,m);
        h.assertTrue(StationAssign.boundTo(m, station), "loaded station control");
        // 模拟旧存档指向同维度未加载坐标，不强制加载远处区块。
        var far = p.east(4096);
        h.assertTrue(!level.hasChunkAt(far), "remote chunk already loaded");
        m.getPersistentData().putIntArray("maidmining_station", new int[]{far.getX(),far.getY(),far.getZ()});
        h.assertTrue(StationAssign.paused(m) && far.equals(StationAssign.station(m)), "missing paused state");
        FurtherTests.use(h,area,m);
        System.out.println("OBSERVATION unloaded-binding loadedKept=true simulatedUnloadedDetached="
                +(StationAssign.station(m)==null)+" pausedAfter="+StationAssign.paused(m));
        h.succeed();
    }

    @GameTest(template="field", batch="observationTemp")
    public static void occupiedPillar(GameTestHelper h) {
        var level = h.getLevel();
        var p = FurtherTests.center(h);
        var m = FurtherTests.miner(h,p.above());
        level.setBlockAndUpdate(p,Blocks.COBBLESTONE.defaultBlockState());
        PlacedTracker.record(level,p,level.getBlockState(p),m.getUUID());
        m.setNoAi(true);
        h.assertTrue(level.addFreshEntity(m) && PlacedTracker.isOurs(level,p), "missing actor or marker");
        var owner = m.getUUID();
        int first = PlacedTracker.cleanup(level,owner);
        boolean marked = PlacedTracker.isOurs(level,p);
        m.discard();
        int second = PlacedTracker.cleanup(level,owner);
        System.out.println("OBSERVATION occupied-pillar removedWhileOccupied="+first+" markedAfter="+marked
                +" removedOnRetry="+second+" stillPresent="+level.getBlockState(p).is(Blocks.COBBLESTONE));
        h.succeed();
    }

    @GameTest(template="field", batch="observationStorage")
    public static void sandInBarrel(GameTestHelper h) {
        var level = h.getLevel();
        var p = FurtherTests.center(h);
        var m = FurtherTests.miner(h,p.west());
        level.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        level.setBlockAndUpdate(p.east(),Blocks.FURNACE.defaultBlockState());
        level.setBlockAndUpdate(p.north(),Blocks.BARREL.defaultBlockState());
        var barrel = (BarrelBlockEntity)level.getBlockEntity(p.north());
        var oven = (AbstractFurnaceBlockEntity)level.getBlockEntity(p.east());
        barrel.setItem(0,new ItemStack(Items.SAND,4));
        barrel.setItem(1,new ItemStack(Items.COAL,1));
        Smelting.tick(level,m,p,4);
        for (int i=0;i<810;i++)
            AbstractFurnaceBlockEntity.serverTick(level,p.east(),level.getBlockState(p.east()),oven);
        System.out.println("OBSERVATION sand-in-barrel sandLeft="+barrel.getItem(0).getCount()
                +" coalLeft="+barrel.getItem(1).getCount()+" glass="+(oven.getItem(2).is(Items.GLASS)?oven.getItem(2).getCount():0));
        h.succeed();
    }
}
