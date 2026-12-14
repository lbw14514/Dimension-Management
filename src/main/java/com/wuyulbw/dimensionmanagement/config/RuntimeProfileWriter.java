package com.wuyulbw.dimensionmanagement.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class RuntimeProfileWriter {
    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeProfileWriter.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private RuntimeProfileWriter() {
    }

    public static Path export(
            Path configDir,
            DimensionConfigLoader.LoadResult legacy,
            MinecraftServer server
    ) throws IOException {
        Path profile = ConfigPaths.runtimeProfileFile(configDir).toAbsolutePath().normalize();
        ServerEnvironment environment = ServerEnvironment.capture(server);
        JsonObject root = new JsonObject();
        root.addProperty("schema_version", RuntimeProfileLoader.SCHEMA_VERSION);
        root.addProperty("generated_by", "dimensionmanagement");
        root.addProperty("generated_at", Instant.now().toString());
        root.add("server", environment.toJson());

        JsonObject playerScan = new JsonObject();
        playerScan.addProperty("exempt_permission_level", 0);
        root.add("player_scan", playerScan);

        JsonObject defaults = new JsonObject();
        defaults.add("content", readLegacyDefaults(configDir));
        root.add("defaults", defaults);

        Map<Identifier, Boolean> legacyStructures = readLegacyStructures(configDir, server);
        Map<String, JsonObject> entries = new TreeMap<>();
        for (DimensionConfig config : legacy.dimensions().values()) {
            entries.put(
                    config.id().toString(),
                    legacyDimension(config, legacyStructures.getOrDefault(config.id(), config.structures()))
            );
        }
        for (ServerEnvironment.ExistingDimension existing : environment.existingDimensions()) {
            Identifier id = Identifier.tryParse(existing.id());
            if (id == null) {
                continue;
            }
            entries.computeIfAbsent(
                    existing.id(),
                    key -> existingDimension(id, legacyStructures.getOrDefault(id, true))
            );
        }
        for (Map.Entry<Identifier, Boolean> entry : legacyStructures.entrySet()) {
            entries.computeIfAbsent(
                    entry.getKey().toString(),
                    key -> existingDimension(entry.getKey(), entry.getValue())
            );
        }

        JsonArray dimensions = new JsonArray();
        entries.values().forEach(dimensions::add);
        root.add("dimensions", dimensions);

        writeProfile(profile, root);
        return profile;
    }

    private static JsonObject legacyDimension(DimensionConfig config, boolean structures) {
        JsonObject dimension = new JsonObject();
        dimension.addProperty("id", config.id().toString());
        dimension.addProperty("enabled", config.enabled());
        dimension.addProperty("source", config.source());
        dimension.addProperty("override", config.override());
        dimension.addProperty("structures", structures);
        if (config.worldPreset() != null && !config.worldPreset().isBlank()) {
            dimension.addProperty("world_preset", config.worldPreset());
        }
        dimension.add("dimension_type", config.dimensionType().deepCopy());
        dimension.add("generator", config.generator().deepCopy());
        if (config.seed() == null) {
            dimension.add("seed", JsonNull.INSTANCE);
        } else {
            dimension.addProperty("seed", config.seed());
        }
        dimension.add("rules", config.rules().deepCopy());
        dimension.add("content", ContentPolicyJson.write(config.content()));
        dimension.add("state", StatePolicyJson.write(config.state()));
        dimension.add("isolation", config.isolation().deepCopy());
        dimension.add("travel", config.travel().deepCopy());
        return dimension;
    }

    private static JsonObject existingDimension(Identifier id, boolean structures) {
        JsonObject dimension = new JsonObject();
        dimension.addProperty("id", id.toString());
        dimension.addProperty("enabled", true);
        dimension.addProperty("source", "existing");
        dimension.addProperty("override", false);
        dimension.addProperty("structures", structures);
        dimension.add("dimension_type", new JsonObject());
        dimension.add("generator", new JsonObject());
        dimension.add("seed", JsonNull.INSTANCE);
        dimension.add("rules", new JsonObject());
        dimension.add("content", ContentPolicyJson.write(ContentPolicy.allowAll()));
        dimension.add("state", new JsonObject());
        dimension.add("isolation", new JsonObject());
        dimension.add("travel", new JsonObject());
        return dimension;
    }

    public static void refreshServer(Path profileFile, MinecraftServer server) throws IOException {
        Path normalized = profileFile.toAbsolutePath().normalize();
        JsonObject root = readProfile(normalized);
        root.add("server", ServerEnvironment.capture(server).toJson());
        root.addProperty("generated_at", Instant.now().toString());
        writeProfile(normalized, root);
    }

    private static JsonObject readProfile(Path file) throws IOException {
        JsonElement element;
        try {
            element = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (JsonParseException exception) {
            // 损坏的 JSON 必须走可恢复路径，不能让服务器启动直接抛 Runtime
            throw new IOException("运行时配置 JSON 解析失败: " + exception.getMessage(), exception);
        }
        if (!element.isJsonObject()) {
            throw new IOException("根节点必须是 JSON 对象");
        }
        return element.getAsJsonObject();
    }

    private static void writeProfile(Path file, JsonObject root) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.writeString(temp, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static JsonObject readLegacyDefaults(Path configDir) {
        Path file = ConfigPaths.defaultsFile(configDir);
        if (!Files.isRegularFile(file)) {
            return ContentPolicyJson.write(ContentPolicy.denyAll());
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (root.isJsonObject()) {
                JsonElement content = root.getAsJsonObject().get("content");
                if (content != null && content.isJsonObject()) {
                    return content.getAsJsonObject().deepCopy();
                }
            }
        } catch (Exception exception) {
            LOGGER.warn("读取旧默认内容策略失败 {}: {}", file, exception.getMessage());
        }
        return ContentPolicyJson.write(ContentPolicy.denyAll());
    }

    private static Map<Identifier, Boolean> readLegacyStructures(Path configDir, MinecraftServer server) {
        Map<Identifier, Boolean> structures = new LinkedHashMap<>();
        Path worldFile = server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("worldgen.json");
        Path globalFile = configDir.resolve("worldgen.json");
        if (Files.isRegularFile(worldFile)) {
            readWorldgen(worldFile, structures);
        } else if (Files.isRegularFile(globalFile)) {
            readWorldgen(globalFile, structures);
        }
        return structures;
    }

    private static void readWorldgen(Path file, Map<Identifier, Boolean> structures) {
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                return;
            }
            JsonElement dimensions = root.getAsJsonObject().get("dimensions");
            if (dimensions == null || !dimensions.isJsonObject()) {
                return;
            }
            for (Map.Entry<String, JsonElement> entry : dimensions.getAsJsonObject().entrySet()) {
                Identifier id = Identifier.tryParse(entry.getKey());
                if (id == null || !entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonElement structuresElement = entry.getValue().getAsJsonObject().get("structures");
                if (structuresElement != null
                        && structuresElement.isJsonPrimitive()
                        && structuresElement.getAsJsonPrimitive().isBoolean()) {
                    structures.put(id, structuresElement.getAsBoolean());
                }
            }
        } catch (Exception exception) {
            LOGGER.warn("读取旧 worldgen.json 失败 {}: {}", file, exception.getMessage());
        }
    }
}
