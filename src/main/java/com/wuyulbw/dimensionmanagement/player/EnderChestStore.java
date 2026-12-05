package com.wuyulbw.dimensionmanagement.player;

import com.mojang.serialization.Codec;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class EnderChestStore extends SavedData {
    static final Codec<EnderChestStore> CODEC = Codec
            .unboundedMap(Codec.STRING, ItemStack.OPTIONAL_CODEC.listOf())
            .xmap(EnderChestStore::new, EnderChestStore::asMap);

    public static final SavedDataType<EnderChestStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "ender_chests"),
            EnderChestStore::new,
            CODEC
    );

    private final Map<String, List<ItemStack>> inventories = new LinkedHashMap<>();

    private EnderChestStore() {
    }

    EnderChestStore(Map<String, List<ItemStack>> inventories) {
        inventories.forEach((key, value) -> this.inventories.put(key, List.copyOf(value)));
    }

    public static EnderChestStore get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean contains(UUID player, Identifier dimension) {
        return inventories.containsKey(key(player, dimension));
    }

    public List<ItemStack> load(UUID player, Identifier dimension) {
        List<ItemStack> stacks = inventories.get(key(player, dimension));
        return stacks == null ? List.of() : stacks;
    }

    public void save(UUID player, Identifier dimension, List<ItemStack> stacks) {
        inventories.put(key(player, dimension), List.copyOf(stacks));
        setDirty();
    }

    private Map<String, List<ItemStack>> asMap() {
        return Map.copyOf(inventories);
    }

    private static String key(UUID player, Identifier dimension) {
        return player + "|" + dimension;
    }
}
