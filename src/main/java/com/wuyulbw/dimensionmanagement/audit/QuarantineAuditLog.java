package com.wuyulbw.dimensionmanagement.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

public final class QuarantineAuditLog {
    private static final Gson GSON = new GsonBuilder().create();
    private static final int MAX_READ_BYTES = 256 * 1024;
    private static final long MAX_LOG_BYTES = 5L * 1024L * 1024L;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter
            .ofPattern("MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private QuarantineAuditLog() {
    }

    public static void log(
            MinecraftServer server,
            ServerPlayer actor,
            String action,
            QuarantineStore.Entry entry,
            String target,
            int moved,
            String message
    ) {
        log(
                server,
                actor.getName().getString(),
                actor.getUUID(),
                action,
                entry,
                target,
                moved,
                message
        );
    }

    public static void log(
            MinecraftServer server,
            String actorName,
            UUID actorId,
            String action,
            QuarantineStore.Entry entry,
            String target,
            int moved,
            String message
    ) {
        JsonObject line = new JsonObject();
        line.addProperty("time", Instant.now().toString());
        line.addProperty("action", action);
        line.addProperty("actor", actorId == null ? "" : actorId.toString());
        line.addProperty("actor_name", actorName == null ? "" : actorName);
        line.addProperty("entry", entry.id());
        line.addProperty("owner", entry.player().toString());
        line.addProperty("source_dimension", entry.sourceDimension().toString());
        line.addProperty("reason", entry.reason());
        line.addProperty("target", target == null ? "" : target);
        line.addProperty("moved", moved);
        line.addProperty("message", message == null ? "" : message);

        JsonArray items = new JsonArray();
        for (ItemStack stack : entry.stacks()) {
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", id.toString());
            item.addProperty("count", stack.getCount());
            items.add(item);
        }
        line.add("items", items);
        append(path(server), line);
    }

    public static void logAuto(MinecraftServer server, QuarantineStore.Entry entry) {
        log(
                server,
                "系统",
                QuarantineStore.SYSTEM_PLAYER,
                "auto_quarantine",
                entry,
                "",
                0,
                "自动进入暂存区: " + entry.reason()
        );
    }

    public static List<String> recent(MinecraftServer server, int limit) {
        return readRecent(path(server), limit);
    }

    static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("audit")
                .resolve("quarantine.log");
    }

    static void append(Path file, JsonObject line) {
        try {
            Files.createDirectories(file.toAbsolutePath().normalize().getParent());
            rotateIfNeeded(file);
            Files.writeString(
                    file,
                    GSON.toJson(line) + '\n',
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND,
                    StandardOpenOption.SYNC
            );
        } catch (IOException exception) {
            DimensionManagement.LOGGER.warn(
                    "暂存区审计日志写入失败 {}: {}",
                    file,
                    exception.getMessage()
            );
        }
    }

    private static void rotateIfNeeded(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) < MAX_LOG_BYTES) {
            return;
        }
        Path archive = file.resolveSibling(
                "quarantine-" + System.currentTimeMillis() + ".log"
        );
        Files.move(file, archive, StandardCopyOption.REPLACE_EXISTING);
        DimensionManagement.LOGGER.info("暂存区审计日志已归档到 {}", archive);
    }

    static List<String> readRecent(Path file, int limit) {
        if (!Files.isRegularFile(file) || limit <= 0) {
            return List.of();
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            int start = Math.max(0, bytes.length - MAX_READ_BYTES);
            if (start > 0) {
                while (start < bytes.length && bytes[start] != '\n') {
                    start++;
                }
                if (start < bytes.length) {
                    start++;
                }
            }
            String text = new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
            String[] lines = text.split("\n");
            List<String> result = new ArrayList<>();
            int from = Math.max(0, lines.length - limit);
            for (int index = from; index < lines.length; index++) {
                String line = lines[index].trim();
                if (line.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject json = JsonParser.parseString(line).getAsJsonObject();
                    result.add(summary(json));
                } catch (RuntimeException ignored) {
                    // 坏行跳过，不影响其它审计记录
                }
            }
            return result;
        } catch (IOException exception) {
            DimensionManagement.LOGGER.warn(
                    "暂存区审计日志读取失败 {}: {}",
                    file,
                    exception.getMessage()
            );
            return List.of();
        }
    }

    private static String summary(JsonObject json) {
        StringBuilder message = new StringBuilder();
        message.append(formatTime(str(json, "time")))
                .append(" | ")
                .append(str(json, "action"))
                .append(" | ")
                .append(str(json, "actor_name"))
                .append(" -> ")
                .append(str(json, "target"))
                .append(" | ")
                .append(str(json, "entry"))
                .append(" | ");

        JsonElement itemsElement = json.get("items");
        if (itemsElement != null && itemsElement.isJsonArray()) {
            boolean first = true;
            for (JsonElement element : itemsElement.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                if (!first) {
                    message.append(", ");
                }
                message.append(str(item, "id")).append(" x").append(str(item, "count"));
                first = false;
            }
        }
        String custom = str(json, "message");
        if (!custom.isEmpty()) {
            message.append(" | ").append(custom);
        }
        return message.toString();
    }

    private static String formatTime(String text) {
        try {
            return TIME_FORMAT.format(Instant.parse(text));
        } catch (RuntimeException ignored) {
            return text;
        }
    }

    private static String str(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }
}
