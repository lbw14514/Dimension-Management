package com.wuyulbw.dimensionmanagement.datapack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatapackGeneratorTest {
    @TempDir
    Path tempDir;

    @Test
    void writesDimensionFileAndSeedOverride() throws Exception {
        Path world = tempDir.resolve("world");
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                noiseGenerator(),
                "123"
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(world, List.of(config));
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.generated());

        Path dimensionFile = world.resolve(
                "datapacks/dimensionmanagement/data/dimensionmanagement/dimension/sky.json");
        assertTrue(Files.exists(dimensionFile));
        JsonObject dimension = JsonParser.parseString(
                Files.readString(dimensionFile, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("minecraft:overworld", dimension.get("type").getAsString());
        assertEquals(123L, dimension.get("neoforge:seed_override").getAsLong());

        Path packMeta = world.resolve("datapacks/dimensionmanagement/pack.mcmeta");
        assertTrue(Files.exists(packMeta));
        JsonObject meta = JsonParser.parseString(
                Files.readString(packMeta, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(meta.getAsJsonObject("pack").has("min_format"));
    }

    @Test
    void writesRawDimensionTypeAndReferencesIt() throws Exception {
        Path world = tempDir.resolve("world");
        JsonObject rawType = new JsonObject();
        rawType.addProperty("has_skylight", true);
        rawType.addProperty("has_ceiling", false);

        JsonObject dimensionType = new JsonObject();
        dimensionType.addProperty("mode", "raw");
        dimensionType.add("raw", rawType);

        DimensionConfig config = config(
                "dimensionmanagement:sky",
                dimensionType,
                noiseGenerator(),
                null
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(world, List.of(config));
        assertFalse(result.hasErrors(), result.errors().toString());

        Path typeFile = world.resolve(
                "datapacks/dimensionmanagement/data/dimensionmanagement/dimension_type/sky.json");
        assertTrue(Files.exists(typeFile));

        Path dimensionFile = world.resolve(
                "datapacks/dimensionmanagement/data/dimensionmanagement/dimension/sky.json");
        JsonObject dimension = JsonParser.parseString(
                Files.readString(dimensionFile, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("dimensionmanagement:sky", dimension.get("type").getAsString());
    }

    @Test
    void mergesNestedOverrides() {
        JsonObject base = JsonParser.parseString("""
                {
                  "has_skylight": true,
                  "attributes": {
                    "minecraft:gameplay/water_evaporates": false,
                    "minecraft:visual/sky_color": "#000000"
                  }
                }
                """).getAsJsonObject();
        JsonObject overrides = JsonParser.parseString("""
                {
                  "has_skylight": false,
                  "attributes": {
                    "minecraft:visual/sky_color": "#78a7ff"
                  }
                }
                """).getAsJsonObject();

        JsonObject merged = DatapackGenerator.merge(base, overrides);

        assertFalse(merged.get("has_skylight").getAsBoolean());
        assertFalse(merged.getAsJsonObject("attributes")
                .get("minecraft:gameplay/water_evaporates").getAsBoolean());
        assertEquals("#78a7ff", merged.getAsJsonObject("attributes")
                .get("minecraft:visual/sky_color").getAsString());
    }

    @Test
    void presetNeedsServerRegistry() {
        Path world = tempDir.resolve("world");
        JsonObject dimensionType = new JsonObject();
        dimensionType.addProperty("preset", "minecraft:overworld");
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                dimensionType,
                noiseGenerator(),
                null
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(world, List.of(config));
        assertTrue(result.hasErrors());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("服务器注册表")));
    }

    @Test
    void reportsMissingGeneratorType() {
        Path world = tempDir.resolve("world");
        JsonObject generator = new JsonObject();
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                generator,
                null
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(world, List.of(config));
        assertTrue(result.hasErrors());
        assertEquals(0, result.generated());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("generator")));
    }

    @Test
    void skipsDisabledDimension() {
        Path world = tempDir.resolve("world");
        DimensionConfig config = new DimensionConfig(
                Identifier.parse("dimensionmanagement:sky"),
                false,
                "managed",
                false,
                existingType("minecraft:overworld"),
                noiseGenerator(),
                null,
                new JsonObject(),
                ContentPolicy.denyAll(),
                new JsonObject(),
                new JsonObject(),
                tempDir.resolve("sky.json")
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(world, List.of(config));
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(0, result.generated());
        assertFalse(Files.exists(world.resolve(
                "datapacks/dimensionmanagement/data/dimensionmanagement/dimension/sky.json")));
    }

    private static DimensionConfig config(
            String id,
            JsonObject dimensionType,
            JsonObject generator,
            String seed
    ) {
        return new DimensionConfig(
                Identifier.parse(id),
                true,
                "managed",
                false,
                dimensionType,
                generator,
                seed,
                new JsonObject(),
                ContentPolicy.denyAll(),
                new JsonObject(),
                new JsonObject(),
                Path.of("test.json")
        );
    }

    private static JsonObject existingType(String id) {
        JsonObject type = new JsonObject();
        type.addProperty("mode", "existing");
        type.addProperty("id", id);
        return type;
    }

    private static JsonObject noiseGenerator() {
        JsonObject generator = new JsonObject();
        generator.addProperty("type", "minecraft:noise");
        generator.addProperty("settings", "minecraft:overworld");
        JsonObject biomeSource = new JsonObject();
        biomeSource.addProperty("type", "minecraft:multi_noise");
        biomeSource.addProperty("preset", "minecraft:overworld");
        generator.add("biome_source", biomeSource);
        return generator;
    }
}
