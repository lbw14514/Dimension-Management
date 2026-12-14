package com.wuyulbw.dimensionmanagement.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeProfileLoaderTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsDimensionsAndStructureToggles() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                {
                  "schema_version": 2,
                  "server": { "minecraft_version": "test" },
                  "defaults": { "content": { "default": "deny" } },
                  "dimensions": [
                    {
                      "id": "testmod:sky",
                      "enabled": true,
                      "source": "managed",
                      "override": false,
                      "structures": false,
                      "world_preset": "minecraft:normal",
                      "dimension_type": { "mode": "existing", "id": "minecraft:overworld" },
                      "generator": {
                        "type": "minecraft:noise",
                        "settings": "minecraft:overworld",
                        "biome_source": { "type": "minecraft:multi_noise", "preset": "minecraft:overworld" }
                      },
                      "seed": "123",
                      "rules": {},
                      "content": {
                        "default": "deny",
                        "unknown": "deny_and_log",
                        "mods": { "testmod": "allow" },
                        "blocks": { "allow": [], "deny": [ "testmod:bad_block" ] }
                      },
                      "isolation": {},
                      "travel": {}
                    },
                    {
                      "id": "minecraft:overworld",
                      "source": "existing",
                      "structures": true
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(2, result.dimensions().size());

        DimensionConfig sky = result.dimensions().get(Identifier.parse("testmod:sky"));
        assertNotNull(sky);
        assertFalse(sky.structures());
        assertEquals("minecraft:normal", sky.worldPreset());
        assertEquals("123", sky.seed());
        assertEquals("managed", sky.source());
        assertEquals(ContentPolicy.Rule.DENY,
                sky.content().decide(Identifier.parse("testmod:bad_block"), "blocks"));
        assertEquals(ContentPolicy.Rule.ALLOW,
                sky.content().decide(Identifier.parse("testmod:good_block"), "blocks"));
        assertEquals(ContentPolicy.Rule.DENY,
                sky.content().decide(Identifier.parse("othermod:thing"), "blocks"));

        DimensionConfig overworld = result.dimensions().get(Identifier.parse("minecraft:overworld"));
        assertNotNull(overworld);
        assertTrue(overworld.structures());
        assertEquals("existing", overworld.source());
        assertEquals(ContentPolicy.Rule.ALLOW,
                overworld.content().decide(Identifier.parse("minecraft:stone"), "blocks"));
    }

    @Test
    void rejectsMissingSchemaVersion() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                { "dimensions": [] }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertTrue(result.errors().stream().anyMatch(error -> error.contains("schema_version")));
    }

    @Test
    void rejectsDuplicateAndInvalidIds() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                {
                  "schema_version": 2,
                  "dimensions": [
                    { "id": "testmod:sky" },
                    { "id": "testmod:sky" },
                    { "id": "Bad ID" }
                  ]
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertEquals(1, result.dimensions().size());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("重复维度")));
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("非法维度 ID")));
    }

    @Test
    void rejectsBadStructuresType() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                {
                  "schema_version": 2,
                  "dimensions": [
                    { "id": "testmod:sky", "structures": "no" }
                  ]
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertTrue(result.errors().stream().anyMatch(error -> error.contains("structures")));
        assertTrue(result.dimensions().get(Identifier.parse("testmod:sky")).structures());
    }

    @Test
    void readsPlayerScanExemptPermissionLevel() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                {
                  "schema_version": 2,
                  "dimensions": [],
                  "player_scan": { "exempt_permission_level": 2 }
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(2, result.scanExemptPermissionLevel());
    }

    @Test
    void rejectsOutOfRangeExemptPermissionLevel() throws Exception {
        Path profile = this.tempDir.resolve("runtime-dimensions.json");
        Files.writeString(profile, """
                {
                  "schema_version": 2,
                  "dimensions": [],
                  "player_scan": { "exempt_permission_level": 9 }
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(profile);

        assertTrue(result.errors().stream().anyMatch(error -> error.contains("exempt_permission_level")));
        assertEquals(0, result.scanExemptPermissionLevel());
    }

    @Test
    void missingFileReportsError() {
        DimensionConfigLoader.LoadResult result = RuntimeProfileLoader.load(
                this.tempDir.resolve("missing.json")
        );

        assertTrue(result.hasErrors());
        assertTrue(result.dimensions().isEmpty());
    }
}
