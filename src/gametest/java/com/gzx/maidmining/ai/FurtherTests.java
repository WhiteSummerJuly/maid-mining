package com.gzx.maidmining.ai;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.*;
import com.gzx.maidmining.bauble.BadgeBauble;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.item.MiningBadgeItem;
import com.gzx.maidmining.item.EntityMaidArea;
import com.gzx.maidmining.menu.StationMenu;
import com.gzx.maidmining.world.AutoReturn;
import com.gzx.maidmining.world.StationAssign;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidSchedule;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;

@GameTestHolder("maidmining")
@PrefixGameTestTemplate(false)
public class FurtherTests {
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

    static void mark(net.minecraft.world.entity.player.Player player, BlockPos pos,boolean shift) {
        player.setShiftKeyDown(shift);
        var ctx=new UseOnContext(player,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
        var g=player.getMainHandItem();
        g.getItem().useOn(ctx);
    }

    static void check(GameTestHelper h, String key, boolean ok, String details) {
        System.out.println("RECHECK "+key+" "+(ok ? "PASS" : "FAIL")+" "+details);
        h.assertTrue(ok,key+" "+details);
    }

    static ItemStack select(GameTestHelper h, BlockPos a, BlockPos b, BlockPos station) {
        var player=FakePlayerFactory.getMinecraft(h.getLevel());
        var old=player.getMainHandItem();
        var prior=player.isShiftKeyDown();
        var stack=new ItemStack(MaidMining.MINING_GOHEI.get());
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,stack);
            mark(player,a,true);
            mark(player,b,false);
            if(station!=null)mark(player,station,false);
        } finally {
            player.setShiftKeyDown(prior);
            player.setItemInHand(InteractionHand.MAIN_HAND,old);
        }
        return stack;
    }

    static void use(GameTestHelper h, ItemStack item, EntityMaid m) {
        item.getItem().interactLivingEntity(item,FakePlayerFactory.getMinecraft(h.getLevel()),m,InteractionHand.MAIN_HAND);
    }

    static void equipPendingBadge(GameTestHelper h,EntityMaid m,BlockPos st) {
        var player=FakePlayerFactory.getMinecraft(h.getLevel());
        var old=player.getMainHandItem();
        var prior=player.isShiftKeyDown();
        var badge=new ItemStack(MaidMining.MINING_BADGE.get());
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND,badge);
            mark(player,st,false);
        } finally {
            player.setShiftKeyDown(prior);
            player.setItemInHand(InteractionHand.MAIN_HAND,old);
        }
        m.getMaidBauble().setStackInSlot(0,badge);
        h.assertTrue(MiningBadgeItem.pending(m.getMaidBauble().getStackInSlot(0)),"badge was not pending");
    }

    @GameTest(template="field",batch="timingBadge")
    public static void badgeThenRecall(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var st=p.east(11);
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        var wall=st.above().north();
        l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
        m.setNoAi(true);
        h.assertTrue(l.addFreshEntity(m),"register");
        equipPendingBadge(h,m,st);
        h.assertTrue(StationAssign.station(m)==null,"already bound");
        var pl=FakePlayerFactory.getMinecraft(l);
        var menu=new StationMenu(17,pl.getInventory(),st);
        h.assertTrue(menu.clickMenuButton(pl,0) && m.blockPosition().equals(st.above()),"recall missing");
        m.tickCount=40;
        new BadgeBauble().onTick(m,m.getMaidBauble().getStackInSlot(0));
        tick(h,m);
        check(h,"pending-badge-recall",l.getBlockState(wall).is(Blocks.STONE_BRICKS) &&
                MaidMining.isAutoTask(m) && AutoReturn.recalled(m) && p.equals(AutoReturn.read(m,st))
                && !StationAssign.hasPendingBadge(m),
          "wall="+l.getBlockState(wall)+" auto="+MaidMining.isAutoTask(m)+" hold="+AutoReturn.recalled(m));
        m.discard();h.succeed();
    }

    @GameTest(template="field",batch="ceiling")
    public static void lowCeiling(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var st=p.east(11);
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(st.above(),Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(st.above(2),Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(st.west().below(),Blocks.STONE.defaultBlockState());
        StationAssign.assignAuto(m,st);
        m.setNoAi(true);
        h.assertTrue(l.addFreshEntity(m),"register");
        var pl=FakePlayerFactory.getMinecraft(l);
        new StationMenu(7,pl.getInventory(),st).clickMenuButton(pl,0);
        boolean collide=!l.noCollision(m,m.getBoundingBox());
        check(h,"solid-recall",!collide && m.blockPosition().equals(st.west()) && AutoReturn.recalled(m) && p.equals(AutoReturn.read(m,st)),"feet="+l.getBlockState(m.blockPosition())+" collision="+collide+" hold="+AutoReturn.recalled(m));
        m.discard();h.succeed();
    }

    @GameTest(template="field",batch="stationId")
    public static void pausedStationRebuilt(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var st=p.west();
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,st);
        ((MiningStationBlockEntity)l.getBlockEntity(st)).setPaused(true);
        l.setBlockAndUpdate(p.north(),Blocks.STONE_BRICKS.defaultBlockState());
        tick(h,m);
        l.destroyBlock(st,false);
        tick(h,m);
        h.assertTrue(l.getBlockState(p.north()).is(Blocks.STONE_BRICKS),"setup");
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        tick(h,m);
        check(h,"rebuilt-same-type",l.getBlockState(p.north()).is(Blocks.STONE_BRICKS) && StationAssign.paused(m) && !StationAssign.boundTo(m,st),"paused="+StationAssign.paused(m)+" wall="+l.getBlockState(p.north()));
        h.succeed();
    }

    @GameTest(template="field",batch="orphan")
    public static void directAfterRemoval(GameTestHelper h){
        var l=h.getLevel();var p=center(h);var st=p.east(10);
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.MINING_STATION.get().defaultBlockState());
        StationAssign.assign(m,st,p.south(),p.south());
        l.destroyBlock(st,false);
        var g=select(h,p.east(),p.east(),null);
        use(h,g,m);
        l.setBlockAndUpdate(p.east(),Blocks.STONE.defaultBlockState());
        var bounds=EntityMaidArea.bounds(m);
        h.assertTrue(bounds!=null && bounds[0].equals(p.east()),"new local region not selected");
        tick(h,m);
        check(h,"direct-after-removal",StationAssign.station(m)==null && !StationAssign.paused(m)
                && l.getBlockState(p.east()).isAir(),"oldBinding="+StationAssign.station(m)+" paused="+StationAssign.paused(m));
        h.succeed();
    }

    @GameTest(template="field",batch="sameBadge")
    public static void secondBoundGohei(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var st=p.east(11);
        var m=miner(h,p);
        l.setBlockAndUpdate(st,MaidMining.MINING_STATION.get().defaultBlockState());
        var oldTarget=p.north(); var fresh=p.south();
        var old=select(h,oldTarget,oldTarget,st);
        var current=select(h,fresh,fresh,st);
        m.getMaidBauble().setStackInSlot(0,new ItemStack(MaidMining.MINING_BADGE.get()));
        ((MiningStationBlockEntity)l.getBlockEntity(st)).inventory().setStackInSlot(0,old);
        use(h,current,m);
        h.assertTrue(EntityMaidArea.bounds(m)[0].equals(fresh),"not dispatched");
        l.setBlockAndUpdate(oldTarget,Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(fresh,Blocks.STONE.defaultBlockState());
        m.tickCount=40;
        new BadgeBauble().onTick(m,m.getMaidBauble().getStackInSlot(0));
        tick(h,m);
        check(h,"bound-gohei-overridden",EntityMaidArea.bounds(m)[0].equals(fresh)
                && l.getBlockState(oldTarget).is(Blocks.STONE_BRICKS) && l.getBlockState(fresh).isAir(),
             "oldWall="+l.getBlockState(oldTarget)+" intended="+l.getBlockState(fresh));
        h.succeed();
    }

    @GameTest(template="field",batch="foodstack")
    public static void sameStackFood(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);
        var m=miner(h,p);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.BARREL.defaultBlockState());
        var b=(BarrelBlockEntity)l.getBlockEntity(p.east());
        b.setItem(0,new ItemStack(Items.BREAD,64));
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.BREAD,1));
        int supplied=StationStorage.feed(l,m,p,32,64);
        int after=StationStorage.foodCount(m);
        h.assertTrue(b.getItem(0).getCount()==1 && m.getMaidInv().getStackInSlot(0).getCount()==64,"food conservation");
        b.setItem(0,new ItemStack(Items.BREAD,64));
        m.getMaidInv().setStackInSlot(0,ItemStack.EMPTY);
        int control=StationStorage.feed(l,m,p,32,64);
        check(h,"partial-food-stack",after==64 && supplied==63 && control==64 && b.getItem(0).isEmpty(),"start=1 added="+supplied+" startEmptyAdded="+control);
        h.succeed();
    }

    static void spawnWorker(GameTestHelper h,EntityMaid m,BlockPos st){
        m.setTame(true,true);
        m.setOwnerUUID(java.util.UUID.randomUUID());
        m.setHunger(20);
        m.setInSittingPose(false);
        h.assertTrue(h.getLevel().addFreshEntity(m),"worker not added");
        m.getSchedulePos().setConfigured(true);
        m.getSchedulePos().setWorkPos(st);
    }

    @GameTest(template="field",batch="naturalRecall",timeoutTicks=160)
    public static void liveBadgeRecall(GameTestHelper h){
        var p=center(h);var l=h.getLevel();var st=p.east(10);
        for(var base:BlockPos.betweenClosed(p.offset(-2,-1,-2),st.offset(2,-1,2)))
            l.setBlockAndUpdate(base,Blocks.BEDROCK.defaultBlockState());
        var wall=st.above().north();
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
        var m=miner(h,p);spawnWorker(h,m,st);
        equipPendingBadge(h,m,st);
        var pl=FakePlayerFactory.getMinecraft(l);
        new StationMenu(8,pl.getInventory(),st).clickMenuButton(pl,0);
        h.assertTrue(m.blockPosition().equals(st.above()) && l.getBlockState(wall).is(Blocks.STONE_BRICKS),"no live recall");
        h.runAfterDelay(100,()->{
            check(h,"live-pending-recall",l.getBlockState(wall).is(Blocks.STONE_BRICKS)
                    && st.equals(StationAssign.station(m)) && MaidMining.isAutoTask(m)
                    && AutoReturn.recalled(m) && p.equals(AutoReturn.read(m,st)),"auto="+MaidMining.isAutoTask(m)+" nowBound="+st.equals(StationAssign.station(m))+" hold="+AutoReturn.recalled(m)+" wall="+l.getBlockState(wall));
            m.discard();h.succeed();
        });
    }

    @GameTest(template="field",batch="naturalOldArea",timeoutTicks=190)
    public static void liveSameStationOverride(GameTestHelper h){
        var l=h.getLevel();var p=center(h);var st=p.east(2);
        for(var base:BlockPos.betweenClosed(p.offset(-3,-1,-3),st.offset(3,-1,3)))
            l.setBlockAndUpdate(base,Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(st,MaidMining.MINING_STATION.get().defaultBlockState());
        var oldTarget=p.north(); var fresh=p.south();
        var old=select(h,oldTarget,oldTarget,st);
        var current=select(h,fresh,fresh,st);
        ((MiningStationBlockEntity)l.getBlockEntity(st)).inventory().setStackInSlot(0,old);
        l.setBlockAndUpdate(oldTarget,Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(fresh,Blocks.STONE.defaultBlockState());
        var m=miner(h,p);spawnWorker(h,m,st);
        m.getMaidBauble().setStackInSlot(0,new ItemStack(MaidMining.MINING_BADGE.get()));
        use(h,current,m);
        h.assertTrue(EntityMaidArea.bounds(m)[0].equals(fresh),"not dispatched");
        h.runAfterDelay(130,()->{
            boolean changed=EntityMaidArea.bounds(m)!=null && EntityMaidArea.bounds(m)[0].equals(oldTarget);
            check(h,"live-bound-gohei",!changed && EntityMaidArea.bounds(m)!=null && EntityMaidArea.bounds(m)[0].equals(fresh)
                    && l.getBlockState(oldTarget).is(Blocks.STONE_BRICKS) && l.getBlockState(fresh).isAir(),"oldArea="+changed+" oldWall="+l.getBlockState(oldTarget)+" intended="+l.getBlockState(fresh));
            var pl=FakePlayerFactory.getMinecraft(l);
            h.assertTrue(new StationMenu(9,pl.getInventory(),st).clickMenuButton(pl,1)
                    && EntityMaidArea.bounds(m)[0].equals(oldTarget)
                    && !m.getPersistentData().getBoolean(EntityMaidArea.DIRECT),"manual station resend did not override");
            m.discard();h.succeed();
        });
    }

    @GameTest(template="field",batch="toolChange")
    public static void queuedToolExchange(GameTestHelper h){
        var l=h.getLevel();var p=center(h);var ore=p.east(5);
        var m=miner(h,p);
        m.getPersistentData().putInt("maidmining_mode",1);
        l.setBlockAndUpdate(ore,Blocks.DIAMOND_ORE.defaultBlockState());
        StationAssign.assign(m,null,p,ore);
        tick(h,m);
        h.assertTrue(MineBehavior.remainingCount(m)==1,"setup: queued target missing");
        var near=ore.west();
        m.setPos(near.getX()+0.5,near.getY(),near.getZ()+0.5);
        var cheap=new ItemStack(Items.WOODEN_PICKAXE);
        cheap.setDamageValue(5);
        m.setItemInHand(InteractionHand.MAIN_HAND,cheap);
        tick(h,m);
        boolean held=l.getBlockState(ore).is(Blocks.DIAMOND_ORE) && cheap.getDamageValue()==5;
        var iron=new ItemStack(Items.IRON_PICKAXE);
        iron.setDamageValue(13);
        m.setItemInHand(InteractionHand.MAIN_HAND,iron);
        tick(h,m);
        boolean retried=l.getBlockState(ore).isAir() && iron.getDamageValue()==13;
        check(h,"bad-tool-switch",held && retried,"woodRefused="+held+" ironMined="+retried+" wear="+iron.getDamageValue());
        h.succeed();
    }

    @GameTest(template="field",batch="partialFuel")
    public static void fuelExhaustion(GameTestHelper h){
        var l=h.getLevel();var p=center(h);var station=p.east(2);
        var m=miner(h,p);
        l.setBlockAndUpdate(station,MaidMining.MINING_STATION.get().defaultBlockState());
        var furnace=station.north();
        l.setBlockAndUpdate(furnace,Blocks.FURNACE.defaultBlockState());
        var f=(AbstractFurnaceBlockEntity)l.getBlockEntity(furnace);
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.RAW_IRON,6));
        StationAssign.assign(m,station,p,p);
        tick(h,m);
        h.runAfterDelay(12,()->{
            for(int i=0;i<360;i++)tick(h,m);
            String waiting=MineBehavior.status(m);
            h.assertTrue(waiting.contains("燃料") && f.getItem(0).is(Items.RAW_IRON)
                    && f.getItem(0).getCount()==6 && f.getItem(1).isEmpty(),"not waiting for fuel: "+waiting);
            m.getMaidInv().setStackInSlot(1,new ItemStack(Items.COAL,1));
            for(int i=0;i<100;i++)tick(h,m);
            h.assertTrue(f.getItem(1).is(Items.COAL),"fuel was not picked up");
            for(int i=0;i<1210;i++){
                AbstractFurnaceBlockEntity.serverTick(l,furnace,l.getBlockState(furnace),f);
                tick(h,m);
            }
            for(int i=0;i<370;i++)tick(h,m);
            int ingots=0;
            var inv=m.getAvailableBackpackInv();
            for(int i=0;i<inv.getSlots();i++) if(inv.getStackInSlot(i).is(Items.IRON_INGOT))
                ingots+=inv.getStackInSlot(i).getCount();
            check(h,"done-no-fuel",ingots==6 && f.getItem(0).isEmpty() && f.getItem(2).isEmpty()
                    && MineBehavior.status(m).equals("已完工"),"waitedForFuel="+waiting.contains("燃料")+" ingots="+ingots+" completed="+MineBehavior.status(m).equals("已完工"));
            h.succeed();
        });
    }

    @GameTest(template="field",batch="noStation")
    public static void unboundOverflow(GameTestHelper h){
        var l=h.getLevel();var p=center(h);
        var m=miner(h,p);
        int cap=m.getAvailableBackpackInv().getSlots();
        for(int i=0;i<cap;i++)m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        var target=p.east();
        l.setBlockAndUpdate(target,Blocks.DIAMOND_ORE.defaultBlockState());
        use(h,select(h,target,target,null),m);
        h.assertTrue(StationStorage.bagFull(m) && StationAssign.station(m)==null,"precondition");
        tick(h,m);
        int gems=l.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
              new net.minecraft.world.phys.AABB(target).inflate(2),e->e.getItem().is(Items.DIAMOND)).size();
        check(h,"unbound-overflow",l.getBlockState(target).is(Blocks.DIAMOND_ORE) && gems==0 && MineBehavior.status(m).contains("背包已满"),"groundDiamonds="+gems+" full="+StationStorage.bagFull(m));
        m.getMaidInv().setStackInSlot(0,ItemStack.EMPTY);
        tick(h,m);
        h.assertTrue(l.getBlockState(target).isAir() && m.getMaidInv().getStackInSlot(0).is(Items.DIAMOND),"no recovery after emptying a slot");
        h.succeed();
    }

    @GameTest(template="field",batch="edibleFuel")
    public static void fuelOnlyFurnace(GameTestHelper h){
        var l=h.getLevel();var p=center(h);var m=miner(h,p);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.FURNACE.defaultBlockState());
        var f=(AbstractFurnaceBlockEntity)l.getBlockEntity(p.east());
        f.setItem(1,new ItemStack(Items.WOODEN_SWORD));
        m.getMaidInv().setStackInSlot(0,new ItemStack(Items.RAW_IRON,1));
        Smelting.tick(l,m,p,4);
        h.runAfterDelay(4,()->{
            check(h,"preloaded-fuel",f.getItem(1).is(Items.WOODEN_SWORD) && f.getItem(0).isEmpty() && m.getMaidInv().getStackInSlot(0).is(Items.RAW_IRON),
                    "fuelInitially=wooden_sword fuelAfter="+f.getItem(1)+" input="+f.getItem(0));
            h.succeed();
        });
    }

    @GameTest(template="field",batch="blockedRecall")
    public static void blockedRecall(GameTestHelper h) {
        var p=center(h);var l=h.getLevel();var st=p.east(10);var m=miner(h,p);
        for(var b:BlockPos.betweenClosed(st.offset(-1,-3,-1),st.offset(1,3,1)))
            l.setBlockAndUpdate(b,Blocks.STONE_BRICKS.defaultBlockState());
        l.setBlockAndUpdate(st,MaidMining.AUTO_STATION.get().defaultBlockState());
        equipPendingBadge(h,m,st);
        boolean moved=MineBehavior.recall(m,st);
        check(h,"no-landing",!moved && m.blockPosition().equals(p) && StationAssign.hasPendingBadge(m)
                && StationAssign.station(m)==null && !AutoReturn.pending(m) && !AutoReturn.recalled(m),
                "moved="+moved+" pendingBadge="+StationAssign.hasPendingBadge(m));
        h.succeed();
    }

    @GameTest(template="field",batch="stationSave")
    public static void legacyAndSave(GameTestHelper h) {
        var p=center(h);var l=h.getLevel();var st=p.east(10);var m=miner(h,p);
        var state=MaidMining.AUTO_STATION.get().defaultBlockState();
        l.setBlockAndUpdate(st,state);
        var be=(MiningStationBlockEntity)l.getBlockEntity(st);
        StationAssign.assignAuto(m,st);
        var old=be.saveWithoutMetadata(l.registryAccess());
        old.remove("MiningStationId");
        m.getPersistentData().remove("maidmining_station_id");
        be.loadWithComponents(old,l.registryAccess());
        h.assertTrue(!StationAssign.paused(m) && StationAssign.boundTo(m,st)
                && m.getPersistentData().hasUUID("maidmining_station_id"),"legacy binding was not migrated");
        var saved=be.saveWithoutMetadata(l.registryAccess());
        l.destroyBlock(st,false);
        l.setBlockAndUpdate(st,state);
        var replacement=(MiningStationBlockEntity)l.getBlockEntity(st);
        h.assertTrue(StationAssign.paused(m) && !StationAssign.boundTo(m,st),"unrelated station resumed");
        replacement.loadWithComponents(saved,l.registryAccess());
        check(h,"legacy-and-save",!StationAssign.paused(m) && StationAssign.boundTo(m,st)
                && replacement.stationId().equals(be.stationId()), "binding restored="+StationAssign.boundTo(m,st));
        h.succeed();
    }

    @GameTest(template="field",batch="staleBadge")
    public static void staleBadge(GameTestHelper h) {
        var p=center(h);var l=h.getLevel();var st=p.east(10);var m=miner(h,p);
        var state=MaidMining.AUTO_STATION.get().defaultBlockState();
        l.setBlockAndUpdate(st,state);
        equipPendingBadge(h,m,st);
        l.destroyBlock(st,false);
        l.setBlockAndUpdate(st,state);
        m.tickCount=40;
        var bauble=new BadgeBauble();
        bauble.onTick(m,m.getMaidBauble().getStackInSlot(0));
        h.assertTrue(!StationAssign.boundTo(m,st) && !MineBehavior.recall(m,st)
                && StationAssign.station(m)==null,"stale badge adopted a replacement");
        equipPendingBadge(h,m,st);
        bauble.onTick(m,m.getMaidBauble().getStackInSlot(0));
        check(h,"stale-badge-rebind",StationAssign.boundTo(m,st) && !StationAssign.paused(m)
                && MaidMining.isAutoTask(m) && !StationAssign.hasPendingBadge(m),"new badge accepted="+StationAssign.boundTo(m,st));
        h.succeed();
    }

    @GameTest(template="field",batch="switchRecall")
    public static void switchStationRecall(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var m=miner(h,p);
        var auto=p.east(9);var ordinary=p.west(3);
        l.setBlockAndUpdate(auto,MaidMining.AUTO_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(ordinary,MaidMining.MINING_STATION.get().defaultBlockState());
        StationAssign.assignAuto(m,auto);
        equipPendingBadge(h,m,ordinary);
        var wall=ordinary.above().north();
        l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
        h.assertTrue(MineBehavior.recall(m,ordinary),"recall with changed badge");
        tick(h,m);
        check(h,"change-station-before-recall",StationAssign.boundTo(m,ordinary)
                && !StationAssign.boundTo(m,auto) && !MaidMining.isAutoTask(m)
                && l.getBlockState(wall).is(Blocks.STONE_BRICKS) && m.blockPosition().equals(ordinary.above()),
                "auto="+MaidMining.isAutoTask(m)+" wall="+l.getBlockState(wall));
        h.succeed();
    }

    @GameTest(template="field",batch="tightFood")
    public static void reserveLastSlot(GameTestHelper h) {
        var l=h.getLevel();var p=center(h);var m=miner(h,p);
        l.setBlockAndUpdate(p,MaidMining.MINING_STATION.get().defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.BARREL.defaultBlockState());
        var b=(BarrelBlockEntity)l.getBlockEntity(p.east());
        b.setItem(0,new ItemStack(Items.CARROT,64));
        b.setItem(1,new ItemStack(Items.BREAD,10));
        int count=m.getAvailableBackpackInv().getSlots();
        for(int i=1;i<count-1;i++)m.getMaidInv().setStackInSlot(i,new ItemStack(Items.DIRT,64));
        m.getMaidInv().setStackInSlot(count-1,new ItemStack(Items.BREAD,1));
        int given=StationStorage.feed(l,m,p,32,64);
        check(h,"last-slot-reserved",given==10 && m.getMaidInv().getStackInSlot(0).isEmpty()
                && m.getMaidInv().getStackInSlot(count-1).getCount()==11 && b.getItem(0).getCount()==64
                && b.getItem(1).isEmpty(),"added="+given+" carrots="+b.getItem(0).getCount());
        h.succeed();
    }

    @GameTest(template="field",batch="pairedControl",timeoutTicks=140)
    public static void compareOneWithTwo(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(2,3,3));
        l.setBlockAndUpdate(p.east(5),Blocks.DIAMOND_ORE.defaultBlockState());
        l.setBlockAndUpdate(p.east(),Blocks.BEDROCK.defaultBlockState());
        boolean[] dug=new boolean[2];
        for(int i=0;i<2;i++){
            if (i==1) l.setBlockAndUpdate(p.east(19),Blocks.DIAMOND_ORE.defaultBlockState());
            l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
            l.setBlockAndUpdate(p.below(2),Blocks.STONE.defaultBlockState());
            var m=miner(h,p);
            m.setTask(MaidMining.AUTO_MINING_TASK);
            h.assertTrue(OreHunter.scan(l,p,20,null,0).size()==1+i,"external ore in control");
            for(int n=0;n<82;n++)tick(h,m);
            dug[i]=l.getBlockState(p.below()).isAir();
            MineBehavior.forgetMaid(m.getUUID(),m.getId());
        }
        check(h,"second-ore-changes-probe",dug[0] && !dug[1],"oneOreDug="+dug[0]+" twoOreDug="+dug[1]);
        h.succeed();
    }

}
