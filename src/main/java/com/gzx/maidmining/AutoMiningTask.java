package com.gzx.maidmining;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.ai.MineBehavior;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 「自主采矿」任务 —— 不圈地，女仆自己找矿、自己往下挖、包满传送回站再传回去。
 *
 * <p>和「采矿」是两个独立任务：任务的 UID 决定行为是"按区域挖"还是"自主挖"，
 * 不再靠 NBT 里的 mode 开关。</p>
 */
public class AutoMiningTask implements IMaidTask {

    public static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(MaidMining.MOD_ID, "auto_mining");

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public ItemStack getIcon() {
        return new ItemStack(Items.DIAMOND_PICKAXE);
    }

    @Override
    public SoundEvent getAmbientSound(EntityMaid maid) {
        return SoundEvents.EMPTY;
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> createBrainTasks(EntityMaid maid) {
        // 切换到这个任务时刷新一次缓存
        List<Pair<Integer, BehaviorControl<? super EntityMaid>>> list = new ArrayList<>();
        list.add(Pair.of(1, new MineBehavior()));
        return list;
    }

    @Override
    public boolean isEnable(EntityMaid maid) {
        return MiningTask.hasPickaxe(maid);
    }

    @Override
    public java.util.List<Pair<String, java.util.function.Predicate<EntityMaid>>> getEnableConditionDesc(EntityMaid maid) {
        return java.util.List.of(Pair.of("主手需要拿镐子", MiningTask::hasPickaxe));
    }

    @Override
    public net.minecraft.world.MenuProvider getTaskConfigGuiProvider(EntityMaid maid) {
        final int entityId = maid.getId();
        return new net.minecraft.world.MenuProvider() {
            @Override
            public net.minecraft.network.chat.Component getDisplayName() {
                return net.minecraft.network.chat.Component.literal("自主采矿设置");
            }

            @Override
            public net.minecraft.world.inventory.AbstractContainerMenu createMenu(
                    int containerId, net.minecraft.world.entity.player.Inventory inv,
                    net.minecraft.world.entity.player.Player player) {
                return new com.gzx.maidmining.menu.MiningConfigMenu(containerId, inv, entityId, true);
            }
        };
    }

    @Override
    public boolean workPointTask(EntityMaid maid) {
        return true;
    }

    @Override
    public String getMaidActionSummary() {
        return "auto_mining";
    }
}
