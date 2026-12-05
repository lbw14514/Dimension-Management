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

public final class CuriosStateStore extends SavedData {
    private static final Codec<CuriosStateStore> CODEC = Codec
            .unboundedMap(Codec.STRING, Codec.unboundedMap(Codec.STRING, ItemStack.OPTIONAL_CODEC.listOf()))
            .xmap(CuriosStateStore::new, CuriosStateStore::asMap);

    public static final SavedDataType<CuriosStateStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "curios_state"),
            CuriosStateStore::new,
            CODEC
    );

    private final Map<String, Map<String, List<ItemStack>>> states = new LinkedHashMap<>();

    private CuriosStateStore() {
    }

    private CuriosStateStore(Map<String, Map<String, List<ItemStack>>> states) {
        states.forEach((key, slots) -> {
            Map<String, List<ItemStack>> copied = new LinkedHashMap<>();
            slots.forEach((slot, stacks) -> copied.put(slot, List.copyOf(stacks)));
            this.states.put(key, copied);
        });
    }

    public static CuriosStateStore get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean contains(UUID player, Identifier dimension) {
        return states.containsKey(key(player, dimension));
    }

    public Map<String, List<ItemStack>> load(UUID player, Identifier dimension) {
        Map<String, List<ItemStack>> state = states.get(key(player, dimension));
        return state == null ? Map.of() : state;
    }

    public void save(UUID player, Identifier dimension, Map<String, List<ItemStack>> state) {
        Map<String, List<ItemStack>> copied = new LinkedHashMap<>();
        state.forEach((slot, stacks) -> copied.put(slot, List.copyOf(stacks)));
        states.put(key(player, dimension), copied);
        setDirty();
    }

    private Map<String, Map<String, List<ItemStack>>> asMap() {
        return Map.copyOf(states);
    }

    private static String key(UUID player, Identifier dimension) {
        return player + "|" + dimension;
    }
}
