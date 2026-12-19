package com.gzx.maidmining;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * 「烧制模式」：在工作站旁边自己烧矿。
 *
 * <p>对工作站周围一定范围内的熔炉：</p>
 * <ol>
 *   <li>输入槽空 → 从女仆背包（或附近箱子）拿能烧的东西放进去</li>
 *   <li>燃料槽不够 → 补燃料</li>
 *   <li>输出槽有东西 → 取出来放进女仆背包（背包满了就放旁边箱子）</li>
 * </ol>
 */
public final class Smelting {

    /** 熔炉里三个槽：0=输入 1=燃料 2=输出 */
    private static final int SLOT_IN = 0;
    private static final int SLOT_FUEL = 1;
    private static final int SLOT_OUT = 2;

    private Smelting() {
    }

    private record Oven(IItemHandler inv, boolean blast, AbstractFurnaceBlockEntity entity) {}
    private static final String OWNER = "maidmining_furnace_station";
    private static final String STATION_ID = "maidmining_furnace_station_id";
    private static final String INPUT = "maidmining_furnace_input";

    private static List<Oven> findFurnaces(ServerLevel level, BlockPos station, int radius) {
        List<Oven> list = new ArrayList<>();
        for (int dx=-radius; dx<=radius; dx++) for (int dy=-2; dy<=2; dy++) for (int dz=-radius; dz<=radius; dz++) {
            BlockPos pos = station.offset(dx,dy,dz);
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            boolean blast = state.is(net.minecraft.world.level.block.Blocks.BLAST_FURNACE);
            if (!blast && !state.is(net.minecraft.world.level.block.Blocks.FURNACE)) continue;
            var h = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
            if (h != null && h.getSlots() >= 3 && level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace)
                list.add(new Oven(h,blast,furnace));
        }
        return list;
    }

    public record Result(int work, String waiting) {}

    public static int tick(ServerLevel level, EntityMaid maid, BlockPos station, int radius) {
        return process(level, maid, station, radius).work();
    }

