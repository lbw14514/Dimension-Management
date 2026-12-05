package com.wuyulbw.dimensionmanagement.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

class InventoryStateStoreTest {
    @Test
    void codecRoundTripsEmptySlots() {
        Map<String, List<ItemStack>> state = Map.of(
                "dimensionmanagement:sky_test",
                List.of(ItemStack.EMPTY, ItemStack.EMPTY)
        );

        JsonElement json = InventoryStateCodecs.INVENTORY_CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow();
        Map<String, List<ItemStack>> decoded = InventoryStateCodecs.INVENTORY_CODEC
                .parse(JsonOps.INSTANCE, json).getOrThrow();

        assertEquals(1, decoded.size());
        assertEquals(2, decoded.get("dimensionmanagement:sky_test").size());
        assertTrue(decoded.get("dimensionmanagement:sky_test").stream().allMatch(ItemStack::isEmpty));
    }
}
