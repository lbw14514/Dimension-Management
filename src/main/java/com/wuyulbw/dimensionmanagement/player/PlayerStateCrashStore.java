package com.wuyulbw.dimensionmanagement.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

public final class PlayerStateCrashStore {
    private static final int VERSION = 1;
    private static final String VERSION_KEY = "version";
    private static final String DIMENSIONS = "dimensions";
    private static final String INVENTORY = "inventory";
    private static final String VITALS = "vitals";
    private static final String ENDER_CHEST = "ender_chest";
    private static final String UPDATED_AT = "updated_at";
    private static final Codec<List<ItemStack>> STACKS_CODEC = ItemStack.OPTIONAL_CODEC.listOf();

    public record Snapshot(
            List<ItemStack> inventory,
            PlayerVitalsCodecs.PlayerVitals vitals,
            List<ItemStack> enderChest
    ) {
    }

    private PlayerStateCrashStore() {
    }

    public static Snapshot load(MinecraftServer server, UUID player, Identifier dimension) {
        return readFile(file(server, player), dimension);
    }

    public static List<ItemStack> loadInventory(MinecraftServer server, UUID player, Identifier dimension) {
        Snapshot snapshot = load(server, player, dimension);
        return snapshot == null ? null : snapshot.inventory();
    }

    public static PlayerVitalsCodecs.PlayerVitals loadVitals(
            MinecraftServer server,
            UUID player,
            Identifier dimension
    ) {
        Snapshot snapshot = load(server, player, dimension);
        return snapshot == null ? null : snapshot.vitals();
    }

    public static List<ItemStack> loadEnderChest(MinecraftServer server, UUID player, Identifier dimension) {
        Snapshot snapshot = load(server, player, dimension);
        return snapshot == null ? null : snapshot.enderChest();
    }

    public static void saveAll(
            MinecraftServer server,
            UUID player,
            Identifier dimension,
            List<ItemStack> inventory,
            PlayerVitalsCodecs.PlayerVitals vitals,
            List<ItemStack> enderChest
    ) {
        writeSnapshot(file(server, player), dimension, new Snapshot(inventory, vitals, enderChest));
    }

    static void writeSnapshot(Path file, Identifier dimension, Snapshot snapshot) {
        CompoundTag section = new CompoundTag();
        putStacks(section, INVENTORY, snapshot.inventory());
        putVitals(section, snapshot.vitals());
        putStacks(section, ENDER_CHEST, snapshot.enderChest());
        writeFile(file, dimension, section);
    }

    public static void saveInventory(
            MinecraftServer server,
            UUID player,
            Identifier dimension,
            List<ItemStack> inventory
    ) {
        CompoundTag section = new CompoundTag();
        putStacks(section, INVENTORY, inventory);
        writeFile(file(server, player), dimension, section);
    }

    public static void saveVitals(
            MinecraftServer server,
            UUID player,
            Identifier dimension,
            PlayerVitalsCodecs.PlayerVitals vitals
    ) {
        CompoundTag section = new CompoundTag();
        putVitals(section, vitals);
        writeFile(file(server, player), dimension, section);
    }

    public static void saveEnderChest(
            MinecraftServer server,
            UUID player,
            Identifier dimension,
            List<ItemStack> enderChest
    ) {
        CompoundTag section = new CompoundTag();
        putStacks(section, ENDER_CHEST, enderChest);
        writeFile(file(server, player), dimension, section);
    }

    public static Path file(MinecraftServer server, UUID player) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("player-state")
                .resolve(player + ".nbt");
    }

    static Snapshot readFile(Path file, Identifier dimension) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            CompoundTag dimensions = root.getCompoundOrEmpty(DIMENSIONS);
            if (!dimensions.contains(dimension.toString())) {
                return null;
            }
            CompoundTag entry = dimensions.getCompoundOrEmpty(dimension.toString());
            List<ItemStack> inventory = entry.contains(INVENTORY)
                    ? decodeStacks(entry.get(INVENTORY))
                    : null;
            PlayerVitalsCodecs.PlayerVitals vitals = entry.contains(VITALS)
                    ? decodeVitals(entry.get(VITALS))
                    : null;
            List<ItemStack> enderChest = entry.contains(ENDER_CHEST)
                    ? decodeStacks(entry.get(ENDER_CHEST))
                    : null;
            return new Snapshot(inventory, vitals, enderChest);
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn(
                    "玩家状态崩溃恢复文件读取失败 {}: {}",
                    file,
                    exception.getMessage()
            );
            return null;
        }
    }

    static void writeFile(Path file, Identifier dimension, CompoundTag section) {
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
                            "玩家状态崩溃恢复文件损坏，重建 {}: {}",
                            target,
                            exception.getMessage()
                    );
                }
            }

            CompoundTag dimensions = root.getCompoundOrEmpty(DIMENSIONS).copy();
            CompoundTag entry = dimensions.getCompoundOrEmpty(dimension.toString()).copy();
            for (String key : section.keySet()) {
                entry.put(key, section.get(key).copy());
            }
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
                    "玩家状态崩溃恢复文件写入失败 {}: {}",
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

    private static void putStacks(CompoundTag section, String key, List<ItemStack> stacks) {
        if (stacks == null) {
            return;
        }
        DataResult<Tag> encoded = STACKS_CODEC.encodeStart(NbtOps.INSTANCE, stacks);
        encoded.result().ifPresent(tag -> section.put(key, tag.copy()));
        encoded.error().ifPresent(error -> DimensionManagement.LOGGER.warn(
                "玩家状态 {} 编码失败: {}",
                key,
                error.message()
        ));
    }

    private static void putVitals(CompoundTag section, PlayerVitalsCodecs.PlayerVitals vitals) {
        if (vitals == null) {
            return;
        }
        DataResult<Tag> encoded = PlayerVitalsCodecs.VITALS_CODEC.encodeStart(NbtOps.INSTANCE, vitals);
        encoded.result().ifPresent(tag -> section.put(VITALS, tag.copy()));
        encoded.error().ifPresent(error -> DimensionManagement.LOGGER.warn(
                "玩家状态 vitals 编码失败: {}",
                error.message()
        ));
    }

    private static List<ItemStack> decodeStacks(Tag tag) {
        return STACKS_CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null);
    }

    private static PlayerVitalsCodecs.PlayerVitals decodeVitals(Tag tag) {
        return PlayerVitalsCodecs.VITALS_CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null);
    }
}
