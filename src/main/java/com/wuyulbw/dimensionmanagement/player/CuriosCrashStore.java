package com.wuyulbw.dimensionmanagement.player;

import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public final class CuriosCrashStore {
    private static final int VERSION = 1;
    private static final String VERSION_KEY = "version";
    private static final String DIMENSIONS = "dimensions";
    private static final String INVENTORY = "inventory";
    private static final String UPDATED_AT = "updated_at";

    private CuriosCrashStore() {
    }

    public static ListTag load(MinecraftServer server, UUID player, Identifier dimension) {
        return readFile(file(server, player), dimension);
    }

    public static void save(MinecraftServer server, UUID player, Identifier dimension, ListTag inventory) {
        writeFile(file(server, player), dimension, inventory);
    }

    public static Path file(MinecraftServer server, UUID player) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("curios")
                .resolve(player + ".nbt");
    }

    static ListTag readFile(Path file, Identifier dimension) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            CompoundTag dimensions = root.getCompoundOrEmpty(DIMENSIONS);
            CompoundTag entry = dimensions.getCompoundOrEmpty(dimension.toString());
            if (!entry.contains(INVENTORY)) {
                return null;
            }
            return entry.getListOrEmpty(INVENTORY).copy();
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn(
                    "Curios 崩溃恢复文件读取失败 {}: {}",
                    file,
                    exception.getMessage()
            );
            return null;
        }
    }

    static void writeFile(Path file, Identifier dimension, ListTag inventory) {
        Path target = file.toAbsolutePath().normalize();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            CompoundTag root = new CompoundTag();
            if (Files.isRegularFile(target)) {
                try {
                    root = NbtIo.readCompressed(target, NbtAccounter.unlimitedHeap());
                } catch (Exception exception) {
                    DimensionManagement.LOGGER.warn(
                            "Curios 崩溃恢复文件损坏，重建 {}: {}",
                            target,
                            exception.getMessage()
                    );
                }
            }

            CompoundTag dimensions = root.getCompoundOrEmpty(DIMENSIONS).copy();
            CompoundTag entry = new CompoundTag();
            entry.put(INVENTORY, inventory.copy());
            entry.putLong(UPDATED_AT, System.currentTimeMillis());
            dimensions.put(dimension.toString(), entry);
            root.put(DIMENSIONS, dimensions);
            root.putInt(VERSION_KEY, VERSION);

            NbtIo.writeCompressed(root, temp);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn(
                    "Curios 崩溃恢复文件写入失败 {}: {}",
                    target,
                    exception.getMessage()
            );
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (Exception ignored) {
            }
        }
    }
}