    public static Result process(ServerLevel level, EntityMaid maid, BlockPos station, int radius) {
        List<Oven> furnaces = findFurnaces(level, station, radius);
        if (furnaces.isEmpty()) return new Result(0, "");
        var owner = level.getBlockEntity(station) instanceof com.gzx.maidmining.block.MiningStationBlockEntity be
                ? be : null;
        boolean active = false, noFuel = false, wrongFuel = false;
        IItemHandler bag = maid.getAvailableBackpackInv();
        List<IItemHandler> chests = StationStorage.findContainers(level, station);
        int work = 0;

        for (var oven : furnaces) {
            var f = oven.inv();
            ItemStack in = f.getStackInSlot(SLOT_IN);
            ItemStack out = f.getStackInSlot(SLOT_OUT);
            // 不取出玩家已有的输入，也不接管非矿业配方。
            var data = oven.entity().getPersistentData();
            boolean ours = data.contains(OWNER) && data.getLong(OWNER) == station.asLong()
                    && (owner == null || (data.hasUUID(STATION_ID)
                        ? owner.stationId().equals(data.getUUID(STATION_ID)) : owner.acceptsLegacyBinding()));
            var existingFuel = f.getStackInSlot(SLOT_FUEL);
            if (!existingFuel.isEmpty() && !safeFuel(existingFuel)) {
                if (ours && (!in.isEmpty() || !out.isEmpty())) wrongFuel = true;
                continue;
            }
            if (!in.isEmpty() || !out.isEmpty()) {
                if (!ours) continue;
                if ((!in.isEmpty() && (!data.getString(INPUT).equals(itemId(in)) || !isSmeltable(level,in,oven.blast())))
                        || (!out.isEmpty() && !SMELT_RESULT_OK.contains(out.getItem()))) {
                    data.remove(OWNER);
                    data.remove(STATION_ID);
                    data.remove(INPUT);
                    oven.entity().setChanged();
                    continue;
                }
            }
            if (!out.isEmpty()) {
                ItemStack taken = f.extractItem(SLOT_OUT, out.getCount(), false);
                ItemStack rest = StationStorage.give(maid, taken);
                if (!rest.isEmpty()) {
                    for (IItemHandler c : chests) {
                        for (int s = 0; s < c.getSlots() && !rest.isEmpty(); s++) {
                            rest = c.insertItem(s, rest, false);
                        }
                    }
                }
                if (!rest.isEmpty()) {
                    net.minecraft.world.level.block.Block.popResource(level, station.above(), rest);
                }
                work++;
            }

            // ② 补燃料
            if (in.isEmpty()) {
                if (!transfer(level, station, bag, chests, f, SLOT_IN, false, oven.blast())) {
                    if (ours) {
                        data.remove(OWNER);
                        data.remove(STATION_ID);
                        data.remove(INPUT);
                        oven.entity().setChanged();
                    }
                    continue;
                }
                data.putLong(OWNER, station.asLong());
                if (owner != null) data.putUUID(STATION_ID, owner.stationId());
                data.putString(INPUT, itemId(f.getStackInSlot(SLOT_IN)));
                oven.entity().setChanged();
                work++;
            }
            if (f.getStackInSlot(SLOT_FUEL).getCount() < 8
                    && transfer(level, station, bag, chests, f, SLOT_FUEL, true)) work++;
            active = true;
            if (f.getStackInSlot(SLOT_FUEL).isEmpty()
                    && !oven.entity().getBlockState().getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT))
                noFuel = true;
        }
        return new Result(work, wrongFuel ? "请更换炉内燃料" : noFuel ? "等待熔炉燃料" : active ? "熔炼中" : "");
    }

    // 先模拟接收量。实际插入若有差额，按原槽、背包、箱子、站旁掉落的顺序返还。
    static boolean transfer(ServerLevel level, BlockPos station, IItemHandler bag, List<IItemHandler> chests,
                            IItemHandler furnace, int target, boolean fuel) {
        return transfer(level,station,bag,chests,furnace,target,fuel,false);
    }

    private static boolean transfer(ServerLevel level, BlockPos station, IItemHandler bag, List<IItemHandler> chests,
                                    IItemHandler furnace, int target, boolean fuel, boolean blast) {
        List<IItemHandler> sources = new ArrayList<>();
        sources.add(bag);
        sources.addAll(chests);
        for (var source : sources) {
            for (int i = 0; i < source.getSlots(); i++) {
                ItemStack trial = source.extractItem(i, 16, true);
                if (trial.isEmpty() || !(fuel ? safeFuel(trial) : isSmeltable(level, trial, blast))) continue;
                int amount = trial.getCount() - furnace.insertItem(target, trial.copy(), true).getCount();
                if (amount <= 0) continue;
                ItemStack taken = source.extractItem(i, amount, false);
                if (taken.isEmpty()) continue;
                int count = taken.getCount();
                ItemStack rest = furnace.insertItem(target, taken, false);
                boolean moved = rest.getCount() < count;
                if (!rest.isEmpty()) rest = source.insertItem(i, rest, false);
                for (var dest : sources) {
                    if (rest.isEmpty()) break;
                    for (int j = 0; j < dest.getSlots() && !rest.isEmpty(); j++) rest = dest.insertItem(j, rest, false);
                }
                if (!rest.isEmpty()) net.minecraft.world.level.block.Block.popResource(level, station.above(), rest);
                return moved;
            }
        }
        return false;
    }

    /**
     * 允许烧的<strong>结果</strong>：只有矿物产物。
     *
     * <p>用白名单而不是黑名单 —— 黑名单永远漏：生肉、黏土球、海带这些
     * "有烧制配方但跟挖矿无关"的东西会被塞进熔炉，白烧燃料。</p>
     */
    private static final java.util.Set<net.minecraft.world.item.Item> SMELT_RESULT_OK =
            java.util.Set.of(
                    net.minecraft.world.item.Items.IRON_INGOT,
                    net.minecraft.world.item.Items.GOLD_INGOT,
                    net.minecraft.world.item.Items.COPPER_INGOT,
                    net.minecraft.world.item.Items.NETHERITE_SCRAP,
                    net.minecraft.world.item.Items.DIAMOND,
                    net.minecraft.world.item.Items.EMERALD,
                    net.minecraft.world.item.Items.LAPIS_LAZULI,
                    net.minecraft.world.item.Items.REDSTONE,
                    net.minecraft.world.item.Items.COAL,
                    net.minecraft.world.item.Items.QUARTZ,
                    net.minecraft.world.item.Items.BRICK,
                    net.minecraft.world.item.Items.GLASS,
                    net.minecraft.world.item.Items.TERRACOTTA
            );

    private static String itemId(ItemStack stack) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static boolean safeFuel(ItemStack stack) {
        return (stack.is(net.minecraft.world.item.Items.COAL) || stack.is(net.minecraft.world.item.Items.CHARCOAL)
                || stack.is(net.minecraft.world.item.Items.COAL_BLOCK)) && stack.getComponentsPatch().isEmpty()
                && AbstractFurnaceBlockEntity.isFuel(stack);
    }

    private static boolean isSmeltable(ServerLevel level, ItemStack stack, boolean blast) {
        if (stack.isEmpty() || stack.isDamageableItem() || !stack.getComponentsPatch().isEmpty()) return false;
        var input = new SingleRecipeInput(stack);
        var manager = level.getRecipeManager();
        var recipe = blast
                ? manager.getRecipeFor(RecipeType.BLASTING, input, level).map(h -> h.value().getResultItem(level.registryAccess()))
                : manager.getRecipeFor(RecipeType.SMELTING, input, level).map(h -> h.value().getResultItem(level.registryAccess()));
        return recipe.isPresent() && SMELT_RESULT_OK.contains(recipe.get().getItem());
    }
}
