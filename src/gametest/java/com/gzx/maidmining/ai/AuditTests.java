package com.gzx.maidmining.ai;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.*;
import com.gzx.maidmining.bauble.BadgeBauble;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.item.MiningGoheiItem;
import com.gzx.maidmining.menu.StationMenu;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import static com.gzx.maidmining.ai.MiningTests.*;

// 0.3.3 复查场景。任何旧问题再次出现均使 GameTest 失败。
@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class AuditTests {
    static void result(String name, boolean detected, String detail) {
        if (detected) throw new AssertionError(name+" "+detail);
        System.out.println("AUDITCHECK "+ name +" "+ (detected ? "REPRODUCED " : "NOT_SEEN ") + detail);
    }

    @GameTest(template="field",batch="auditRecall")
    public static void activeRecall(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var station=p.east(12);
        var wall=station.above().north();
        var m=miner(h,p);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(p.below(),Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.DIAMOND_ORE.defaultBlockState());
        StationAssign.assignAuto(m,station);
        m.setNoAi(true);
        h.assertTrue(l.addFreshEntity(m),"cannot register maid");
        tick(h,m);
        h.assertTrue(l.getBlockState(p.east()).isAir(),"did not start mining");
        var player=FakePlayerFactory.getMinecraft(l);
        var menu=new StationMenu(5,player.getInventory(),station);
        h.assertTrue(menu.clickMenuButton(player,0) && m.blockPosition().equals(station.above()),"recall failed");
        h.runAfterDelay(6,()->{
            tick(h,m);
            result("manual-recall",l.getBlockState(wall).isAir(),"station wall="+l.getBlockState(wall)+" stillAuto="+MaidMining.isAutoTask(m));
            m.discard();
            h.succeed();
        });
    }

    @GameTest(template="field",batch="auditSwap")
    public static void swapStationType(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var station=p.west();
        var m=miner(h,p);
        var badge=new ItemStack(MaidMining.MINING_BADGE.get());
        m.getMaidBauble().setStackInSlot(0,badge);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,station);
        ((MiningStationBlockEntity)l.getBlockEntity(station)).setPaused(true);
        l.setBlockAndUpdate(p.north(),Blocks.STONE_BRICKS.defaultBlockState());
        tick(h,m);
        l.destroyBlock(station,false);
        tick(h,m);
        h.assertTrue(l.getBlockState(p.north()).is(Blocks.STONE_BRICKS),"mined during pause or dismantling");
        l.setBlockAndUpdate(station,MaidMining.MINING_STATION.get().defaultBlockState());
        m.tickCount=40;
        new BadgeBauble().onTick(m,m.getMaidBauble().getStackInSlot(0));
        tick(h,m);
        result("station-type-swap",!StationAssign.paused(m) || l.getBlockState(p.north()).isAir(),
                "ordinary station with no gohei, auto="+MaidMining.isAutoTask(m)+" wall="+l.getBlockState(p.north()));
        h.succeed();
    }

    @GameTest(template="field",batch="auditSlot")
    public static void inventoryCapacity(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        int avail=m.getAvailableBackpackInv().getSlots(), raw=m.getMaidInv().getSlots();
        for (int i=0;i<avail;i++) m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        var st=p.east(11);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.DIAMOND_ORE.defaultBlockState());
        StationAssign.assignAuto(m,st);
        boolean full=StationStorage.bagFull(m);
        tick(h,m);
        int slot=-1;
        for (int i=0;i<raw;i++) if (m.getMaidInv().getStackInSlot(i).is(Items.DIAMOND)) slot=i;
        result("hidden-slot", !full || slot>=0 || !l.getBlockState(p.east()).is(Blocks.DIAMOND_ORE),"available="+avail+" raw="+raw+" isFull="+full+" diamondIndex="+slot);
        h.succeed();
    }

    @GameTest(template="sandbox",batch="auditTool")
    public static void toolLevel(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.WOODEN_PICKAXE));
        var ore=Blocks.DIAMOND_ORE.defaultBlockState();
        l.setBlockAndUpdate(p.east(),ore);
        StationAssign.assign(m,null,p.east(),p.east());
        boolean correct=m.getMainHandItem().isCorrectToolForDrops(ore);
        tick(h,m);
        result("wooden-pick", correct || l.getBlockState(p.east()).isAir() || m.getMainHandItem().getDamageValue()!=0,"correctTool="+correct
                +" ore="+l.getBlockState(p.east())+" drop="+m.getMaidInv().getStackInSlot(0)+" wear="+m.getMainHandItem().getDamageValue());
        h.succeed();
    }

    @GameTest(template="sandbox",batch="auditPillar")
    public static void oreAsPillar(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        m.setTask(MaidMining.AUTO_MINING_TASK);
        l.setBlockAndUpdate(p.below(),Blocks.BEDROCK.defaultBlockState());
        tick(h,m);
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.DEEPSLATE_IRON_ORE));
        m.getMaidInv().setStackInSlot(1,new ItemStack(Items.NETHERRACK));
        boolean placed=BridgeUp.step(l,m,p.above(3));
        boolean ore=l.getBlockState(p).is(Blocks.DEEPSLATE_IRON_ORE);
        m.setPos(p.getX()+2,p.getY(),p.getZ());
        int removed=PlacedTracker.cleanup(l,m.getUUID());
        result("ore-as-pillar",!placed || ore || removed!=1 || !m.getMaidInv().getStackInSlot(0).is(Items.DEEPSLATE_IRON_ORE),"orePlaced="+ore+" cleanup="+removed+
                " oreRemaining="+m.getMaidInv().getStackInSlot(0)+" netherrack="+m.getMaidInv().getStackInSlot(1));
        h.succeed();
    }

    @GameTest(template="sandbox",batch="auditSmelt")
    public static void unrelatedFurnace(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(3),Blocks.SMOKER.defaultBlockState());
        var oven=(net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)l.getBlockEntity(p.east(3));
        oven.setItem(0,new ItemStack(Items.BEEF,6));
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.WOODEN_SWORD));
        m.getMaidInv().setStackInSlot(1,new ItemStack(Items.RAW_IRON,6));
        int count=Smelting.tick(l,m,p,4);
        result("smoker",!oven.getItem(0).is(Items.BEEF),"original input=6 beef, after="+oven.getItem(0)+" work="+count);
        result("wooden-tool-fuel",oven.getItem(1).is(Items.WOODEN_SWORD),"fuel="+oven.getItem(1)+" swordLeft="+m.getMaidInv().getStackInSlot(0));
        h.succeed();
    }

    static void mark(net.minecraft.world.entity.player.Player player, BlockPos pos,boolean shift) {
        player.setShiftKeyDown(shift);
        var ctx=new UseOnContext(player,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
        var g=player.getMainHandItem();
        g.getItem().useOn(ctx);
    }

    @GameTest(template="field",batch="auditGohei")
    public static void staleCorner(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var player=FakePlayerFactory.getMinecraft(l);
        var gohei=new ItemStack(MaidMining.MINING_GOHEI.get());
        var old=player.getMainHandItem();
        var prior=player.isShiftKeyDown();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,gohei);
            var oldB=p.east(10);
            mark(player,p,true);
            mark(player,oldB,false);
            mark(player,p.east(2),true);
            player.setShiftKeyDown(false);
            var m=miner(h,p.east(5));
            l.setBlockAndUpdate(p.east(6),Blocks.STONE_BRICKS.defaultBlockState());
            gohei.getItem().interactLivingEntity(gohei,player,m,InteractionHand.MAIN_HAND);
            tick(h,m);
            boolean stale=oldB.equals(MiningGoheiItem.cornerOf(gohei,"CornerB"));
            result("stale-corner",stale || l.getBlockState(p.east(6)).isAir() || m.getPersistentData().contains("maidmining_area"),
                    "oldB="+stale+" wall="+l.getBlockState(p.east(6))+" areaSize="+m.getPersistentData().getIntArray("maidmining_area").length);
        } finally {
            player.setShiftKeyDown(prior);
            player.setItemInHand(InteractionHand.MAIN_HAND,old);
        }
        h.succeed();
    }

    @GameTest(template="field",batch="auditBadge")
    public static void badgeOverridesArea(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var station=p.east(12);
        var player=FakePlayerFactory.getMinecraft(l);
        var m=miner(h,p);
        m.getMaidBauble().setStackInSlot(0,new ItemStack(MaidMining.MINING_BADGE.get()));
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,station);
        var gohei=new ItemStack(MaidMining.MINING_GOHEI.get());
        var old=player.getMainHandItem();
        var prior=player.isShiftKeyDown();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,gohei);
            mark(player,p.east(3),true);
            mark(player,p.east(6),false);
            gohei.getItem().interactLivingEntity(gohei,player,m,InteractionHand.MAIN_HAND);
            h.assertTrue(!MaidMining.isAutoTask(m) && m.getPersistentData().contains("maidmining_area"),"did not assign area");
            l.setBlockAndUpdate(p.north(),Blocks.STONE_BRICKS.defaultBlockState());
            m.tickCount=40;
            new BadgeBauble().onTick(m,m.getMaidBauble().getStackInSlot(0));
            tick(h,m);
            result("badge-overrides-area",MaidMining.isAutoTask(m) || l.getBlockState(p.north()).isAir() || !m.getPersistentData().contains("maidmining_area"),
                    "auto="+MaidMining.isAutoTask(m)+" areaPresent="+m.getPersistentData().contains("maidmining_area")+" outsideWall="+l.getBlockState(p.north()));
        } finally {
            player.setShiftKeyDown(prior);
            player.setItemInHand(InteractionHand.MAIN_HAND,old);
        }
        h.succeed();
    }

    @GameTest(template="field",batch="auditFood")
    public static void foodJam(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var station=p.east(12);
        var m=miner(h,p);
        l.setBlockAndUpdate(station,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(station.west().below(),Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
        for (int i=0;i<m.getMaidInv().getSlots();i++) m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        for(var q:new BlockPos[]{station.north(),station.south(),station.east(),station.above()}) {
            l.setBlockAndUpdate(q,Blocks.BARREL.defaultBlockState());
            var chest=(net.minecraft.world.level.block.entity.BarrelBlockEntity)l.getBlockEntity(q);
            if(q.equals(station.north())||q.equals(station.south())){
                for(int i=0;i<27;i++) chest.setItem(i,new ItemStack(Items.MUSHROOM_STEW));
            }
        }
        StationAssign.assignAuto(m,station);
        for(int i=0;i<130;i++)tick(h,m);
        int slots=m.getAvailableBackpackInv().getSlots();
        result("food-jam",StationStorage.foodCount(m)<1 || StationStorage.foodCount(m)>Math.max(1,slots/4) || StationStorage.bagFull(m) || !m.blockPosition().equals(p),
            "slots="+slots+" food="+StationStorage.foodCount(m)+" waiting="+MineBehavior.status(m).contains("等待储物空间"));
        h.succeed();
    }

    @GameTest(template="field",batch="auditOreChanged")
    public static void selectedOreReplaced(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var ore=p.east(6);
        var m=miner(h,p);
        m.getPersistentData().putInt("maidmining_mode",1);
        l.setBlockAndUpdate(ore,Blocks.DIAMOND_ORE.defaultBlockState());
        StationAssign.assign(m,null,p,ore);
        tick(h,m);
        h.assertTrue(MineBehavior.remainingCount(m)==1 && !l.getBlockState(ore).isAir(),"no target");
        l.setBlockAndUpdate(ore,Blocks.STONE_BRICKS.defaultBlockState());
        var next=ore.west();
        m.setPos(next.getX()+0.5,next.getY(),next.getZ()+0.5);
        tick(h,m);
        result("stale-ore-target",l.getBlockState(ore).isAir(),"ore-only mode, replacement wall="+l.getBlockState(ore));
        h.succeed();
    }

    @GameTest(template="sandbox",batch="auditCleanup")
    public static void sameTypeReplacement(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var m=miner(h,p);
        m.setTask(MaidMining.AUTO_MINING_TASK);
        l.setBlockAndUpdate(p.below(),Blocks.BEDROCK.defaultBlockState());
        tick(h,m);
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.COBBLESTONE));
        h.assertTrue(BridgeUp.step(l,m,p.above(3)) && l.getBlockState(p).is(Blocks.COBBLESTONE),"no support");
        l.destroyBlock(p,false);
        l.setBlockAndUpdate(p,Blocks.COBBLESTONE.defaultBlockState());
        m.setPos(p.getX()+2,p.getY(),p.getZ());
        int removed=PlacedTracker.cleanup(l,m.getUUID());
        result("same-block-replacement",removed==1 && l.getBlockState(p).isAir(),"new cobblestone removed="+removed);
        h.succeed();
    }

    @GameTest(template="field",batch="auditGuard",timeoutTicks=100)
    public static void guardScheduleDuringPause(GameTestHelper h) {
        var p=center(h);
        var l=h.getLevel();
        var m=miner(h,p);
        var st=p.east();
        l.setBlockAndUpdate(st,MaidMining.MINING_STATION.get().defaultBlockState());
        ((MiningStationBlockEntity)l.getBlockEntity(st)).setPaused(true);
        l.setBlockAndUpdate(p.below(),Blocks.BEDROCK.defaultBlockState());
        m.setTask(new com.github.tartaricacid.touhoulittlemaid.entity.task.TaskAttack());
        StationAssign.assign(m,st,p,p.east(5));
        m.setNoAi(true);
        m.setNoGravity(true);
        h.assertTrue(l.addFreshEntity(m),"cannot add guard");
        var sp=m.getSchedulePos();
        sp.setConfigured(true);
        sp.setWorkPos(st);
        sp.setIdlePos(p.south(3));
        sp.setSleepPos(p.north(3));
        h.runAfterDelay(25,()->{
            boolean idleMoved=!sp.getIdlePos().equals(p.south(3));
            boolean sleepMoved=!sp.getSleepPos().equals(p.north(3));
            result("guard-pause",idleMoved || sleepMoved || !StationAssign.paused(m),
                "idleChanged="+idleMoved+" sleepChanged="+sleepMoved+" sleepAtGuard="+sp.getSleepPos().equals(m.blockPosition()));
            m.discard();
            h.succeed();
        });
    }

    @GameTest(template="field",batch="auditSlotCycle")
    public static void hiddenSlotsSaveAndUnload(GameTestHelper h) {
        var l=h.getLevel();
        var p=center(h);
        var m=miner(h,p);
        int avail=m.getAvailableBackpackInv().getSlots(), raw=m.getMaidInv().getSlots();
        for(int i=0;i<avail;i++)m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        var rest=StationStorage.give(m,new ItemStack(Items.DIAMOND,5));
        h.assertTrue(rest.getCount()==5 && avail<raw,"accepted overflow");
        // 模拟旧存档隐藏格中已经存入的 5 颗钻石。
        m.getMaidInv().setStackInSlot(avail,rest.copy());
        var loaded=new EntityMaid(l);
        loaded.load(m.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        int after=0;
        for(int i=avail;i<raw;i++){
            var slot=loaded.getMaidInv().getStackInSlot(i);
            if(slot.is(Items.DIAMOND))after+=slot.getCount();
        }
        var st=p.east(5);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(st.east(),Blocks.BARREL.defaultBlockState());
        var barrel=(net.minecraft.world.level.block.entity.BarrelBlockEntity)l.getBlockEntity(st.east());
        StationStorage.deposit(l,loaded,st);
        result("legacy-hidden-items",after!=5 || barrel.countItem(Items.DIAMOND)!=5 || !loaded.getMaidInv().getStackInSlot(avail).isEmpty(),"hidden after entity save="+after+" after deposit="+barrel.countItem(Items.DIAMOND));
        h.succeed();
    }

    @GameTest(template="field",batch="auditWrongDim")
    public static void foreignArea(GameTestHelper h) {
        var l=h.getLevel();
        var nether=l.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        h.assertTrue(nether!=null,"no nether");
        var p=center(h).atY(12);
        var player=FakePlayerFactory.getMinecraft(l);
        var old=player.getMainHandItem();
        var prior=player.isShiftKeyDown();
        var gohei=new ItemStack(MaidMining.MINING_GOHEI.get());
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,gohei);
            mark(player,p,true);
            mark(player,p.east(2),false);
        } finally {
            player.setShiftKeyDown(prior);
            player.setItemInHand(InteractionHand.MAIN_HAND,old);
        }
        var remote=FakePlayerFactory.getMinecraft(nether);
        var m=new EntityMaid(nether);
        m.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIAMOND_PICKAXE));
        gohei.getItem().interactLivingEntity(gohei,remote,m,InteractionHand.MAIN_HAND);
        var bounds=com.gzx.maidmining.item.EntityMaidArea.bounds(m);
        result("cross-dim-area",bounds!=null && bounds[0].equals(p) && MaidMining.isMiningTask(m),
                "source="+StationAssign.dimension(l)+" target="+StationAssign.dimension(nether)+" active="+MaidMining.isMiningTask(m));
        h.succeed();
    }

    // No manual behavior ticks. Let the real maid brain run before and after a GUI recall.
    static void liveRecall(GameTestHelper h,boolean pause) {
        var p=center(h);
        var l=h.getLevel();
        var st=p.east(12);
        var wall=st.above().north();
        for (var base : BlockPos.betweenClosed(p.offset(-3,-1,-3),st.offset(3,-1,3)))
            l.setBlockAndUpdate(base,Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.DIAMOND_ORE.defaultBlockState());
        var m=miner(h,p);
        m.setTame(true,true);
        m.setOwnerUUID(java.util.UUID.randomUUID());
        m.setHunger(20);
        m.setInSittingPose(false);
        h.assertTrue(l.addFreshEntity(m),"cannot add maid");
        StationAssign.assignAuto(m,st);
        m.getSchedulePos().setConfigured(true);
        m.getSchedulePos().setWorkPos(st);
        var player=FakePlayerFactory.getMinecraft(l);
        var menu=new StationMenu(8,player.getInventory(),st);
        var original = new BlockPos[1];
        var arrived = new BlockPos[1];
        h.runAfterDelay(45,()->{
            original[0]=m.blockPosition();
            if(pause) System.out.println("RETURN_START feet="+original[0]+" floor="+l.getBlockState(original[0].below())
                    +" delta="+m.getDeltaMovement());
            h.assertTrue(l.getBlockState(p.east()).isAir(),"never mined: "+MineBehavior.status(m));
            h.assertTrue(l.getBlockState(wall).is(Blocks.STONE_BRICKS),"wall destroyed before recall");
            if (pause) menu.clickMenuButton(player,2);
            h.assertTrue(menu.clickMenuButton(player,0) && m.blockPosition().equals(st.above()),"menu recall missed");
        });
        if (pause) h.runAfterDelay(75,()->{
            h.assertTrue(l.getBlockState(wall).is(Blocks.STONE_BRICKS),"destroyed wall while paused");
            menu.clickMenuButton(player,3);
        });
        if (pause) for (int i=76; i<145; i++) {
            h.runAfterDelay(i,()->{
                if (arrived[0]==null && !com.gzx.maidmining.world.AutoReturn.pending(m)) {
                    arrived[0]=m.blockPosition();
                    System.out.println("RETURN_LAND feet="+arrived[0]+" originalFloor="+l.getBlockState(original[0].below()));
                }
            });
        }
        h.runAfterDelay(145,()->{
            if (pause) {
                h.assertTrue(original[0].equals(arrived[0]),"resume did not reach the mine: "+MineBehavior.status(m)+" expected="+original[0]+" arrived="+arrived[0]+" now="+m.blockPosition());
                h.assertTrue(!m.getPersistentData().contains("maidmining_return_pending"),"return not cleared");
            } else {
                h.assertTrue(m.blockPosition().distSqr(st)<=16 && com.gzx.maidmining.world.AutoReturn.recalled(m),
                        "recalled maid did not wait for instructions");
            }
            result(pause?"live-pause-recall-resume":"live-recall",l.getBlockState(wall).isAir(),
                "wall="+l.getBlockState(wall)+" distanceSq="+m.blockPosition().distSqr(st));
            m.discard();
            h.succeed();
        });
    }

    @GameTest(template="field",batch="liveRecall",timeoutTicks=180)
    public static void liveDirect(GameTestHelper h) {
        liveRecall(h,false);
    }

    @GameTest(template="field",batch="livePauseRecall",timeoutTicks=180)
    public static void livePaused(GameTestHelper h) {
        liveRecall(h,true);
    }

}
