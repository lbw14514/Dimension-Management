package com.wuyulbw.dimensionmanagement.quarantine;

import com.mojang.serialization.Codec;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.player.PlayerStateCrashStore;
import java.io.IOException;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

final class QuarantineJournal {
    private static final Codec<List<ItemStack>> STACKS_CODEC = ItemStack.OPTIONAL_CODEC.listOf();

    private QuarantineJournal() {
    }

    static boolean writeAuto(MinecraftServer server, QuarantineStore.Entry entry) {
        try {
            List<QuarantineStore.Entry> pending = new java.util.ArrayList<>();
            Path existing = autoFile(server);
            if (Files.isRegularFile(existing)) {
                try {
                    CompoundTag previous = NbtIo.readCompressed(existing, NbtAccounter.unlimitedHeap());
                    QuarantineStore.Entry.CODEC.listOf()
                            .parse(NbtOps.INSTANCE, previous.get("auto_entries"))
                            .result()
                            .ifPresent(pending::addAll);
                } catch (Exception ignored) {
                    // 旧自动日志坏了就重开，至少保住这次的条目
                }
            }
            pending.add(entry);
            CompoundTag root = new CompoundTag();
            root.putString("kind", "auto");
            root.put("auto_entries", QuarantineStore.Entry.CODEC.listOf()
                    .encodeStart(NbtOps.INSTANCE, pending)
                    .result()
                    .orElseThrow());
            root.putLong("created_at", System.currentTimeMillis());
            writeFile(existing, root);
            return true;
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暫存區自動入倉事務日誌寫入失敗: {}", exception.getMessage());
            return false;
        }
    }

    static boolean write(
            MinecraftServer server,
            QuarantineStore.Entry before,
            List<ItemStack> moved,
            List<ItemStack> after,
            ServerPlayer target
    ) {
        if (moved.isEmpty()) {
            return false;
        }
        try {
            CompoundTag root = new CompoundTag();
            root.put("before", encodeEntry(before));
            root.put("moved", encodeStacks(moved));
            root.put("after", encodeStacks(after));
            root.putString("target", target.getUUID().toString());
            root.putString("dimension", target.level().dimension().identifier().toString());
            root.putLong("created_at", System.currentTimeMillis());
            writeFile(file(server), root);
            return true;
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暂存区事务日志写入失败: {}", exception.getMessage());
            return false;
        }
    }

    static void clear(MinecraftServer server) {
        try {
            Files.deleteIfExists(file(server));
        } catch (IOException exception) {
            DimensionManagement.LOGGER.warn("暂存区事务日志删除失败: {}", exception.getMessage());
        }
    }

    static void clearAuto(MinecraftServer server) {
        try {
            Files.deleteIfExists(autoFile(server));
        } catch (IOException exception) {
            DimensionManagement.LOGGER.warn("暫存區自動入倉事務日誌刪除失敗: {}", exception.getMessage());
        }
    }

    static void reconcile(MinecraftServer server, QuarantineStore store) {
        reconcileAuto(server, store);
        Path file = file(server);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            QuarantineStore.Entry before = QuarantineStore.Entry.CODEC
                    .parse(NbtOps.INSTANCE, root.get("before"))
                    .result()
                    .orElse(null);
            List<ItemStack> moved = STACKS_CODEC
                    .parse(NbtOps.INSTANCE, root.get("moved"))
                    .result()
                    .orElse(List.of());
            List<ItemStack> after = STACKS_CODEC
                    .parse(NbtOps.INSTANCE, root.get("after"))
                    .result()
                    .orElse(List.of());
            UUID target = UUID.fromString(root.getString("target").orElseThrow());
            Identifier dimension = Identifier.parse(root.getString("dimension").orElseThrow());
            if (before == null) {
                clear(server);
                return;
            }

            List<ItemStack> targetInventory = PlayerStateCrashStore.loadInventory(
                    server,
                    target,
                    dimension
            );
            boolean applied = targetInventory != null && containsAll(targetInventory, moved);
            if (applied) {
                store.applyJournalAfter(before, after);
            } else {
                store.restoreEntry(before);
            }
            store.persistSidecarNow();
            clear(server);
            DimensionManagement.LOGGER.warn(
                    "暂存区事务日志已恢复: entry={} applied={}",
                    before.id(),
                    applied
            );
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暂存区事务日志恢复失败 {}: {}", file, exception.getMessage());
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
            }
        }
    }

    private static void reconcileAuto(MinecraftServer server, QuarantineStore store) {
        Path file = autoFile(server);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            List<QuarantineStore.Entry> pending = QuarantineStore.Entry.CODEC.listOf()
                    .parse(NbtOps.INSTANCE, root.get("auto_entries"))
                    .result()
                    .orElse(List.of());
            int restored = 0;
            for (QuarantineStore.Entry entry : pending) {
                if (entry != null && store.find(entry.id()) == null) {
                    store.restoreEntry(entry);
                    restored++;
                }
            }
            if (restored > 0) {
                store.persistSidecarNow();
            }
            clearAuto(server);
            DimensionManagement.LOGGER.warn("暂存区自动入仓事务已恢复: {} 条", restored);
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暂存区自动入仓事务恢复失败 {}: {}", file, exception.getMessage());
        }
    }

    private static boolean containsAll(List<ItemStack> inventory, List<ItemStack> required) {
        if (required.isEmpty()) {
            return false;
        }
        for (ItemStack needed : required) {
            int found = 0;
            for (ItemStack stack : inventory) {
                if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, needed)) {
                    found += stack.getCount();
                }
            }
            if (found < needed.getCount()) {
                return false;
            }
        }
        return true;
    }

    private static Tag encodeEntry(QuarantineStore.Entry entry) {
        return QuarantineStore.Entry.CODEC
                .encodeStart(NbtOps.INSTANCE, entry)
                .result()
                .orElseThrow();
    }

    private static Tag encodeStacks(List<ItemStack> stacks) {
        return STACKS_CODEC
                .encodeStart(NbtOps.INSTANCE, stacks)
                .result()
                .orElseThrow();
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("quarantine")
                .resolve("pending.nbt");
    }

    private static Path autoFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("quarantine")
                .resolve("pending-auto.nbt");
    }

    private static void writeFile(Path file, CompoundTag root) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.createDirectories(target.getParent());
        try {
            NbtIo.writeCompressed(root, temp);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
