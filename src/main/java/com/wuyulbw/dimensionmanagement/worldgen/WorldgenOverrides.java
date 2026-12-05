package com.wuyulbw.dimensionmanagement.worldgen;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wuyulbw.dimensionmanagement.config.ConfigPaths;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WorldgenOverrides {
    public static final String FILE_NAME = "worldgen.json";
    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Logger LOGGER = LoggerFactory.getLogger(WorldgenOverrides.class);

    private WorldgenOverrides() {
    }

    public static Path globalFile() {
        return ConfigPaths.defaultConfigDir().resolve(FILE_NAME);
    }

    public static Path worldFile(Path worldDir) {
        return worldDir.resolve("dimension-management").resolve(FILE_NAME);
    }

    public static Map<Identifier, Boolean> read(Path file) {
        if (!Files.isRegularFile(file)) {
            return new LinkedHashMap<>();
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                LOGGER.warn("世界生成配置 {} 根节点不是 JSON 对象，按默认值处理", file);
                return new LinkedHashMap<>();
            }
            JsonElement dimensions = root.getAsJsonObject().get("dimensions");
            if (dimensions == null) {
                return new LinkedHashMap<>();
            }
            if (!dimensions.isJsonObject()) {
                LOGGER.warn("世界生成配置 {} 的 dimensions 不是 JSON 对象，按默认值处理", file);
                return new LinkedHashMap<>();
            }
            Map<Identifier, Boolean> toggles = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : dimensions.getAsJsonObject().entrySet()) {
                Identifier id = Identifier.tryParse(entry.getKey());
                if (id == null) {
                    LOGGER.warn("世界生成配置 {} 含非法维度 ID {}", file, entry.getKey());
                    continue;
                }
                Boolean structures = readStructures(entry.getValue());
                if (structures == null) {
                    LOGGER.warn("世界生成配置 {} 的维度 {} 缺少布尔字段 structures", file, entry.getKey());
                    continue;
                }
                toggles.put(id, structures);
            }
            return toggles;
        } catch (Exception exception) {
            // 配置坏了时按默认生成结构，不要静默关闭维度结构
            LOGGER.warn("无法读取世界生成配置 {}，按默认值处理: {}", file, exception.getMessage());
            return new LinkedHashMap<>();
        }
    }

    public static void write(Path file, Map<Identifier, Boolean> toggles) throws IOException {
        JsonObject dimensions = new JsonObject();
        for (Map.Entry<Identifier, Boolean> entry : toggles.entrySet()) {
            JsonObject value = new JsonObject();
            value.addProperty("structures", entry.getValue());
            dimensions.add(entry.getKey().toString(), value);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schema_version", SCHEMA_VERSION);
        root.add("dimensions", dimensions);

        Path target = file.toAbsolutePath().normalize();
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path tmp = Files.createTempFile(parent, target.getFileName().toString(), ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            moveAtomic(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static Boolean readStructures(JsonElement element) {
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
            return element.getAsBoolean();
        }
        if (!element.isJsonObject()) {
            return null;
        }
        JsonElement structures = element.getAsJsonObject().get("structures");
        if (structures == null || !structures.isJsonPrimitive() || !structures.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return structures.getAsBoolean();
    }

    private static void moveAtomic(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
