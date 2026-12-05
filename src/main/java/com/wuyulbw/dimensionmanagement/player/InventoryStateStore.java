package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class InventoryStateStore {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES = DeferredRegister.create(
            NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
            DimensionManagement.MOD_ID
    );

    public static final Supplier<AttachmentType<Map<String, List<ItemStack>>>> INVENTORY_STATE =
            ATTACHMENT_TYPES.register("inventory_state", () -> AttachmentType
                    .builder(InventoryStateStore::newState)
                    .serialize(InventoryStateCodecs.INVENTORY_CODEC.fieldOf("inventories"))
                    .copyOnDeath()
                    .build());

    private InventoryStateStore() {
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }

    public static void save(ServerPlayer player, Identifier dimension, List<ItemStack> stacks) {
        Map<String, List<ItemStack>> states = new LinkedHashMap<>(player.getData(INVENTORY_STATE.get()));
        states.put(dimension.toString(), copyStacks(stacks));
        player.setData(INVENTORY_STATE.get(), states);
    }

    public static boolean contains(ServerPlayer player, Identifier dimension) {
        return player.getData(INVENTORY_STATE.get()).containsKey(dimension.toString());
    }

    public static List<ItemStack> load(ServerPlayer player, Identifier dimension) {
        List<ItemStack> stacks = player.getData(INVENTORY_STATE.get()).get(dimension.toString());
        return stacks == null ? List.of() : copyStacks(stacks);
    }

    public static List<ItemStack> snapshot(ServerPlayer player) {
        var inventory = player.getInventory();
        List<ItemStack> stacks = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return stacks;
    }

    public static void apply(ServerPlayer player, List<ItemStack> stacks) {
        // 坑：只处理原版 41 槽，Curios、末影箱和容器不包含。
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            inventory.setItem(slot, slot < stacks.size() ? stacks.get(slot).copy() : ItemStack.EMPTY);
        }
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    private static Map<String, List<ItemStack>> newState() {
        return new LinkedHashMap<>();
    }

    private static List<ItemStack> copyStacks(List<ItemStack> stacks) {
        List<ItemStack> copy = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            copy.add(stack.copy());
        }
        return List.copyOf(copy);
    }
}
