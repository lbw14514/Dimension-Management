package com.wuyulbw.dimensionmanagement.datapack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import com.wuyulbw.dimensionmanagement.config.ContentPolicy;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatapackGeneratorTest {
    private static final String PACK_DIR = "datapacks/dimensionmanagement";

    // 真实 codec 需要 FML 启动后才能初始化注册表，普通 JUnit 环境用这个替身只验证编排逻辑
    private static final DatapackGenerator.Validator TEST_VALIDATOR = (kind, json, registries) -> {
        if ("dimension_type".equals(kind)) {
            String[] required = {
                    "has_skylight",
                    "has_ceiling",
                    "has_ender_dragon_fight",
                    "coordinate_scale",
                    "min_y",
                    "height",
                    "logical_height",
                    "infiniburn",
                    "ambient_light",
                    "monster_spawn_light_level",
                    "monster_spawn_block_light_limit"
            };
            for (String key : required) {
                if (!json.has(key)) {
                    return "缺少 " + key;
                }
            }
            return null;
        }
        if ("generator".equals(kind) && json.has("type")
                && "minecraft:noise".equals(json.get("type").getAsString())) {
            if (!json.has("settings")) {
                return "缺少 settings";
            }
            if (!json.has("biome_source")) {
                return "缺少 biome_source";
            }
        }
        return null;
    };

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

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.generated());

        Path dimensionFile = world.resolve(
                PACK_DIR + "/data/dimensionmanagement/dimension/sky.json");
        assertTrue(Files.exists(dimensionFile));
        JsonObject dimension = JsonParser.parseString(
                Files.readString(dimensionFile, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("minecraft:overworld", dimension.get("type").getAsString());
        assertEquals(123L, dimension.get("neoforge:seed_override").getAsLong());

        Path packMeta = world.resolve(PACK_DIR + "/pack.mcmeta");
        assertTrue(Files.exists(packMeta));
        JsonObject meta = JsonParser.parseString(
                Files.readString(packMeta, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(meta.getAsJsonObject("pack").has("min_format"));

        List<String> manifest = readManifest(world);
        assertTrue(manifest.contains("data/dimensionmanagement/dimension/sky.json"));
    }

    @Test
    void writesRawDimensionTypeAndReferencesIt() throws Exception {
        Path world = tempDir.resolve("world");
        JsonObject dimensionType = new JsonObject();
        dimensionType.addProperty("mode", "raw");
        dimensionType.add("raw", rawType());

        DimensionConfig config = config(
                "dimensionmanagement:sky",
                dimensionType,
                noiseGenerator(),
                null
        );

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
        assertFalse(result.hasErrors(), result.errors().toString());

        Path typeFile = world.resolve(
                PACK_DIR + "/data/dimensionmanagement/dimension_type/sky.json");
        assertTrue(Files.exists(typeFile));

        Path dimensionFile = world.resolve(
                PACK_DIR + "/data/dimensionmanagement/dimension/sky.json");
        JsonObject dimension = JsonParser.parseString(
                Files.readString(dimensionFile, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("dimensionmanagement:sky", dimension.get("type").getAsString());

        List<String> manifest = readManifest(world);
        assertTrue(manifest.contains("data/dimensionmanagement/dimension/sky.json"));
        assertTrue(manifest.contains("data/dimensionmanagement/dimension_type/sky.json"));
    }

    @Test
    void failsWhenRawDimensionTypeIsIncomplete() throws Exception {
        Path world = tempDir.resolve("world");
        JsonObject raw = new JsonObject();
        raw.addProperty("has_skylight", true);
        JsonObject dimensionType = new JsonObject();
        dimensionType.addProperty("mode", "raw");
        dimensionType.add("raw", raw);

        DimensionConfig config = config(
                "dimensionmanagement:sky",
                dimensionType,
                noiseGenerator(),
                null
        );

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
        assertTrue(result.hasErrors());
        assertEquals(0, result.generated());
        assertFalse(Files.exists(world.resolve(PACK_DIR)));
    }

    @Test
    void failsWhenGeneratorMissesSettingsAndBiomeSource() throws Exception {
        Path world = tempDir.resolve("world");
        JsonObject generator = new JsonObject();
        generator.addProperty("type", "minecraft:noise");
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                generator,
                null
        );

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
        assertTrue(result.hasErrors());
        assertEquals(0, result.generated());
        assertFalse(Files.exists(world.resolve(PACK_DIR + "/data/dimensionmanagement/dimension/sky.json")));
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("generator")));
    }

    @Test
    void failsWhenDimensionExistsAndOverrideIsFalse() throws Exception {
        Path world = tempDir.resolve("world");
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                noiseGenerator(),
                null,
                false
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(
                world,
                List.of(config),
                registries(Set.of(Identifier.parse("dimensionmanagement:sky"))),
                TEST_VALIDATOR
        );
        assertTrue(result.hasErrors());
        assertEquals(0, result.generated());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("override=false")));
        assertFalse(Files.exists(world.resolve(PACK_DIR + "/data/dimensionmanagement/dimension/sky.json")));
    }

    @Test
    void allowsExistingDimensionWhenOverrideIsTrue() throws Exception {
        Path world = tempDir.resolve("world");
        DimensionConfig config = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                noiseGenerator(),
                null,
                true
        );

        DatapackGenerator.GenerationResult result = DatapackGenerator.generate(
                world,
                List.of(config),
                registries(Set.of(Identifier.parse("dimensionmanagement:sky"))),
                TEST_VALIDATOR
        );
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(1, result.generated());
    }

    @Test
    void manifestRemovesOnlyStaleGeneratedFiles() throws Exception {
        Path world = tempDir.resolve("world");
        DimensionConfig sky = config(
                "dimensionmanagement:sky",
                existingType("minecraft:overworld"),
                noiseGenerator(),
                null
        );
        DimensionConfig cave = config(
                "dimensionmanagement:cave",
                existingType("minecraft:overworld"),
                noiseGenerator(),
                null
        );

        DatapackGenerator.GenerationResult first =
                DatapackGenerator.generate(world, List.of(sky, cave), registries(Set.of()), TEST_VALIDATOR);
        assertFalse(first.hasErrors(), first.errors().toString());
        assertEquals(2, first.generated());

        Path packDir = world.resolve(PACK_DIR);
        Path userFile = packDir.resolve("user-note.txt");
        Files.writeString(userFile, "keep me", StandardCharsets.UTF_8);

        DatapackGenerator.GenerationResult second =
                DatapackGenerator.generate(world, List.of(sky), registries(Set.of()), TEST_VALIDATOR);
        assertFalse(second.hasErrors(), second.errors().toString());

        assertTrue(Files.exists(packDir.resolve("data/dimensionmanagement/dimension/sky.json")));
        assertFalse(Files.exists(packDir.resolve("data/dimensionmanagement/dimension/cave.json")));
        assertTrue(Files.exists(userFile));

        List<String> manifest = readManifest(world);
        assertEquals(List.of("data/dimensionmanagement/dimension/sky.json"), manifest);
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
        assertFalse(Files.exists(world.resolve(PACK_DIR)));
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

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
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

        DatapackGenerator.GenerationResult result =
                DatapackGenerator.generate(world, List.of(config), registries(Set.of()), TEST_VALIDATOR);
        assertFalse(result.hasErrors(), result.errors().toString());
        assertEquals(0, result.generated());
        assertFalse(Files.exists(world.resolve(
                PACK_DIR + "/data/dimensionmanagement/dimension/sky.json")));
    }

    private static List<String> readManifest(Path world) throws Exception {
        Path manifest = world.resolve(PACK_DIR + "/" + DatapackGenerator.MANIFEST_NAME);
        JsonObject root = JsonParser.parseString(
                Files.readString(manifest, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray files = root.getAsJsonArray("files");
        List<String> result = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            result.add(files.get(i).getAsString());
        }
        return result;
    }

    private static HolderLookup.Provider registries(Set<Identifier> levelStems) {
        List<HolderLookup.RegistryLookup<?>> lookups = List.of(
                lookup(Registries.DIMENSION_TYPE, Set.of(Identifier.withDefaultNamespace("overworld"))),
                lookup(Registries.LEVEL_STEM, levelStems)
        );
        return HolderLookup.Provider.create(lookups.stream());
    }

    private static <T> HolderLookup.RegistryLookup<T> lookup(
            ResourceKey<? extends Registry<T>> registryKey,
            Set<Identifier> ids
    ) {
        Set<ResourceKey<T>> keys = ids.stream()
                .map(id -> ResourceKey.create(registryKey, id))
                .collect(Collectors.toUnmodifiableSet());
        return new HolderLookup.RegistryLookup<T>() {
            @Override
            public ResourceKey<? extends Registry<? extends T>> key() {
                return registryKey;
            }

            @Override
            public Lifecycle registryLifecycle() {
                return Lifecycle.stable();
            }

            @Override
            public Optional<Holder.Reference<T>> get(ResourceKey<T> id) {
                return keys.contains(id) ? Optional.of(Holder.Reference.createStandAlone(this, id)) : Optional.empty();
            }

            @Override
            public Optional<HolderSet.Named<T>> get(TagKey<T> id) {
                return Optional.empty();
            }

            @Override
            public Stream<Holder.Reference<T>> listElements() {
                return keys.stream().map(key -> Holder.Reference.createStandAlone(this, key));
            }

            @Override
            public Stream<HolderSet.Named<T>> listTags() {
                return Stream.empty();
            }
        };
    }

    private static DimensionConfig config(
            String id,
            JsonObject dimensionType,
            JsonObject generator,
            String seed
    ) {
        return config(id, dimensionType, generator, seed, false);
    }

    private static DimensionConfig config(
            String id,
            JsonObject dimensionType,
            JsonObject generator,
            String seed,
            boolean override
    ) {
        return new DimensionConfig(
                Identifier.parse(id),
                true,
                "managed",
                override,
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

    private static JsonObject rawType() {
        JsonObject type = new JsonObject();
        type.addProperty("has_skylight", true);
        type.addProperty("has_ceiling", false);
        type.addProperty("has_ender_dragon_fight", false);
        type.addProperty("coordinate_scale", 1.0);
        type.addProperty("min_y", 0);
        type.addProperty("height", 256);
        type.addProperty("logical_height", 256);
        type.addProperty("infiniburn", "#minecraft:infiniburn_overworld");
        type.addProperty("ambient_light", 0.0);
        type.addProperty("monster_spawn_light_level", 0);
        type.addProperty("monster_spawn_block_light_limit", 0);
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
