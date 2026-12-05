package com.wuyulbw.dimensionmanagement.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

class EnderChestStoreTest {
    @Test
    void codecRoundTripsDimensionState() {
        UUID player = UUID.randomUUID();
        Identifier dimension = Identifier.parse("testmod:sky");
        String key = player + "|" + dimension;

        EnderChestStore store = new EnderChestStore(Map.of(key, List.of(ItemStack.EMPTY)));
        JsonElement json = EnderChestStore.CODEC.encodeStart(JsonOps.INSTANCE, store).getOrThrow();
        EnderChestStore decoded = EnderChestStore.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        assertTrue(decoded.contains(player, dimension));
        assertEquals(1, decoded.load(player, dimension).size());
        assertTrue(decoded.load(player, dimension).getFirst().isEmpty());
    }
}
