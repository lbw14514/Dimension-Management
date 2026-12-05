package com.wuyulbw.dimensionmanagement.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldgenOverridesTest {
    @TempDir
    Path tempDir;

    @Test
    void roundTripsStructureToggles() throws IOException {
        Path file = this.tempDir.resolve(WorldgenOverrides.FILE_NAME);
        Map<Identifier, Boolean> toggles = new LinkedHashMap<>();
        toggles.put(Identifier.parse("minecraft:overworld"), false);
        toggles.put(Identifier.parse("dimensionmanagement:sky_test"), true);

        WorldgenOverrides.write(file, toggles);

        assertEquals(toggles, WorldgenOverrides.read(file));
    }

    @Test
    void missingFileReadsAsEmpty() {
        assertTrue(WorldgenOverrides.read(this.tempDir.resolve("missing.json")).isEmpty());
    }

    @Test
    void malformedFileFallsBackToEmpty() throws IOException {
        Path file = this.tempDir.resolve(WorldgenOverrides.FILE_NAME);
        Files.writeString(file, "{oops", StandardCharsets.UTF_8);

        assertTrue(WorldgenOverrides.read(file).isEmpty());
    }
}
