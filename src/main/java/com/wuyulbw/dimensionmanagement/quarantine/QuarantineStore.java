package com.wuyulbw.dimensionmanagement.quarantine;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.ListBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.audit.QuarantineAuditLog;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.player.PlayerStateCrashService;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

public final class QuarantineStore extends SavedData {
    public static final UUID SYSTEM_PLAYER = new UUID(0L, 0L);
    private static final int ABSOLUTE_MAX_STACK_SIZE = 99; // ItemStack.CODEC 的 count 上限，超过会让整表编码失败

    private static final Codec<List<Entry>> ENTRIES_CODEC = Codecs.lenientList(Entry.CODEC);

    static final Codec<QuarantineStore> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ENTRIES_CODEC.optionalFieldOf("entries", List.of())
                    .forGetter(store -> List.copyOf(store.entries))
    ).apply(instance, QuarantineStore::new));

    public static final SavedDataType<QuarantineStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "quarantine"),
            QuarantineStore::new,
            CODEC
    );

    private final List<Entry> entries = new ArrayList<>();
    private transient MinecraftServer server;
    private transient boolean sidecarLoaded;

    QuarantineStore() {
    }

    QuarantineStore(List<Entry> entries) {
        this.entries.addAll(entries);
    }

    public static QuarantineStore get(MinecraftServer server) {
        QuarantineStore store = server.getDataStorage().computeIfAbsent(TYPE);
        store.server = server;
        store.loadSidecar();
        return store;
    }

    MinecraftServer server() {
        return server;
    }

    private void loadSidecar() {
        if (sidecarLoaded) {
            return;
        }
        sidecarLoaded = true;
        if (server == null) {
            return;
        }
        Path file = sidecarFile();
        if (!Files.isRegularFile(file)) {
            QuarantineJournal.reconcile(server, this);
            return;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            QuarantineStore loaded = CODEC.parse(NbtOps.INSTANCE, root).result().orElse(null);
            if (loaded == null) {
                DimensionManagement.LOGGER.warn("暂存区 sidecar 解析失败，保留 SavedData: {}", file);
                QuarantineJournal.reconcile(server, this);
                return;
            }
            entries.clear();
            entries.addAll(loaded.entries);
            setDirty();
            QuarantineJournal.reconcile(server, this);
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暂存区 sidecar 读取失败，保留 SavedData {}: {}", file, exception.getMessage());
            QuarantineJournal.reconcile(server, this);
        }
    }

    private Path sidecarFile() {
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("dimension-management")
                .resolve("quarantine")
                .resolve("store.nbt");
    }

    private boolean markChanged() {
        setDirty();
        return saveSidecar();
    }

    void persistSidecarNow() {
        saveSidecar();
    }

    private boolean saveSidecar() {
        if (server == null) {
            return true;
        }
        Path target = sidecarFile().toAbsolutePath().normalize();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            // 编码失败时不覆盖旧 sidecar，避免坏条目静默消失
            var encoded = CODEC.encodeStart(NbtOps.INSTANCE, this);
            if (encoded.error().isPresent()) {
                DimensionManagement.LOGGER.warn(
                        "暂存区 sidecar 编码失败，保留旧文件: {}",
                        encoded.error().get().message()
                );
                return false;
            }
            NbtIo.writeCompressed((CompoundTag) encoded.result().orElseThrow(), temp);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception exception) {
            DimensionManagement.LOGGER.warn("暂存区 sidecar 写入失败 {}: {}", target, exception.getMessage());
            return false;
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
            }
        }
    }

    void restoreEntry(Entry entry) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id().equals(entry.id())) {
                entries.set(index, entry);
                markChanged();
                return;
            }
        }
        entries.add(entry);
        markChanged();
    }

    void applyJournalAfter(Entry before, List<ItemStack> after) {
        if (after.isEmpty()) {
            remove(before.id());
            return;
        }
        Entry updated = copyWithStacks(before, after);
        restoreEntry(updated);
    }

    public Entry quarantine(ServerPlayer player, Identifier sourceDimension, ItemStack stack, String reason) {
        return addEntry(player.getUUID(), sourceDimension, stack, reason);
    }

    public Entry quarantineSystem(Identifier sourceDimension, ItemStack stack, String reason) {
        return addEntry(SYSTEM_PLAYER, sourceDimension, stack, reason);
    }

    public List<Entry> entries(UUID player) {
        return entries.stream()
                .filter(entry -> entry.player().equals(player))
                .toList();
    }

    public List<Entry> allEntries() {
        return List.copyOf(entries);
    }

    public Entry find(String id) {
        return entries.stream()
                .filter(entry -> entry.id().equals(id))
                .findFirst()
                .orElse(null);
    }

    public Entry remove(String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id().equals(id)) {
                Entry removed = entries.remove(index);
                markChanged();
                return removed;
            }
        }
        return null;
    }

    public int giveTo(ServerPlayer player, String id, ContentPolicyService policy) {
        return giveTo(player.getInventory(), id,
                itemId -> policy.isAllowed(player.level(), itemId, ContentPolicyService.CATEGORY_ITEMS),
                player);
    }

    int giveTo(Inventory inventory, String id, Predicate<Identifier> allowed) {
        return giveTo(inventory, id, allowed, null);
    }

    private int giveTo(
            Inventory inventory,
            String id,
            Predicate<Identifier> allowed,
            ServerPlayer player
    ) {
        Entry entry = find(id);
        if (entry == null) {
            return 0;
        }

        List<ItemStack> remaining = new ArrayList<>();
        List<ItemStack> movedStacks = new ArrayList<>();
        boolean changed = false;
        int moved = 0;
        for (ItemStack stack : entry.stacks()) {
            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId != null && allowed.test(itemId)) {
                ItemStack pending = stack.copy();
                int before = pending.getCount();
                if (mergeIntoInventory(inventory, pending)) {
                    int amount = before - pending.getCount();
                    moved += amount;
                    movedStacks.add(stack.copyWithCount(amount));
                    changed = true;
                }
                if (!pending.isEmpty()) {
                    remaining.add(pending);
                }
            } else {
                remaining.add(stack);
            }
        }

        if (!changed) {
            return moved;
        }

        if (player != null && server != null) {
            boolean journaled = QuarantineJournal.write(server, entry, movedStacks, remaining, player);
            replaceEntry(entry, remaining);
            // 切维度返还发生在目标维度状态落地之后，这条 sidecar 必须写玩家当前维度
            PlayerStateCrashService.saveNow(player, player.level().dimension().identifier());
            if (journaled) {
                QuarantineJournal.clear(server);
            }
        } else {
            replaceEntry(entry, remaining);
        }
        return moved;
    }

    private Entry addEntry(UUID player, Identifier sourceDimension, ItemStack stack, String reason) {
        List<ItemStack> normalized = normalize(stack);
        if (normalized.isEmpty()) {
            return null;
        }
        Entry entry = new Entry(
                UUID.randomUUID().toString(),
                player,
                sourceDimension,
                System.currentTimeMillis(),
                reason == null ? "" : reason,
                normalized
        );
        // 自动入仓也先落 WAL；sidecar 写成功后再清，崩溃时 reconcile 补条目
        boolean journaled = server != null && QuarantineJournal.writeAuto(server, entry);
        entries.add(entry);
        boolean persisted = markChanged();
        if (journaled && persisted) {
            QuarantineJournal.clearAuto(server);
        }
        if (server != null) {
            QuarantineAuditLog.logAuto(server, entry);
        }
        return entry;
    }

    public int releaseAllowed(ServerPlayer player, ContentPolicyService policy) {
        int released = 0;
        for (Entry entry : List.copyOf(entries(player.getUUID()))) {
            released += giveTo(player, entry.id(), policy);
        }
        return released;
    }

    int releaseAllowed(UUID playerId, Inventory inventory, Predicate<Identifier> allowed) {
        int released = 0;
        boolean changed = false;

        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            if (!entry.player().equals(playerId)) {
                continue;
            }

            List<ItemStack> remaining = new ArrayList<>();
            boolean touched = false;
            for (ItemStack stack : entry.stacks()) {
                Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (itemId != null && allowed.test(itemId)) {
                    ItemStack pending = stack.copy();
                    int before = pending.getCount();
                    if (mergeIntoInventory(inventory, pending)) {
                        released += before - pending.getCount();
                        touched = true;
                    }
                    if (!pending.isEmpty()) {
                        remaining.add(pending);
                    }
                } else {
                    remaining.add(stack);
                }
            }

            if (!touched) {
                continue;
            }
            changed = true;
            if (remaining.isEmpty()) {
                entries.remove(index);
                index--;
            } else {
                entries.set(index, copyWithStacks(entry, remaining));
            }
        }

        if (changed) {
            markChanged();
        }
        return released;
    }

    private void replaceEntry(Entry entry, List<ItemStack> remaining) {
        if (remaining.isEmpty()) {
            remove(entry.id());
            return;
        }
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id().equals(entry.id())) {
                entries.set(index, copyWithStacks(entry, remaining));
                markChanged();
                return;
            }
        }
    }

    private static Entry copyWithStacks(Entry entry, List<ItemStack> stacks) {
        return new Entry(
                entry.id(),
                entry.player(),
                entry.sourceDimension(),
                entry.createdAt(),
                entry.reason(),
                List.copyOf(stacks)
        );
    }

    private static boolean mergeIntoInventory(Inventory inventory, ItemStack pending) {
        boolean changed = false;
        for (ItemStack existing : inventory.getNonEquipmentItems()) {
            if (pending.isEmpty()) {
                break;
            }
            if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, pending)) {
                continue;
            }
            int limit = Math.min(ABSOLUTE_MAX_STACK_SIZE, existing.getMaxStackSize());
            int space = limit - existing.getCount();
            if (space <= 0) {
                continue;
            }
            int amount = Math.min(space, pending.getCount());
            existing.grow(amount);
            pending.shrink(amount);
            changed = true;
        }

        while (!pending.isEmpty()) {
            int freeSlot = inventory.getFreeSlot();
            if (freeSlot < 0) {
                break;
            }
            int limit = Math.min(ABSOLUTE_MAX_STACK_SIZE, Math.max(1, pending.getMaxStackSize()));
            int amount = Math.min(limit, pending.getCount());
            ItemStack placed = pending.copy();
            placed.setCount(amount);
            inventory.setItem(freeSlot, placed);
            pending.shrink(amount);
            changed = true;
        }

        if (changed) {
            inventory.setChanged();
        }
        return changed;
    }

    private static List<ItemStack> normalize(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        int limit = Math.min(ABSOLUTE_MAX_STACK_SIZE, Math.max(1, stack.getMaxStackSize()));
        int remaining = stack.getCount();
        List<ItemStack> result = new ArrayList<>();
        while (remaining > 0) {
            int amount = Math.min(limit, remaining);
            ItemStack copy = stack.copy();
            copy.setCount(amount);
            result.add(copy);
            remaining -= amount;
        }
        return List.copyOf(result);
    }

    private static List<ItemStack> normalizeStacks(List<ItemStack> stacks) {
        if (stacks == null || stacks.isEmpty()) {
            return List.of();
        }
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : stacks) {
            result.addAll(normalize(stack));
        }
        return List.copyOf(result);
    }

    private static List<CompoundTag> encodeRaw(List<ItemStack> stacks) {
        if (stacks == null || stacks.isEmpty()) {
            return List.of();
        }
        List<CompoundTag> result = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            DataResult<Tag> encoded = ItemStack.OPTIONAL_CODEC.encodeStart(NbtOps.INSTANCE, stack);
            if (encoded.result().orElse(null) instanceof CompoundTag tag) {
                result.add(tag.copy());
            }
        }
        return List.copyOf(result);
    }

    private static List<CompoundTag> normalizeRaw(List<CompoundTag> rawStacks) {
        if (rawStacks == null || rawStacks.isEmpty()) {
            return List.of();
        }
        List<CompoundTag> result = new ArrayList<>(rawStacks.size());
        for (CompoundTag tag : rawStacks) {
            if (tag != null && !tag.isEmpty()) {
                result.add(tag.copy());
            }
        }
        return List.copyOf(result);
    }

    private static List<ItemStack> decodeRaw(List<CompoundTag> rawStacks) {
        List<ItemStack> result = new ArrayList<>(rawStacks.size());
        for (CompoundTag tag : rawStacks) {
            ItemStack.OPTIONAL_CODEC.parse(NbtOps.INSTANCE, tag)
                    .result()
                    .filter(stack -> !stack.isEmpty())
                    .ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    // 单独放一层，避免 Entry 初始化时回头触发 QuarantineStore 初始化导致 codec 捕获 null
    private static final class Codecs {
        private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(QuarantineStore.class);

        private static <A> Codec<List<A>> lenientList(Codec<A> elementCodec) {
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<List<A>, T>> decode(DynamicOps<T> ops, T input) {
                    DataResult<Consumer<Consumer<T>>> list = ops.getList(input);
                    if (list.error().isPresent()) {
                        LOGGER.warn("暂存区列表结构损坏，已按空列表处理: {}",
                                list.error().map(error -> error.message()).orElse("unknown"));
                        return DataResult.success(Pair.of(List.<A>of(), input));
                    }

                    List<A> values = new ArrayList<>();
                    list.result().ifPresent(consumer -> consumer.accept(element -> {
                        try {
                            DataResult<A> parsed = elementCodec.parse(ops, element);
                            parsed.result().ifPresent(values::add);
                            parsed.error().ifPresent(error ->
                                    LOGGER.warn("暂存区条目解析失败，已跳过: {}", error.message()));
                        } catch (RuntimeException exception) {
                            LOGGER.warn("暂存区条目解析异常，已跳过: {}", exception.toString());
                        }
                    }));
                    return DataResult.success(Pair.of(List.copyOf(values), input));
                }

                @Override
                public <T> DataResult<T> encode(List<A> input, DynamicOps<T> ops, T prefix) {
                    ListBuilder<T> builder = ops.listBuilder();
                    for (A value : input) {
                        try {
                            DataResult<T> encoded = elementCodec.encodeStart(ops, value);
                            if (encoded.error().isPresent()) {
                                String message = encoded.error().get().message();
                                LOGGER.warn("暂存区条目编码失败，保留旧存档: {}", message);
                                return DataResult.error(() -> "暂存区条目编码失败: " + message);
                            }
                            builder.add(encoded.result().orElseThrow());
                        } catch (RuntimeException exception) {
                            LOGGER.warn("暂存区条目编码异常，保留旧存档: {}", exception.toString());
                            return DataResult.error(() -> "暂存区条目编码异常: " + exception);
                        }
                    }
                    return builder.build(prefix);
                }
            };
        }
    }

    public record Entry(
            String id,
            UUID player,
            Identifier sourceDimension,
            long createdAt,
            String reason,
            List<ItemStack> stacks,
            List<CompoundTag> rawStacks
    ) {
        private static final Codec<UUID> UUID_CODEC = Codec.STRING.comapFlatMap(
                text -> {
                    try {
                        return DataResult.success(UUID.fromString(text));
                    } catch (IllegalArgumentException exception) {
                        return DataResult.<UUID>error(() -> "无法解析玩家 UUID: " + text);
                    }
                },
                UUID::toString
        );

        private static final Codec<Identifier> IDENTIFIER_CODEC = Codec.STRING.comapFlatMap(
                text -> {
                    Identifier identifier = Identifier.tryParse(text);
                    return identifier != null
                            ? DataResult.success(identifier)
                            : DataResult.<Identifier>error(() -> "无法解析维度 ID: " + text);
                },
                Identifier::toString
        );

        private static final Codec<ItemStack> STACK_ELEMENT_CODEC =
                Codec.lazyInitialized(() -> ItemStack.OPTIONAL_CODEC);
        private static final Codec<List<ItemStack>> STACKS_CODEC = Codecs
                .lenientList(STACK_ELEMENT_CODEC)
                .xmap(stacks -> stacks.stream().filter(stack -> !stack.isEmpty()).toList(), stacks -> stacks);
        private static final Codec<List<CompoundTag>> RAW_STACKS_CODEC = CompoundTag.CODEC.listOf();

        public static final Codec<Entry> CODEC = RecordCodecBuilder.<Entry>create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(Entry::id),
                UUID_CODEC.fieldOf("player").forGetter(Entry::player),
                IDENTIFIER_CODEC.fieldOf("source_dimension").forGetter(Entry::sourceDimension),
                Codec.LONG.fieldOf("created_at").forGetter(Entry::createdAt),
                Codec.STRING.optionalFieldOf("reason", "").forGetter(Entry::reason),
                STACKS_CODEC.optionalFieldOf("stacks", List.of()).forGetter(Entry::stacks),
                RAW_STACKS_CODEC.optionalFieldOf("raw_stacks", List.of()).forGetter(Entry::rawStacks)
        ).apply(instance, Entry::new)).flatXmap(
                entry -> entry.stacks().isEmpty() && entry.rawStacks().isEmpty()
                        ? DataResult.<Entry>error(() -> "暂存条目没有可解析物品: " + entry.id())
                        : DataResult.success(entry),
                entry -> DataResult.success(entry)
        );

        public Entry(
                String id,
                UUID player,
                Identifier sourceDimension,
                long createdAt,
                String reason,
                List<ItemStack> stacks
        ) {
            this(id, player, sourceDimension, createdAt, reason, stacks, encodeRaw(stacks));
        }

        public Entry {
            stacks = normalizeStacks(stacks);
            rawStacks = normalizeRaw(rawStacks);
            if (stacks.isEmpty() && !rawStacks.isEmpty()) {
                stacks = decodeRaw(rawStacks);
            }
            if (rawStacks.isEmpty() && !stacks.isEmpty()) {
                rawStacks = encodeRaw(stacks);
            }
        }
    }
}
