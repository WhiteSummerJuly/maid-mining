package com.gzx.maidmining.item;

import com.gzx.maidmining.block.MiningStationBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

import java.util.List;
import net.minecraft.world.item.component.CustomData;

/**
 * 矿区工牌（饰品）。
 *
 * <p>用法：</p>
 * <ol>
 *   <li>拿工牌右键「矿业工作站」→ 绑定那个站</li>
 *   <li>把它放进女仆的饰品栏</li>
 * </ol>
 * <p>装备后会把自己的状态上报给工作站；工作站里放了御币，就会自动把区域发给她。</p>
 */
public class MiningBadgeItem extends Item {

    private static final String KEY = "BadgeStation";

    public MiningBadgeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!MiningStationBlock.isStation(level, pos)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide()) {
            ItemStack stack = context.getItemInHand();
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA,
                    net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
            tag.putIntArray(KEY, new int[]{pos.getX(), pos.getY(), pos.getZ()});
            tag.putString("StationDim", level.dimension().location().toString());
            if (level.getBlockEntity(pos) instanceof com.gzx.maidmining.block.MiningStationBlockEntity be)
                tag.putUUID("BadgeStationId",be.stationId());
            tag.putBoolean("NewBinding", true);
            stack.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
            if (context.getPlayer() != null) {
                context.getPlayer().displayClientMessage(
                        Component.literal("工牌已绑定工作站：" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        BlockPos pos = stationOf(stack);
        tooltip.add(Component.literal("右键工作站：绑定").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("装备在女仆饰品栏里生效").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("绑定：" + (pos == null ? "未绑定"
                : pos.getX() + ", " + pos.getY() + ", " + pos.getZ())).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** 读工牌上绑定的工作站坐标 */
    public static BlockPos stationOf(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        int[] v = tag.getIntArray(KEY);
        if (v.length == 3) {
            return new BlockPos(v[0], v[1], v[2]);
        }
        return null;
    }

    /** 改工牌绑定的站（女仆被重新分配到别的站时用，避免工牌还指着老站） */
    public static boolean local(ItemStack stack, net.minecraft.world.level.Level level) {
        String dim = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("StationDim");
        return dim.isEmpty() || dim.equals(level.dimension().location().toString());
    }

    public static boolean matches(ItemStack badge, com.gzx.maidmining.block.MiningStationBlockEntity be) {
        var tag = badge.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.hasUUID("BadgeStationId") ? be.stationId().equals(tag.getUUID("BadgeStationId"))
                : be.acceptsLegacyBinding();
    }

    public static boolean pending(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean("NewBinding");
    }

    public static void setStation(ItemStack stack, BlockPos pos, net.minecraft.world.level.Level level) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
        tag.putIntArray(KEY, new int[]{pos.getX(), pos.getY(), pos.getZ()});
        tag.putString("StationDim", level.dimension().location().toString());
        if (level.getBlockEntity(pos) instanceof com.gzx.maidmining.block.MiningStationBlockEntity be)
            tag.putUUID("BadgeStationId",be.stationId());
        tag.remove("NewBinding");
        stack.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
    }
}
