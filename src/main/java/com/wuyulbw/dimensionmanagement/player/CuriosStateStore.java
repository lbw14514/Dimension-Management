package com.wuyulbw.dimensionmanagement.player;

import com.mojang.serialization.Codec;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class CuriosStateStore extends SavedData {
    private static final String INVENTORY = "inventory";
    private static final String IDENTIFIER = "Identifier";
    private static final String STACKS = "Stacks";
    private static final String COSMETICS = "Cosmetics";
    private static final String ITEMS = "Items";
    private static final String SLOT = "Slot";
    private static final String SIZE = "Size";

    // 坑：整体 CompoundTag 解码失败会整表回退，卸载模组后旧饰品状态可能丢。
    private static final Codec<CuriosStateStore> CODEC = Codec
            .unboundedMap(Codec.STRING, CompoundTag.CODEC)
            .xmap(CuriosStateStore::new, CuriosStateStore::asMap);

    public static final SavedDataType<CuriosStateStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "curios_state"),
            CuriosStateStore::new,
            CODEC
    );

    private final Map<String, CompoundTag> states = new LinkedHashMap<>();

    private CuriosStateStore() {
    }

    private CuriosStateStore(Map<String, CompoundTag> states) {
        states.forEach((key, value) -> this.states.put(key, value.copy()));
    }

    public static CuriosStateStore get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    // 旧格式没有 inventory 字段，直接当成空状态会让玩家饰品被清空
    public boolean contains(UUID player, Identifier dimension) {
        CompoundTag state = states.get(key(player, dimension));
        return state != null && state.contains(INVENTORY);
    }

    public ListTag load(UUID player, Identifier dimension) {
        CompoundTag state = states.get(key(player, dimension));
        if (state == null || !state.contains(INVENTORY)) {
            return null;
        }
        return state.getListOrEmpty(INVENTORY).copy();
    }

    public void save(UUID player, Identifier dimension, ListTag inventory) {
        String key = key(player, dimension);
        Map<String, CompoundTag> merged = new LinkedHashMap<>();
        CompoundTag previous = states.get(key);
        if (previous != null) {
            collectEntries(previous.getListOrEmpty(INVENTORY), merged);
        }
        collectEntries(inventory, merged);

        ListTag mergedInventory = new ListTag();
        for (CompoundTag entry : merged.values()) {
            mergedInventory.add(entry);
        }

        CompoundTag wrapper = new CompoundTag();
        wrapper.put(INVENTORY, mergedInventory);
        states.put(key, wrapper);
        setDirty();
    }

    private Map<String, CompoundTag> asMap() {
        Map<String, CompoundTag> copy = new LinkedHashMap<>();
        states.forEach((key, value) -> copy.put(key, value.copy()));
        return copy;
    }

    private static void collectEntries(ListTag list, Map<String, CompoundTag> entries) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i).orElse(null);
            if (entry == null) {
                continue;
            }
            String identifier = entry.getString(IDENTIFIER).orElse("");
            if (identifier.isEmpty()) {
                continue;
            }
            CompoundTag previous = entries.get(identifier);
            entries.put(identifier, previous == null ? entry.copy() : mergeEntry(previous, entry));
        }
    }

    // Curios 恢复只填充当前槽位，缩槽后多出的饰品用旧条目补回，避免下一轮保存覆盖
    private static CompoundTag mergeEntry(CompoundTag older, CompoundTag newer) {
        CompoundTag merged = newer.copy();
        mergeExtraSlots(older, merged, STACKS);
        mergeExtraSlots(older, merged, COSMETICS);
        return merged;
    }

    private static void mergeExtraSlots(CompoundTag older, CompoundTag merged, String key) {
        CompoundTag oldStacks = older.getCompoundOrEmpty(key);
        if (oldStacks.isEmpty()) {
            return;
        }
        CompoundTag newStacks = merged.getCompoundOrEmpty(key).copy();
        int oldSize = oldStacks.getIntOr(SIZE, 0);
        int newSize = newStacks.getIntOr(SIZE, 0);
        if (oldSize <= newSize) {
            return;
        }

        Map<Integer, CompoundTag> items = new LinkedHashMap<>();
        collectItems(newStacks.getListOrEmpty(ITEMS), items, 0, newSize);
        collectItems(oldStacks.getListOrEmpty(ITEMS), items, newSize, oldSize);

        ListTag mergedItems = new ListTag();
        for (CompoundTag item : items.values()) {
            mergedItems.add(item);
        }
        newStacks.put(ITEMS, mergedItems);
        newStacks.putInt(SIZE, oldSize);
        merged.put(key, newStacks);
    }

    private static void collectItems(ListTag list, Map<Integer, CompoundTag> items, int from, int to) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i).orElse(null);
            if (item == null) {
                continue;
            }
            int slot = item.getIntOr(SLOT, -1);
            if (slot >= from && slot < to) {
                items.put(slot, item.copy());
            }
        }
    }

    private static String key(UUID player, Identifier dimension) {
        return player + "|" + dimension;
    }
}
