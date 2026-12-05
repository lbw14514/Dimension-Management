package com.wuyulbw.dimensionmanagement.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EnderChestStoreTest {
    private static Identifier OVERWORLD;
    private static Identifier NETHER;
    private static boolean gameReady;

    @BeforeAll
    static void bootstrap() {
        OVERWORLD = Identifier.parse("minecraft:overworld");
        NETHER = Identifier.parse("minecraft:the_nether");
        try {
            Class<?> loader = Class.forName(
                    "net.neoforged.fml.loading.FMLLoader", false, EnderChestStoreTest.class.getClassLoader());
            Method current = loader.getMethod("getCurrentOrNull");
            if (current.invoke(null) != null) {
                Bootstrap.bootStrap();
                gameReady = true;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            gameReady = false;
        }
    }

    @Test
    void codecRoundTripsMultiplePlayersAndDimensions() {
        Assumptions.assumeTrue(gameReady, "需要 FML 测试环境");
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        EnderChestStore store = new EnderChestStore(Map.of(
                key(alice, OVERWORLD), List.of(new ItemStack(Items.STONE, 2), ItemStack.EMPTY),
                key(alice, NETHER), List.of(new ItemStack(Items.DIRT, 5)),
                key(bob, OVERWORLD), List.of()
        ));
        JsonElement json = EnderChestStore.CODEC.encodeStart(JsonOps.INSTANCE, store).getOrThrow();
        EnderChestStore decoded = EnderChestStore.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        List<ItemStack> overworld = decoded.load(alice, OVERWORLD);
        assertEquals(2, overworld.size());
        assertTrue(overworld.get(0).is(Items.STONE));
        assertEquals(2, overworld.get(0).getCount());
        assertEquals(1, decoded.load(alice, NETHER).size());
        assertTrue(decoded.load(alice, NETHER).get(0).is(Items.DIRT));
        assertEquals(0, decoded.load(bob, OVERWORLD).size());
        assertTrue(decoded.contains(bob, OVERWORLD));
    }

    @Test
    void badItemOnlyDropsThatSlot() {
        Assumptions.assumeTrue(gameReady, "需要 FML 测试环境");
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000002");
        JsonObject root = new JsonObject();
        root.add(key(player, OVERWORLD), stacks(
                stack("minecraft:stone", 2),
                stack("testmod:missing_item", 1),
                stack("minecraft:dirt", 3)
        ));
        root.add(key(player, NETHER), stacks(stack("minecraft:dirt", 1)));

        EnderChestStore decoded = EnderChestStore.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow();

        List<ItemStack> overworld = decoded.load(player, OVERWORLD);
        assertEquals(3, overworld.size());
        assertTrue(overworld.get(0).is(Items.STONE));
        assertTrue(overworld.get(1).isEmpty());
        assertTrue(overworld.get(2).is(Items.DIRT));
        assertEquals(3, overworld.get(2).getCount());
        assertEquals(1, decoded.load(player, NETHER).size());

        JsonElement encoded = EnderChestStore.CODEC.encodeStart(JsonOps.INSTANCE, decoded).getOrThrow();
        assertTrue(encoded.toString().contains("testmod:missing_item"));
    }

    @Test
    void badKeysOnlyDropTheirOwnEntry() {
        Assumptions.assumeTrue(gameReady, "需要 FML 测试环境");
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000003");
        JsonObject root = new JsonObject();
        root.add("not-a-uuid|minecraft:overworld", stacks(stack("minecraft:stone", 1)));
        root.add(player + "|Not A Valid Id", stacks(stack("minecraft:dirt", 1)));
        root.add(key(player, OVERWORLD), stacks(stack("minecraft:stone", 4)));

        EnderChestStore decoded = EnderChestStore.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow();

        List<ItemStack> overworld = decoded.load(player, OVERWORLD);
        assertEquals(1, overworld.size());
        assertTrue(overworld.get(0).is(Items.STONE));
        assertEquals(4, overworld.get(0).getCount());

        JsonObject encoded = EnderChestStore.CODEC.encodeStart(JsonOps.INSTANCE, decoded)
                .getOrThrow().getAsJsonObject();
        assertEquals(1, encoded.size());
        assertTrue(encoded.has(key(player, OVERWORLD)));
    }

    @Test
    void malformedStackListOnlyDropsItsEntry() {
        Assumptions.assumeTrue(gameReady, "需要 FML 测试环境");
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000004");
        JsonObject root = new JsonObject();
        root.add(key(player, OVERWORLD), new JsonPrimitive("not a list"));
        root.add(key(player, NETHER), stacks(stack("minecraft:stone", 2)));

        EnderChestStore decoded = EnderChestStore.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow();

        assertFalse(decoded.contains(player, OVERWORLD));
        assertEquals(0, decoded.load(player, OVERWORLD).size());
        assertEquals(1, decoded.load(player, NETHER).size());
        assertEquals(2, decoded.load(player, NETHER).get(0).getCount());
    }

    @Test
    void keepsPlayersAndDimensionsIndependent() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        EnderChestStore store = new EnderChestStore(Map.of());

        store.save(alice, OVERWORLD, List.of(ItemStack.EMPTY, ItemStack.EMPTY));
        store.save(alice, NETHER, List.of(ItemStack.EMPTY));
        store.save(bob, OVERWORLD, List.of());

        assertTrue(store.contains(alice, OVERWORLD));
        assertTrue(store.contains(alice, NETHER));
        assertTrue(store.contains(bob, OVERWORLD));
        assertFalse(store.contains(bob, NETHER));
        assertEquals(2, store.load(alice, OVERWORLD).size());
        assertEquals(1, store.load(alice, NETHER).size());
        assertEquals(0, store.load(bob, OVERWORLD).size());
        assertEquals(0, store.load(bob, NETHER).size());
    }

    @Test
    void keepsShortAndLongListLengths() {
        UUID player = UUID.randomUUID();
        EnderChestStore store = new EnderChestStore(Map.of());

        store.save(player, OVERWORLD, List.of());
        assertTrue(store.contains(player, OVERWORLD));
        assertEquals(0, store.load(player, OVERWORLD).size());

        store.save(player, OVERWORLD, List.of(ItemStack.EMPTY));
        assertEquals(1, store.load(player, OVERWORLD).size());

        store.save(player, OVERWORLD, Collections.nCopies(40, ItemStack.EMPTY));
        assertEquals(40, store.load(player, OVERWORLD).size());
    }

    @Test
    void saveAndLoadDoNotShareListInstance() {
        UUID player = UUID.randomUUID();
        EnderChestStore store = new EnderChestStore(Map.of());

        List<ItemStack> input = new ArrayList<>(List.of(ItemStack.EMPTY));
        store.save(player, OVERWORLD, input);
        input.add(ItemStack.EMPTY);
        assertEquals(1, store.load(player, OVERWORLD).size());

        List<ItemStack> first = store.load(player, OVERWORLD);
        List<ItemStack> second = store.load(player, OVERWORLD);
        assertNotSame(first, second);
    }

    @Test
    void hasAnyDetectsPlayerDimensions() {
        UUID player = UUID.randomUUID();
        EnderChestStore store = new EnderChestStore(Map.of(
                key(player, OVERWORLD), List.of()
        ));

        assertTrue(store.hasAny(player));
        assertFalse(store.hasAny(UUID.randomUUID()));
    }

    @Test
    void constructorCopiesInputList() {
        UUID player = UUID.randomUUID();
        List<ItemStack> input = new ArrayList<>(List.of(ItemStack.EMPTY));
        Map<String, List<ItemStack>> raw = new HashMap<>();
        raw.put(key(player, OVERWORLD), input);

        EnderChestStore store = new EnderChestStore(raw);
        input.add(ItemStack.EMPTY);

        assertEquals(1, store.load(player, OVERWORLD).size());
    }

    private static String key(UUID player, Identifier dimension) {
        return player + "|" + dimension;
    }

    private static JsonArray stacks(JsonObject... stacks) {
        JsonArray array = new JsonArray();
        for (JsonObject stack : stacks) {
            array.add(stack);
        }
        return array;
    }

    private static JsonObject stack(String item, int count) {
        JsonObject stack = new JsonObject();
        stack.addProperty("id", item);
        stack.addProperty("count", count);
        return stack;
    }
}
