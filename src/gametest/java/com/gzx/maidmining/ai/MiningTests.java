package com.gzx.maidmining.ai;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidSchedule;
import com.gzx.maidmining.MaidMining;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.HashSet;

@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class MiningTests {
    static EntityMaid miner(GameTestHelper h, BlockPos feet) {
        EntityMaid m = new EntityMaid(h.getLevel());
        m.setSchedule(MaidSchedule.ALL);
        m.setPos(feet.getX()+.5,feet.getY(),feet.getZ()+.5);
        m.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
        m.getPersistentData().putInt(MineBehavior.NBT_DEPTH, 1);
        return m;
    }
    static BlockPos center(GameTestHelper h) { return h.absolutePos(new BlockPos(5,3,5)); }
    static void tick(GameTestHelper h, EntityMaid m) {
        new MineBehavior().tick(h.getLevel(), m, h.getLevel().getGameTime());
    }

    @GameTest(template="sandbox")
    public static void protectedBlocks(GameTestHelper h) {
        var l = h.getLevel();
        var p = center(h);
        var m = miner(h,p);
        l.setBlockAndUpdate(p.north(), Blocks.CHEST.defaultBlockState());
        l.setBlockAndUpdate(p.south(), MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(), Blocks.FURNACE.defaultBlockState());
        l.setBlockAndUpdate(p.west(), Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.west(3), Blocks.STONE.defaultBlockState());
        StationAssign.assign(m,p.south(),p.offset(-1,0,-1),p.offset(1,0,1));
        tick(h,m);
        h.assertTrue(l.getBlockState(p.west()).isAir(),"adjacent stone not mined");
        for (var pos : new BlockPos[]{p.north(),p.south(),p.east(),p.west(3)})
            h.assertTrue(MineBehavior.harvest(l,m,pos)==0 && !l.getBlockState(pos).isAir(),"protected " + pos);
        h.succeed();
    }

    @GameTest(template="sandbox")
    public static void pauseAndRebind(GameTestHelper h) {
        var l = h.getLevel();
        var p = center(h);
        var m = miner(h,p);
        l.setBlockAndUpdate(p.north(), MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.south(), MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(), Blocks.STONE.defaultBlockState());
        StationAssign.assignAuto(m,p.north());
        h.assertTrue(MaidMining.isAutoTask(m),"auto not selected");
        var station = (MiningStationBlockEntity)l.getBlockEntity(p.south());
        station.setPaused(true);
        StationAssign.assign(m,p.south(),p.east(),p.east());
        station.inventory().insertItem(0,new ItemStack(MaidMining.MINING_GOHEI.get()),false);
        h.assertTrue(!MaidMining.isAutoTask(m) && !StationAssign.boundTo(m,p.north()),"still auto or bound to old station");
        h.assertTrue(StationAssign.paused(m),"assignment resumed station");
        tick(h,m);
        h.assertTrue(!l.getBlockState(p.east()).isAir(),"worked while paused");
        station.setPaused(false);
        m.getPersistentData().putBoolean("maidmining_paused",true);
        tick(h,m);
        h.assertTrue(l.getBlockState(p.east()).isAir(),"legacy pause stopped work");
        h.succeed();
    }

    @GameTest(template="sandbox")
    public static void scheduleRange(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        var s=p.east();
        l.setBlockAndUpdate(s,MaidMining.MINING_STATION.get().defaultBlockState());
        StationAssign.assign(m,s,p,p);
        tick(h,m);
        var sp=m.getSchedulePos();
        sp.setWorkPos(s);
        sp.setIdlePos(p.south());
        sp.setSleepPos(p.west());
        sp.setConfigured(true);
        m.restrictTo(s,12);
        sp.restrictTo(m);
        h.assertTrue(m.getRestrictRadius()>=256 && m.isWithinRestriction(s.offset(15,0,15)),"TLM overwrote mining radius " + m.getRestrictRadius());
        h.assertTrue(sp.getSleepPos().equals(p.west()) && sp.getIdlePos().equals(p.south()),"changed rest schedule");
        h.succeed();
    }

    @GameTest(template="sandbox",batch="auto")
    public static void autoProbe(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.below(2),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.west(),MaidMining.AUTO_STATION.get().defaultBlockState());
        m.getPersistentData().putInt("maidmining_mode",1);
        StationAssign.assignAuto(m,p.west());
        tick(h,m);
        h.assertTrue(l.getBlockState(p.below()).isAir(),"auto did not probe with legacy ore mode");
        h.succeed();
    }

    @GameTest(template="sandbox",batch="ores")
    public static void autoFirstScan(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.below(2),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.DIAMOND_ORE.defaultBlockState());
        l.setBlockAndUpdate(p.east(2),Blocks.DIAMOND_ORE.defaultBlockState());
        l.setBlockAndUpdate(p.west(),MaidMining.AUTO_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,p.west());
        tick(h,m);
        h.assertTrue(l.getBlockState(p.east()).isAir() && !l.getBlockState(p.below()).isAir(),"first scan lost");
        var found=new HashSet<BlockPos>();
        OreHunter.expandVein(l,p.east(),Blocks.DIAMOND_ORE.defaultBlockState(),found,64,null);
        h.assertTrue(found.contains(p.east(2)),"lost vein after breaking");
        h.succeed();
    }

    @GameTest(template="sandbox")
    public static void placedOwnership(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var a=java.util.UUID.randomUUID();
        var b=java.util.UUID.randomUUID();
        l.setBlockAndUpdate(p,Blocks.STONE.defaultBlockState());
        PlacedTracker.record(l,p,l.getBlockState(p),a);
        h.assertTrue(PlacedTracker.cleanup(l,b)==0 && PlacedTracker.isOurs(l,p),"wrong owner");
        l.setBlockAndUpdate(p,Blocks.CHEST.defaultBlockState());
        h.assertTrue(PlacedTracker.cleanup(l,a)==0 && l.getBlockState(p).is(Blocks.CHEST),"destroyed replacement");
        h.succeed();
    }

    @GameTest(template="sandbox")
    public static void twoWorkers(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var a=miner(h,p.west(4));
        var b=miner(h,p.east());
        l.setBlockAndUpdate(p,Blocks.STONE.defaultBlockState());
        StationAssign.assign(a,null,p,p);
        StationAssign.assign(b,null,p,p);
        tick(h,a);
        tick(h,b);
        h.assertTrue(!l.getBlockState(p).isAir(),"stole claimed target");
        MineBehavior.forceRefresh(a);
        h.runAfterDelay(12,()->{
            tick(h,b);
            h.assertTrue(l.getBlockState(p).isAir(),"did not retry released target");
            h.succeed();
        });
    }

    @GameTest(template="field", batch="navigation",timeoutTicks=650)
    public static void diagonalRoundTrip(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(3,3,3));
        var end=p.offset(15,0,15);
        for(var pos:BlockPos.betweenClosed(p.offset(-2,-1,-2),end.offset(2,-1,2)))
            l.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(end,Blocks.IRON_ORE.defaultBlockState());
        var m=miner(h,p.east());
        m.setTame(true,true);
        m.setOwnerUUID(java.util.UUID.randomUUID());
        m.setHunger(20);
        m.setInSittingPose(false);
        l.addFreshEntity(m);
        StationAssign.assign(m,p,p,end);
        m.getSchedulePos().setWorkPos(p);
        m.getSchedulePos().setConfigured(true);
        h.succeedWhen(()->{
            h.assertTrue(l.getBlockState(end).isAir(), "failed outbound " + m.blockPosition()+" r="+m.getRestrictRadius()+" "+MineBehavior.status(m));
            h.assertTrue(m.blockPosition().distSqr(p)<=16, "failed return " + m.blockPosition()+" "+MineBehavior.status(m));
            h.assertTrue(MineBehavior.status(m).equals("熔炼中") || MineBehavior.status(m).equals("已完工"),"missing finish phase");
            m.discard();
        });
    }

    @GameTest(template="sandbox",batch="stairs")
    public static void stairIsolation(GameTestHelper h) {
        var p=center(h);
        var m=miner(h,p);
        m.getPersistentData().putInt(MineBehavior.NBT_DEPTH,5);
        StationAssign.assign(m,null,p.offset(-4,0,-4),p.offset(4,0,4));
        tick(h,m);
        h.assertTrue(MineBehavior.hasStairs(m),"missing stairs");
        var other=miner(h,p);
        StationAssign.assign(other,null,p,p.east());
        tick(h,other);
        h.assertTrue(!MineBehavior.nearStairEnd(other) && !MineBehavior.hasStairs(other),"inherited another route");
        StationAssign.assign(m,null,p,p.east());
        tick(h,m);
        h.assertTrue(!MineBehavior.hasStairs(m),"old stair cells survived reassign");
        h.succeed();
    }

    @GameTest(template="sandbox",batch="pause")
    public static void menuCommands(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        var be=(MiningStationBlockEntity)l.getBlockEntity(p);
        var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l);
        var menu=new com.gzx.maidmining.menu.StationMenu(1,player.getInventory(),p);
        menu.clickMenuButton(player,2);
        menu.clickMenuButton(player,2);
        menu.broadcastChanges();
        h.assertTrue(be.paused() && menu.data().get(2)==1,"duplicate pause reversed state");
        menu.clickMenuButton(player,3);
        menu.clickMenuButton(player,3);
        menu.broadcastChanges();
        h.assertTrue(!be.paused() && menu.data().get(2)==0,"duplicate resume reversed state");
        h.assertTrue(!be.inventory().insertItem(0,new ItemStack(Items.STONE),false).isEmpty(),"accepted foreign item");
        h.succeed();
    }

    @GameTest(template="field",batch="fullBag", timeoutTicks=150)
    public static void autoDelivery(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var station=p.east(12);
        var m=miner(h,p);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(station.east(),Blocks.CHEST.defaultBlockState());
        for (int i=1;i<=4;i++) l.setBlockAndUpdate(p.below(i),Blocks.STONE.defaultBlockState());
        for (int i=0;i<m.getMaidInv().getSlots();i++)
            m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        StationAssign.assignAuto(m,station);
        tick(h,m);
        h.runAfterDelay(5,()->{
            h.assertTrue(l.getBlockState(p.below()).is(Blocks.STONE),"mined with full inventory");
            h.assertTrue(m.blockPosition().distSqr(station)<4,"full bag did not trigger return " + MineBehavior.status(m));
            // 丢弃内存状态，模拟重启后由同一站、同一维度的持久化现场恢复卸货。
            MineBehavior.forgetMaid(m.getUUID(),m.getId());
            for (int n=0;n<41;n++) tick(h,m);
            var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)l.getBlockEntity(station.east());
            h.assertTrue(!chest.isEmpty(),"nothing deposited");
            h.assertTrue(m.blockPosition().distSqr(p)<12,"did not return to mine " + m.blockPosition());
            h.succeed();
        });
    }

    @GameTest(template="sandbox",batch="badge")
    public static void badgeBinding(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var m=miner(h,p);
        var badge=new ItemStack(MaidMining.MINING_BADGE.get());
        m.getMaidBauble().setStackInSlot(0,badge);
        l.setBlockAndUpdate(p.east(),MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.west(),MaidMining.AUTO_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,p.west());
        StationAssign.assign(m,p.east(),p,p.east());
        h.assertTrue(!StationAssign.boundTo(m,p.west()),"old station still bound");
        var stack=m.getMaidBauble().getStackInSlot(0);
        h.assertTrue(p.east().equals(com.gzx.maidmining.item.MiningBadgeItem.stationOf(stack)),"badge not updated");
        var tag=stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
        tag.putBoolean("NewBinding",true);
        tag.putUUID("BadgeStationId",((MiningStationBlockEntity)l.getBlockEntity(p.west())).stationId());
        tag.putIntArray("BadgeStation",new int[]{p.west().getX(),p.getY(),p.getZ()});
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(tag));
        m.tickCount=40;
        new com.gzx.maidmining.bauble.BadgeBauble().onTick(m,stack);
        h.assertTrue(StationAssign.boundTo(m,p.west()) && !StationAssign.boundTo(m,p.east())
            && MaidMining.isAutoTask(m),"explicit badge binding was overwritten");
        h.succeed();
    }

    @GameTest(template="sandbox",batch="blocked")
    public static void unreachableOre(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var m=miner(h,p);
        var ore=p.east(5);
        l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.below(2),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(ore,Blocks.DIAMOND_ORE.defaultBlockState());
        m.setTask(MaidMining.AUTO_MINING_TASK);
        for(int i=0;i<81;i++) tick(h,m);
        h.assertTrue(!l.getBlockState(p.below()).isAir(),"unexpected early probe");
        tick(h,m);
        h.assertTrue(l.getBlockState(p.below()).isAir(),"timeout did not allow probe");
        h.assertTrue(l.getBlockState(p.east()).is(Blocks.BEDROCK),"bedrock removed");
        h.succeed();
    }

    @GameTest(template="sandbox",batch="stairs2")
    public static void repairStep(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        m.getPersistentData().putInt(MineBehavior.NBT_DEPTH,6);
        var first=p.offset(-3,0,-3);
        var step=first.south();
        l.setBlockAndUpdate(first, MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(step.below(), Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(step, Blocks.GRAVEL.defaultBlockState());
        m.setPos(step.getX()+1.5,step.getY()+1,step.getZ()+0.5);
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,8));
        StationAssign.assign(m,first,first,first.offset(7,0,7));
        tick(h,m);
        h.assertTrue(MineBehavior.isStairCell(m,step) && l.getBlockState(step).isAir(),"gravel step not excavated");
        for (int i=1;i<=9;i++) h.runAfterDelay(i,()->tick(h,m));
        h.runAfterDelay(11,()->{
            h.assertTrue(l.getBlockState(step).is(Blocks.COBBLESTONE),"step not filled " + l.getBlockState(step) + " slot=" + BlockPicking.findSlot(m.getMaidInv())+" phase="+MineBehavior.status(m));
            PlacedTracker.cleanup(l,m.getUUID());
            h.assertTrue(l.getBlockState(step).is(Blocks.COBBLESTONE),"permanent step removed");
            h.succeed();
        });
    }

    @GameTest(template="sandbox",batch="config")
    public static void depthChange(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var m=miner(h,p);
        m.getPersistentData().putBoolean("maidmining_torch_enabled",false);
        l.setBlockAndUpdate(p.east(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.east().below(),Blocks.STONE.defaultBlockState());
        StationAssign.assign(m,null,p.east(),p.east());
        tick(h,m);
        h.assertTrue(l.getBlockState(p.east().below()).is(Blocks.STONE),"depth overrun");
        m.getPersistentData().putInt(MineBehavior.NBT_DEPTH,2);
        tick(h,m);
        h.assertTrue(l.getBlockState(p.east().below()).isAir(),"depth change ignored");
        h.succeed();
    }

    private static EntityMaid delivery(GameTestHelper h) {
        var l = h.getLevel();
        var spot = center(h);
        var station = spot.east(12);
        var m = miner(h,spot);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(station.east(),Blocks.CHEST.defaultBlockState());
        l.setBlockAndUpdate(spot.below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(spot.north().below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(station.west().below(),Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(station.west().below(2),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(station.west(2),Blocks.DIAMOND_ORE.defaultBlockState());
        for (int i = 0; i < m.getMaidInv().getSlots(); i++)
            m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        StationAssign.assignAuto(m,station);
        tick(h,m);
        h.assertTrue(m.blockPosition().equals(station.west()),"not at delivery pad: " + m.blockPosition());
        return m;
    }

    private static void checkWait(GameTestHelper h, EntityMaid m) {
        var l = h.getLevel();
        var st = center(h).east(12);
        for (int n = 0; n < 130; ++n) tick(h,m);
        h.assertTrue(MineBehavior.status(m).contains("返程点缺失"),"unexpected state: " + MineBehavior.status(m));
        h.assertTrue(!MineBehavior.allowPlacement(l,m,st.north()) && !MineBehavior.mayBreak(l,m,st.west(2)),
                "waiting maid can still alter blocks");
        h.assertTrue(l.getBlockState(st.west().below()).is(Blocks.STONE_BRICKS)
                && l.getBlockState(st.west(2)).is(Blocks.DIAMOND_ORE),"damaged a building beside the station");
    }

    @GameTest(template="field",batch="returnConfig")
    public static void configDuringDelivery(GameTestHelper h) {
        var l = h.getLevel();
        var m = delivery(h);
        var spot = center(h);
        var station = spot.east(12);
        var t = m.getPersistentData();
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l);
        h.assertTrue(l.addFreshEntity(m),"could not register maid for menu");
        try {
            var menu = new com.gzx.maidmining.menu.MiningConfigMenu(7,player.getInventory(),m.getId(),true);
            for (int button : new int[]{6,0,2,4})
                h.assertTrue(menu.clickMenuButton(player,button),"rejected config " + button);
            h.assertTrue(spot.equals(com.gzx.maidmining.world.AutoReturn.read(m,station))
                    && t.getBoolean("maidmining_return_pending"),"menu deleted the return record");
            for (int n = 0; n < 20; ++n) tick(h,m);
            h.assertTrue(MineBehavior.status(m).equals("卸货中"),"expected unload");
            for (int button : new int[]{1,3,5,6}) menu.clickMenuButton(player,button);
            for (int n = 0; n < 21; ++n) tick(h,m);
            h.assertTrue(m.blockPosition().equals(spot),"settings interrupted return or reset timer");
            h.assertTrue(t.getInt("maidmining_ore_tier") == 2 && !t.getBoolean("maidmining_torch_enabled"),
                    "settings reverted");
            h.assertTrue(!t.contains("maidmining_return_pending") && !t.contains("maidmining_auto_spot")
                    && !t.contains("maidmining_return_station") && !t.contains("maidmining_return_dim"),
                    "record left after successful return");
            h.assertTrue(l.getBlockState(station.west(2)).is(Blocks.DIAMOND_ORE),"dug during settings change");
        } finally {
            m.discard();
        }
        h.succeed();
    }

    @GameTest(template="field",batch="returnLegacy")
    public static void legacyReturnAndRefresh(GameTestHelper h) {
        var m = delivery(h);
        var t = m.getPersistentData();
        t.remove("maidmining_return_pending"); // 0.3.2 的三项旧数据
        MineBehavior.forgetMaid(m.getUUID(),m.getId());
        tick(h,m);
        h.assertTrue(t.getBoolean("maidmining_return_pending"),"legacy return not migrated");
        t.putInt("maidmining_ore_tier",2);
        MineBehavior.forceRefresh(m);
        StationAssign.assignAuto(m,center(h).east(12));
        for (int n = 0; n < 41; ++n) tick(h,m);
        h.assertTrue(m.blockPosition().equals(center(h)),"return lost on same station refresh");
        h.succeed();
    }

    @GameTest(template="field",batch="returnMissing")
    public static void missingSpotStopsWork(GameTestHelper h) {
        var m = delivery(h);
        tick(h,m);
        var t = m.getPersistentData();
        t.remove("maidmining_auto_spot");
        checkWait(h,m);
        t.remove("maidmining_return_dim");
        t.remove("maidmining_return_station");
        MineBehavior.forgetMaid(m.getUUID(),m.getId());
        t.putInt("maidmining_ore_tier",1);
        checkWait(h,m);
        StationAssign.assignAuto(m,center(h).east(12));
        checkWait(h,m);
        h.succeed();
    }

    @GameTest(template="field",batch="returnInvalid")
    public static void invalidRecordStopsWork(GameTestHelper h) {
        var m = delivery(h);
        tick(h,m);
        var t = m.getPersistentData();
        var orig = t.copy();
        for (int i = 0; i < 6; i++) {
            t.merge(orig);
            t.remove("maidmining_return_pending");
            switch (i) {
                case 0 -> t.putString("maidmining_return_dim","minecraft:the_nether");
                case 1 -> t.putLong("maidmining_return_station",center(h).asLong());
                case 2 -> t.putIntArray("maidmining_auto_spot",new int[]{1,2});
                case 3 -> t.putIntArray("maidmining_auto_spot",new int[]{0,Integer.MAX_VALUE,2});
                case 4 -> t.remove("maidmining_return_station");
                case 5 -> t.remove("maidmining_return_dim");
            }
            MineBehavior.forgetMaid(m.getUUID(),m.getId());
            checkWait(h,m);
        }
        h.succeed();
    }

    @GameTest(template="field",batch="returnBlocked")
    public static void blockedLandingRetries(GameTestHelper h) {
        var m = delivery(h);
        var l = h.getLevel();
        var p = center(h);
        for (BlockPos b : BlockPos.betweenClosed(p.offset(-1,-3,-1),p.offset(1,4,1)))
            l.setBlockAndUpdate(b,Blocks.STONE.defaultBlockState());
        for (int n = 0; n < 41; n++) tick(h,m);
        h.assertTrue(MineBehavior.status(m).equals("等待安全返回点")
                && m.getPersistentData().getBoolean("maidmining_return_pending")
                && !MineBehavior.mayBreak(l,m,p.east(10)),"unsafe landing was accepted");
        l.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());
        l.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
        for (int n = 0; n < 40; n++) tick(h,m);
        h.assertTrue(m.blockPosition().equals(p),"did not retry after clearing mine");
        h.succeed();
    }

    @GameTest(template="field",batch="returnRecovery")
    public static void erasedLegacyReturnAndGoheiRecovery(GameTestHelper h) {
        var m = delivery(h);
        tick(h,m); // 卸货后所有返程相关键都被 0.3.2 擦掉
        var t = m.getPersistentData();
        for (var key : new String[]{"maidmining_return_pending","maidmining_return_station",
                "maidmining_return_dim","maidmining_auto_spot"}) t.remove(key);
        MineBehavior.forgetMaid(m.getUUID(),m.getId());
        checkWait(h,m);
        var l = h.getLevel();
        var station = center(h).east(12);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l);
        var gohei = new ItemStack(MaidMining.MINING_GOHEI.get());
        var binding = new net.minecraft.nbt.CompoundTag();
        binding.putIntArray("Station",new int[]{station.getX(),station.getY(),station.getZ()});
        binding.putString("StationDim",StationAssign.dimension(l));
        gohei.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(binding));
        gohei.getItem().interactLivingEntity(gohei,player,m,InteractionHand.MAIN_HAND);
        checkWait(h,m);
        var site = center(h).south(3);
        m.setPos(site.getX()+.5,site.getY(),site.getZ()+.5);
        l.setBlockAndUpdate(site.below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(site.east(),Blocks.DIAMOND_ORE.defaultBlockState());
        MineBehavior.forceRefresh(m);
        tick(h,m);
        h.assertTrue(l.getBlockState(site.east()).is(Blocks.DIAMOND_ORE)
                && MineBehavior.status(m).contains("返程点缺失"),"moved without confirmation");
        gohei.getItem().interactLivingEntity(gohei,player,m,InteractionHand.MAIN_HAND);
        tick(h,m);
        h.assertTrue(l.getBlockState(site.east()).isAir() && !t.contains("maidmining_return_pending"),
                "gohei did not resume at new mine: " + MineBehavior.status(m));
        h.succeed();
    }

    private static EntityMaid reload(GameTestHelper h, EntityMaid m) {
        var data = m.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        MineBehavior.forgetMaid(m.getUUID(),m.getId());
        var copy = new EntityMaid(h.getLevel());
        copy.load(data);
        h.assertTrue(copy.getUUID().equals(m.getUUID()) && MaidMining.isAutoTask(copy),"maid data not restored");
        return copy;
    }

    @GameTest(template="field",batch="returnSave")
    public static void entitySaveRoundTrip(GameTestHelper h) {
        var m = delivery(h);
        tick(h,m);
        m.getPersistentData().putInt("maidmining_ore_tier",2);
        var loaded = reload(h,m);
        for (int n = 0; n < 41; n++) tick(h,loaded);
        h.assertTrue(loaded.blockPosition().equals(center(h))
                && !loaded.getPersistentData().contains("maidmining_return_pending"),"saved trip did not finish");
        for (int i = 0; i < loaded.getMaidInv().getSlots(); ++i)
            loaded.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        tick(h,loaded);
        tick(h,loaded);
        loaded.getPersistentData().remove("maidmining_auto_spot");
        tick(h,loaded);
        var waiting = reload(h,loaded);
        checkWait(h,waiting);
        h.succeed();
    }

    @GameTest(template="field",batch="returnBoundary")
    public static void blockedReturnAtUnloadingBoundary(GameTestHelper h) {
        var p = center(h);
        var l = h.getLevel();
        var station = p.east(5);
        var m = miner(h,p);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(station.east(),Blocks.CHEST.defaultBlockState());
        l.setBlockAndUpdate(station.west().below(),Blocks.STONE_BRICKS.defaultBlockState());
        for (int i = 0; i < m.getMaidInv().getSlots(); ++i)
            m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        StationAssign.assignAuto(m,station);
        tick(h,m);
        // 把原点与相邻格全部封住，只留一个卸货区内的空位。
        for (BlockPos b : BlockPos.betweenClosed(p.offset(-1,-3,-1),p.offset(1,4,1)))
            l.setBlockAndUpdate(b,Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.AIR.defaultBlockState());
        l.setBlockAndUpdate(p.east().above(),Blocks.AIR.defaultBlockState());
        for (int n = 0; n < 41; ++n) tick(h,m);
        h.assertTrue(MineBehavior.status(m).equals("等待安全返回点")
                && m.blockPosition().equals(station.west()),"accepted a fallback inside station zone");
        l.setBlockAndUpdate(p.west(),Blocks.AIR.defaultBlockState());
        l.setBlockAndUpdate(p.west().above(),Blocks.AIR.defaultBlockState());
        for (int n = 0; n < 40; ++n) tick(h,m);
        h.assertTrue(m.blockPosition().equals(p.west()),"safe fallback outside station not used");
        h.succeed();
    }
}
