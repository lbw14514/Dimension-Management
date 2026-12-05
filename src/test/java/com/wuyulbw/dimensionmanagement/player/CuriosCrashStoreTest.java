package com.wuyulbw.dimensionmanagement.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CuriosCrashStoreTest {
    private static final Identifier OVERWORLD = Identifier.parse("minecraft:overworld");
    private static final Identifier NETHER = Identifier.parse("minecraft:the_nether");

    @TempDir
    Path tempDir;

    @Test
    void roundTripsInventoryPerDimension() {
        Path file = this.tempDir.resolve("player.nbt");
        ListTag inventory = inventory();

        CuriosCrashStore.writeFile(file, OVERWORLD, inventory);

        ListTag read = CuriosCrashStore.readFile(file, OVERWORLD);
        assertNotNull(read);
        assertEquals(inventory, read);
        assertNull(CuriosCrashStore.readFile(file, NETHER));
    }

    @Test
    void keepsExistingDimensionsWhenSavingAnother() {
        Path file = this.tempDir.resolve("player.nbt");
        ListTag overworld = inventory();
        ListTag nether = new ListTag();

        CuriosCrashStore.writeFile(file, OVERWORLD, overworld);
        CuriosCrashStore.writeFile(file, NETHER, nether);

        assertEquals(overworld, CuriosCrashStore.readFile(file, OVERWORLD));
        assertEquals(nether, CuriosCrashStore.readFile(file, NETHER));
    }

    @Test
    void missingFileReturnsNull() {
        assertNull(CuriosCrashStore.readFile(this.tempDir.resolve("missing.nbt"), OVERWORLD));
    }

    @Test
    void corruptFileReturnsNull() throws IOException {
        Path file = this.tempDir.resolve("corrupt.nbt");
        Files.writeString(file, "not nbt", StandardCharsets.UTF_8);

        assertNull(CuriosCrashStore.readFile(file, OVERWORLD));
    }

    private static ListTag inventory() {
        CompoundTag item = new CompoundTag();
        item.putInt("Slot", 0);
        item.putString("id", "minecraft:stone");
        item.putInt("count", 3);

        ListTag items = new ListTag();
        items.add(item);

        CompoundTag stacks = new CompoundTag();
        stacks.putInt("Size", 1);
        stacks.put("Items", items);

        CompoundTag entry = new CompoundTag();
        entry.putString("Identifier", "ring");
        entry.put("Stacks", stacks);

        ListTag inventory = new ListTag();
        inventory.add(entry);
        return inventory;
    }
}
