package com.gzx.maidmining.bauble;

import com.github.tartaricacid.touhoulittlemaid.api.bauble.IMaidBauble;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.MaidMining;
import com.gzx.maidmining.world.StationAssign;
import com.gzx.maidmining.ai.MineBehavior;
import com.gzx.maidmining.block.MiningStationBlockEntity;
import com.gzx.maidmining.item.MiningBadgeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

/**
 * 工牌饰品的实际逻辑。
 *
 * <p>每 2 秒：</p>
 * <ol>
 *   <li>把自己的状态上报给绑定的工作站（剩多少格 / 在不在挖）</li>
 *   <li>看工作站里有没有放御币：有 → 把御币上的区域自动分配给自己</li>
 * </ol>
 */
public class BadgeBauble implements IMaidBauble {

    @Override
    public void onTick(EntityMaid maid, ItemStack stack) {
        if (maid.level().isClientSide() || maid.tickCount % 40 != 0) {
            return;
        }
        BlockPos current = StationAssign.station(maid);
        boolean pending = MiningBadgeItem.pending(stack);
        BlockPos st = pending || current == null ? MiningBadgeItem.stationOf(stack) : current;
        if (st == null || (pending || current == null ? !MiningBadgeItem.local(stack, maid.level())
                : !StationAssign.local(maid)) || !maid.level().hasChunkAt(st)
                || !(maid.level().getBlockEntity(st) instanceof MiningStationBlockEntity be)) return;
        if ((pending || current == null) && !MiningBadgeItem.matches(stack,be)) return;
        if (!pending && current != null && StationAssign.replaced(maid,be)) {
            be.report(maid.getUUID(),maid.getName().getString(),"工作站已重建，请重绑");
            return;
        }
        if (!pending && current != null && StationAssign.wrongType(maid,be)) {
            be.report(maid.getUUID(),maid.getName().getString(),"站型已变，请重绑");
            return;
        }
        if (!pending && maid.getPersistentData().getBoolean(com.gzx.maidmining.item.EntityMaidArea.DIRECT)) {
            be.report(maid.getUUID(),maid.getName().getString(),be.paused() ? "停工" : MineBehavior.status(maid));
            return;
        }
        if (pending || current == null || !st.equals(MiningBadgeItem.stationOf(stack))
                || !MiningBadgeItem.local(stack, maid.level())) {
            StationAssign.bind(maid, st);
            if (pending) maid.getPersistentData().remove(com.gzx.maidmining.item.EntityMaidArea.DIRECT);
        }

        if (be.isAutoStation()) {
            boolean guard = maid.getTask() instanceof com.github.tartaricacid.touhoulittlemaid.api.task.IAttackTask;
            if (!guard && (!MaidMining.isAutoTask(maid) || pending || current == null
                    || maid.getPersistentData().contains("maidmining_area"))) {
                StationAssign.assignAuto(maid, st);
            }
            be.report(maid.getUUID(), maid.getName().getString(),
                    be.paused() ? "停工" : guard ? "守卫" : MineBehavior.status(maid));
            return;
        }

        int[] area = maid.getPersistentData().getIntArray("maidmining_area");
        String status;
        boolean combat = maid.getTask() instanceof com.github.tartaricacid.touhoulittlemaid.api.task.IAttackTask;
        if (be.paused()) {
            status = combat ? "守卫（停工）" : "停工";
        } else if (combat) {
            status = area.length == 6 ? "守卫中" : "守卫（无区域）";
        } else if (area.length == 6) {
            status = MineBehavior.status(maid);
        } else {
            status = "没有区域";
        }
        be.report(maid.getUUID(), maid.getName().getString(), status);

        ItemStack gohei = be.gohei();
        if (gohei.isEmpty() || !com.gzx.maidmining.item.MiningGoheiItem.localArea(gohei,maid.level())) {
            return;
        }
        BlockPos a = MiningGohei.corner(gohei, "CornerA");
        BlockPos b = MiningGohei.corner(gohei, "CornerB");
        if (a == null || b == null) {
            return;
        }
        int[] want = com.gzx.maidmining.item.EntityMaidArea.of(a, b);
        if (java.util.Arrays.equals(want, area) && !pending && com.gzx.maidmining.item.EntityMaidArea.local(maid)) {
            return;
        }
        com.gzx.maidmining.world.StationAssign.assign(maid, st, a, b);
    }
}
