package com.wuyulbw.dimensionmanagement.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerStateCrashStoreTest {
    private static final Identifier OVERWORLD = Identifier.parse("minecraft:overworld");
    private static final Identifier NETHER = Identifier.parse("minecraft:the_nether");
    private static boolean gameReady;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void bootstrap() {
        try {
            Bootstrap.bootStrap();
            gameReady = true;
        } catch (Throwable ignored) {
            gameReady = false;
        }
    }

    @Test
    void roundTripsInventoryVitalsAndEnderChest() {
        Assumptions.assumeTrue(gameReady, "requires FML bootstrap");
        Path file = this.tempDir.resolve("player.nbt");
        PlayerStateCrashStore.Snapshot snapshot = snapshot(20.0F, 18, 100);

        PlayerStateCrashStore.writeSnapshot(file, OVERWORLD, snapshot);

        PlayerStateCrashStore.Snapshot read = PlayerStateCrashStore.readFile(file, OVERWORLD);
        assertNotNull(read);
        assertEquals(2, read.inventory().size());
        assertNotNull(read.vitals());
        assertEquals(20.0F, read.vitals().health());
        assertEquals(18, read.vitals().food());
        assertEquals(100, read.vitals().totalXp());
        assertEquals(1, read.enderChest().size());
        assertNull(PlayerStateCrashStore.readFile(file, NETHER));
    }

    @Test
    void keepsOtherDimensionsWhenSavingAnother() {
        Assumptions.assumeTrue(gameReady, "requires FML bootstrap");
        Path file = this.tempDir.resolve("player.nbt");
        PlayerStateCrashStore.writeSnapshot(file, OVERWORLD, snapshot(20.0F, 18, 100));
        PlayerStateCrashStore.writeSnapshot(file, NETHER, snapshot(10.0F, 12, 30));

        assertEquals(20.0F, PlayerStateCrashStore.readFile(file, OVERWORLD).vitals().health());
        assertEquals(10.0F, PlayerStateCrashStore.readFile(file, NETHER).vitals().health());
    }

    @Test
    void writesDimensionMarkersWithoutGameBootstrap() {
        Path file = this.tempDir.resolve("player.nbt");
        CompoundTag overworld = new CompoundTag();
        overworld.putString("marker", "overworld");
        CompoundTag nether = new CompoundTag();
        nether.putString("marker", "nether");

        PlayerStateCrashStore.writeFile(file, OVERWORLD, overworld);
        PlayerStateCrashStore.writeFile(file, NETHER, nether);

        assertNotNull(PlayerStateCrashStore.readFile(file, OVERWORLD));
        assertNotNull(PlayerStateCrashStore.readFile(file, NETHER));
    }

    @Test
    void missingFileReturnsNull() {
        assertNull(PlayerStateCrashStore.readFile(this.tempDir.resolve("missing.nbt"), OVERWORLD));
    }

    @Test
    void corruptFileReturnsNull() throws IOException {
        Path file = this.tempDir.resolve("corrupt.nbt");
        Files.writeString(file, "not nbt", StandardCharsets.UTF_8);

        assertNull(PlayerStateCrashStore.readFile(file, OVERWORLD));
    }

    private static PlayerStateCrashStore.Snapshot snapshot(float health, int food, int totalXp) {
        return new PlayerStateCrashStore.Snapshot(
                List.of(ItemStack.EMPTY, ItemStack.EMPTY),
                new PlayerVitalsCodecs.PlayerVitals(health, food, 2.0F, 5, 0.5F, totalXp, List.of()),
                List.of(ItemStack.EMPTY)
        );
    }
}
