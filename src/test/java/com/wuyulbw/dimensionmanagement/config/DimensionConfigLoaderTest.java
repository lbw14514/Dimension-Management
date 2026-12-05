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

class DimensionConfigLoaderTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsDimensionAndAppliesContentPolicy() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                {
                  "schema_version": 1,
                  "id": "testmod:sky",
                  "enabled": true,
                  "source": "managed",
                  "content": {
                    "default": "deny",
                    "unknown": "deny_and_log",
                    "mods": { "testmod": "allow" },
                    "blocks": {
                      "allow": [],
                      "deny": [ "testmod:bad_block" ]
                    }
                  }
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.dimensions().size());

        DimensionConfig config = result.dimensions().get(Identifier.parse("testmod:sky"));
        assertNotNull(config);
        assertEquals(ContentPolicy.Rule.DENY,
                config.content().decide(Identifier.parse("testmod:bad_block"), "blocks"));
        assertEquals(ContentPolicy.Rule.ALLOW,
                config.content().decide(Identifier.parse("testmod:good_block"), "blocks"));
        assertEquals(ContentPolicy.Rule.DENY,
                config.content().decide(Identifier.parse("othermod:thing"), "blocks"));
    }

    @Test
    void rejectsFileNameAndIdMismatch() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("wrong.json"), """
                {
                  "id": "testmod:sky"
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertTrue(result.hasErrors());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("文件路径")));
    }

    @Test
    void missingContentFallsBackToDenyDefaults() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                {
                  "id": "testmod:sky"
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertFalse(result.hasErrors(), result.errors().toString());
        DimensionConfig config = result.dimensions().get(Identifier.parse("testmod:sky"));
        assertNotNull(config);
        assertEquals(ContentPolicy.Rule.DENY,
                config.content().decide(Identifier.parse("testmod:good_block"), "blocks"));
    }

    @Test
    void reportsNonObjectContent() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                {
                  "id": "testmod:sky",
                  "content": []
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("content 必须是 JSON 对象")));
    }

    @Test
    void reportsNonObjectModsAndCategory() throws Exception {
        Path dimensionDir = tempDir.resolve("dimensions/testmod");
        Files.createDirectories(dimensionDir);
        Files.writeString(dimensionDir.resolve("sky.json"), """
                {
                  "id": "testmod:sky",
                  "content": {
                    "mods": [],
                    "blocks": "deny"
                  }
                }
                """, StandardCharsets.UTF_8);

        DimensionConfigLoader.LoadResult result = new DimensionConfigLoader(tempDir).load();
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("content.mods 必须是 JSON 对象")));
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("content.blocks 必须是 JSON 对象")));
    }
}
