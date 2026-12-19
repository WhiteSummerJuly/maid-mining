package com.gzx.maidmining.item;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.gzx.maidmining.MaidMining;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.core.component.DataComponents;

import java.util.List;

/**
 * 采矿御币：圈一块地交给女仆去挖。
 *
 * <ul>
 *   <li><b>Shift + 右键方块</b> → 记下起点 A</li>
 *   <li><b>右键方块</b> → 记下对角终点 B（区域成形）</li>
 *   <li><b>右键女仆</b> → 把这块区域交给她，她开始挖</li>
 * </ul>
 */
public class MiningGoheiItem extends Item {

    private static final String KEY_A = "CornerA";
    private static final String KEY_B = "CornerB";
    private static final String AREA_DIM = "MiningAreaDim";

    public static boolean localArea(ItemStack stack, net.minecraft.world.level.Level level) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return level.dimension().location().toString().equals(tag.getString(AREA_DIM));
    }

    public MiningGoheiItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || context.getLevel().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        BlockPos pos = context.getClickedPos();

        // 右键「女仆矿业工作站」= 把工作站绑定到御币上
        if (context.getLevel().getBlockState(pos).getBlock() instanceof com.gzx.maidmining.block.MiningStationBlock) {
            setCorner(stack, "Station", pos);
            var binding = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            binding.putString("StationDim", context.getLevel().dimension().location().toString());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(binding));
            player.displayClientMessage(Component.literal("工作站已绑定：" + fmt(pos) + "（右键女仆时一起交给她）"), true);
            return InteractionResult.SUCCESS;
        }

        if (player.isShiftKeyDown()) {
            var area = stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            area.remove(KEY_B);
            area.putString(AREA_DIM, context.getLevel().dimension().location().toString());
            stack.set(DataComponents.CUSTOM_DATA,CustomData.of(area));
            setCorner(stack, KEY_A, pos);
            player.displayClientMessage(Component.literal("起点已记录：" + fmt(pos)), true);
            return InteractionResult.SUCCESS;
        }

        BlockPos a = getCorner(stack, KEY_A);
        if (a == null) {
            player.displayClientMessage(Component.literal("先 Shift+右键 设定起点"), true);
            return InteractionResult.SUCCESS;
        }
        if (!localArea(stack,context.getLevel())) {
            player.displayClientMessage(Component.literal("起点维度不符或未记录，请在本维度重新选择起点"),true);
            return InteractionResult.SUCCESS;
        }
        setCorner(stack, KEY_B, pos);
        player.displayClientMessage(
                Component.literal("区域已绑定：" + fmt(a) + " → " + fmt(pos)
                        + "（" + (Math.abs(a.getX() - pos.getX()) + 1) + "×"
                        + (Math.abs(a.getY() - pos.getY()) + 1) + "×"
                        + (Math.abs(a.getZ() - pos.getZ()) + 1) + "）"), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(target instanceof EntityMaid maid)) {
            return InteractionResult.PASS;
        }
        BlockPos station = getCorner(stack, "Station");
        if (station != null) {
            String dim = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("StationDim");
            if ((!dim.isEmpty() && !dim.equals(player.level().dimension().location().toString()))
                    || !player.level().hasChunkAt(station)
                    || !(player.level().getBlockEntity(station) instanceof com.gzx.maidmining.block.MiningStationBlockEntity be)) {
                player.displayClientMessage(Component.literal("工作站不在当前维度、未加载或已拆除，请检查绑定"), true);
                return InteractionResult.SUCCESS;
            }
            if (be.isAutoStation()) {
                if (!com.gzx.maidmining.world.AutoReturn.confirmSite(maid, station)) {
                    player.displayClientMessage(Component.literal("返程点缺失，请带女仆到距站超过4格的新矿点，再用御币右键她"), true);
                    return InteractionResult.SUCCESS;
                }
                com.gzx.maidmining.world.AutoReturn.resume(maid);
                com.gzx.maidmining.world.StationAssign.assignAuto(maid, station);
                player.displayClientMessage(Component.literal("已绑定自主采矿站 " + fmt(station)), true);
                return InteractionResult.SUCCESS;
            }
            if (getCorner(stack,KEY_A) != null && !localArea(stack,player.level())) {
                player.displayClientMessage(Component.literal("区域维度不符或未记录，请重新圈地"),true);
                return InteractionResult.SUCCESS;
            }
            com.gzx.maidmining.world.StationAssign.bind(maid, station);
            player.displayClientMessage(Component.literal("已绑定工作站 " + fmt(station)), true);
        }
        BlockPos a = getCorner(stack, KEY_A);
        BlockPos b = getCorner(stack, KEY_B);
        if (a == null || b == null) {
            player.displayClientMessage(Component.literal("这块地还没圈好（先定起点和终点）"), true);
            return InteractionResult.SUCCESS;
        }
        if (maid.level() != player.level() || !localArea(stack,player.level())) {
            player.displayClientMessage(Component.literal("区域维度不符或未记录，请重新圈地"),true);
            return InteractionResult.SUCCESS;
        }
        com.gzx.maidmining.world.StationAssign.assignDirect(maid, station, a, b);
        MaidMining.debug("[debug] 区域已交给女仆 {}：{} → {}", maid.getUUID(), a, b);
        player.displayClientMessage(Component.literal("这块地交给她了：" + fmt(a) + " → " + fmt(b)), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        BlockPos a = getCorner(stack, KEY_A);
        BlockPos b = getCorner(stack, KEY_B);
        tooltip.add(Component.literal("Shift+右键：定起点").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("右键：定对角终点").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("右键女仆：把这块地交给她挖").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("起点：" + (a == null ? "未设定" : fmt(a))).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal("终点：" + (b == null ? "未设定" : fmt(b))).withStyle(ChatFormatting.DARK_GRAY));
    }

    // ------------------------------------------------------------------

    /** 读物品上存的整数（没有就用默认值） */
    public static int getInt(ItemStack stack, String key, int def) {
        int v = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt(key);
        return v <= 0 ? def : v;
    }

    /** 写整数到物品 */
    public static void setInt(ItemStack stack, String key, int value) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putInt(key, value);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static String fmt(BlockPos p) {
        return p.getX() + ", " + p.getY() + ", " + p.getZ();
    }

    private static void setCorner(ItemStack stack, String key, BlockPos pos) {
        CustomData data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = data.copyTag();
        tag.putIntArray(key, new int[]{pos.getX(), pos.getY(), pos.getZ()});
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /** 给外部读角点用（工作站发区域给女仆时会读） */
    public static BlockPos cornerOf(ItemStack stack, String key) {
        return getCorner(stack, key);
    }

    private static BlockPos getCorner(ItemStack stack, String key) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(key)) {
            return null;
        }
        int[] v = tag.getIntArray(key);
        return v.length == 3 ? new BlockPos(v[0], v[1], v[2]) : null;
    }
}
