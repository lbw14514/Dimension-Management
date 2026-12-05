package com.wuyulbw.dimensionmanagement.quarantine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class QuarantineStoreTest {
    private static boolean gameReady;

    @BeforeAll
    static void bindItemsWhenBootstrapped() {
        if (!fmlLoaderActive()) {
            return;
        }
        try {
            Bootstrap.bootStrap();
            bindMaxStackSize(Items.STONE);
            bindMaxStackSize(Items.DIRT);
            gameReady = true;
        } catch (Exception | LinkageError error) {
            gameReady = false;
        }
    }

    private static boolean fmlLoaderActive() {
        try {
            Class<?> loader = Class.forName(
                    "net.neoforged.fml.loading.FMLLoader", false, QuarantineStoreTest.class.getClassLoader());
            Method getCurrentOrNull = loader.getMethod("getCurrentOrNull");
            return getCurrentOrNull.invoke(null) != null;
        } catch (ReflectiveOperationException | LinkageError error) {
            return false;
        }
    }

    @Test
    void invalidPlayerUuidIsRejectedWithoutThrowing() {
        JsonObject entry = entryJson("bad", "not-a-uuid", "testmod:sky", new JsonArray());

        assertTrue(QuarantineStore.Entry.CODEC.parse(JsonOps.INSTANCE, entry).error().isPresent());
    }

    @Test
    void invalidDimensionIsRejectedWithoutThrowing() {
        JsonObject entry = entryJson("bad", UUID.randomUUID().toString(), "bad dimension", new JsonArray());

        assertTrue(QuarantineStore.Entry.CODEC.parse(JsonOps.INSTANCE, entry).error().isPresent());
    }

    @Test
    void topLevelCodecSurvivesInvalidEntries() {
        String player = UUID.randomUUID().toString();
        JsonArray entries = new JsonArray();
        entries.add(entryJson("bad-player", "not-a-uuid", "testmod:sky", new JsonArray()));
        entries.add(entryJson("bad-dimension", player, "bad dimension", new JsonArray()));
        entries.add(entryJson("empty", player, "testmod:sky", new JsonArray()));

        QuarantineStore store = parseStore(entries);

        assertEquals(0, store.allEntries().size());
    }

    @Test
    void removeIsIdempotent() {
        QuarantineStore store = new QuarantineStore(List.of(new QuarantineStore.Entry(
                "id", UUID.randomUUID(), Identifier.parse("testmod:sky"), 1L, "test", List.of())));

        assertNotNull(store.remove("id"));
        assertNull(store.remove("id"));
    }

    @Test
    void unknownEntryCannotBeGivenAway() {
        QuarantineStore store = new QuarantineStore();

        assertEquals(0, store.giveTo(null, "missing", item -> true));
    }

    @Test
    void realItemStackRoundTripsThroughCodec() {
        requireGame();
        ItemStack stack = new ItemStack(Items.STONE, 5);
        QuarantineStore.Entry entry = new QuarantineStore.Entry(
                "entry",
                UUID.randomUUID(),
                Identifier.parse("testmod:sky"),
                1L,
                "inventory",
                List.of(stack)
        );

        JsonElement json = QuarantineStore.Entry.CODEC.encodeStart(JsonOps.INSTANCE, entry).getOrThrow();
        QuarantineStore.Entry decoded = QuarantineStore.Entry.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();

        assertEquals(1, decoded.stacks().size());
        assertTrue(ItemStack.matches(stack, decoded.stacks().getFirst()));
    }

    @Test
    void unknownItemStackIsSkipped() {
        requireGame();
        String player = UUID.randomUUID().toString();
        JsonArray stacks = stoneStacks(1);
        JsonObject unknown = new JsonObject();
        unknown.addProperty("id", "missingmod:gone");
        unknown.addProperty("count", 1);
        stacks.add(unknown);
        JsonObject oversized = new JsonObject();
        oversized.addProperty("id", "minecraft:stone");
        oversized.addProperty("count", 200);
        stacks.add(oversized);

        JsonArray entries = new JsonArray();
        entries.add(entryJson("mixed", player, "testmod:sky", stacks));

        QuarantineStore store = parseStore(entries);

        assertEquals(1, store.allEntries().size());
        assertEquals(1, store.allEntries().getFirst().stacks().size());
    }

    @Test
    void rawNbtSurvivesWhenItemCannotBeDecoded() {
        requireGame();
        String player = UUID.randomUUID().toString();
        JsonArray raw = new JsonArray();
        JsonObject unknown = new JsonObject();
        unknown.addProperty("id", "missingmod:still_gone");
        unknown.addProperty("count", 1);
        raw.add(unknown);
        JsonObject entry = entryJson("raw-only", player, "testmod:sky", new JsonArray());
        entry.add("raw_stacks", raw);

        QuarantineStore.Entry decoded = QuarantineStore.Entry.CODEC
                .parse(JsonOps.INSTANCE, entry)
                .getOrThrow();

        assertEquals(0, decoded.stacks().size());
        assertEquals(1, decoded.rawStacks().size());
        assertTrue(decoded.rawStacks().getFirst().getString("id").orElseThrow().contains("still_gone"));
    }

    @Test
    void oversizedStackIsSplitBeforeStoring() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        store.quarantineSystem(Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 150), "test");

        QuarantineStore.Entry entry = store.allEntries().getFirst();
        List<ItemStack> stacks = entry.stacks();
        assertEquals(3, stacks.size());
        assertEquals(150, stacks.stream().mapToInt(ItemStack::getCount).sum());

        JsonElement json = QuarantineStore.Entry.CODEC.encodeStart(JsonOps.INSTANCE, entry).getOrThrow();
        QuarantineStore.Entry decoded = QuarantineStore.Entry.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(3, decoded.stacks().size());
        assertEquals(150, decoded.stacks().stream().mapToInt(ItemStack::getCount).sum());
    }

    @Test
    void fullInventoryKeepsEntry() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        QuarantineStore.Entry entry = store.quarantineSystem(
                Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 10), "test");
        Inventory inventory = fullInventory();

        assertEquals(0, store.giveTo(inventory, entry.id(), item -> true));
        assertNotNull(store.find(entry.id()));
        assertEquals(10, store.find(entry.id()).stacks().getFirst().getCount());
    }

    @Test
    void giveMergesIntoPartialStackWithoutLoss() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        QuarantineStore.Entry entry = store.quarantineSystem(
                Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 20), "test");
        Inventory inventory = fullInventory();
        inventory.setItem(0, new ItemStack(Items.STONE, 60));

        assertEquals(4, store.giveTo(inventory, entry.id(), item -> true));
        assertEquals(64, inventory.getItem(0).getCount());
        assertEquals(16, store.find(entry.id()).stacks().getFirst().getCount());
    }

    @Test
    void releaseMergesPartiallyAndKeepsRemainder() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        QuarantineStore.Entry entry = store.quarantineSystem(
                Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 20), "test");
        Inventory inventory = fullInventory();
        inventory.setItem(0, new ItemStack(Items.STONE, 60));

        assertEquals(4, store.releaseAllowed(QuarantineStore.SYSTEM_PLAYER, inventory, item -> true));
        assertEquals(64, inventory.getItem(0).getCount());
        assertEquals(16, store.find(entry.id()).stacks().getFirst().getCount());
    }

    @Test
    void releaseWithoutSpaceDoesNotMarkDirty() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        QuarantineStore.Entry entry = store.quarantineSystem(
                Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 10), "test");
        store.setDirty(false);
        Inventory inventory = fullInventory();

        assertEquals(0, store.releaseAllowed(QuarantineStore.SYSTEM_PLAYER, inventory, item -> true));
        assertFalse(store.isDirty());
        assertNotNull(store.find(entry.id()));
    }

    @Test
    void claimingEntryTwiceDoesNotDuplicate() {
        requireGame();
        QuarantineStore store = new QuarantineStore();
        QuarantineStore.Entry entry = store.quarantineSystem(
                Identifier.parse("testmod:sky"), new ItemStack(Items.STONE, 5), "test");
        Inventory inventory = new Inventory(null, new EntityEquipment());

        assertEquals(5, store.giveTo(inventory, entry.id(), item -> true));
        assertEquals(0, store.giveTo(inventory, entry.id(), item -> true));
        assertEquals(5, inventory.getItem(0).getCount());
    }

    private static void requireGame() {
        Assumptions.assumeTrue(gameReady, "需要 neoForge unitTest 环境；普通 JUnit 无法初始化物品注册表");
    }

    private static QuarantineStore parseStore(JsonArray entries) {
        JsonObject root = new JsonObject();
        root.add("entries", entries);
        return QuarantineStore.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow();
    }

    private static JsonObject entryJson(String id, String player, String dimension, JsonArray stacks) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", id);
        entry.addProperty("player", player);
        entry.addProperty("source_dimension", dimension);
        entry.addProperty("created_at", 1L);
        entry.addProperty("reason", "test");
        entry.add("stacks", stacks);
        return entry;
    }

    private static JsonArray stoneStacks(int count) {
        JsonArray stacks = new JsonArray();
        stacks.add(ItemStack.CODEC.encodeStart(JsonOps.INSTANCE, new ItemStack(Items.STONE, count)).getOrThrow());
        return stacks;
    }

    private static Inventory fullInventory() {
        Inventory inventory = new Inventory(null, new EntityEquipment());
        for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
            inventory.setItem(slot, new ItemStack(Items.DIRT, 64));
        }
        return inventory;
    }

    private static void bindMaxStackSize(Item item) {
        item.builtInRegistryHolder().bindComponents(
                DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build()
        );
    }
}
