package com.wuyulbw.dimensionmanagement.player;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.ItemStack;

public final class InventoryStateCodecs {
    public static final Codec<Map<String, List<ItemStack>>> INVENTORY_CODEC = Codec
            .unboundedMap(Codec.STRING, ItemStack.OPTIONAL_CODEC.listOf());

    private InventoryStateCodecs() {
    }
}
