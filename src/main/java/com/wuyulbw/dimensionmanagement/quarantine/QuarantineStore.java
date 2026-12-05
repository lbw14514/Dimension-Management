package com.wuyulbw.dimensionmanagement.quarantine;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.ListBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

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

    QuarantineStore() {
    }

    QuarantineStore(List<Entry> entries) {
        this.entries.addAll(entries);
    }

    public static QuarantineStore get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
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
                setDirty();
                return removed;
            }
        }
        return null;
    }

    public int giveTo(ServerPlayer player, String id, ContentPolicyService policy) {
        return giveTo(player.getInventory(), id,
                itemId -> policy.isAllowed(player.level(), itemId, ContentPolicyService.CATEGORY_ITEMS));
    }

    int giveTo(Inventory inventory, String id, Predicate<Identifier> allowed) {
        Entry entry = find(id);
        if (entry == null) {
            return 0;
        }

        List<ItemStack> remaining = new ArrayList<>();
        boolean changed = false;
        int moved = 0;
        for (ItemStack stack : entry.stacks()) {
            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId != null && allowed.test(itemId)) {
                ItemStack pending = stack.copy();
                int before = pending.getCount();
                if (mergeIntoInventory(inventory, pending)) {
                    moved += before - pending.getCount();
                    changed = true;
                }
                if (!pending.isEmpty()) {
                    remaining.add(pending);
                }
            } else {
                remaining.add(stack);
            }
        }

        if (changed) {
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
        entries.add(entry);
        setDirty();
        return entry;
    }

    public int releaseAllowed(ServerPlayer player, ContentPolicyService policy) {
        return releaseAllowed(player.getUUID(), player.getInventory(),
                itemId -> policy.isAllowed(player.level(), itemId, ContentPolicyService.CATEGORY_ITEMS));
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
            setDirty();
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
                setDirty();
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
                            encoded.result().ifPresent(result -> builder.add(result));
                            encoded.error().ifPresent(error ->
                                    LOGGER.warn("暂存区条目编码失败，已跳过: {}", error.message()));
                        } catch (RuntimeException exception) {
                            LOGGER.warn("暂存区条目编码异常，已跳过: {}", exception.toString());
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
            List<ItemStack> stacks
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

        public static final Codec<Entry> CODEC = RecordCodecBuilder.<Entry>create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(Entry::id),
                UUID_CODEC.fieldOf("player").forGetter(Entry::player),
                IDENTIFIER_CODEC.fieldOf("source_dimension").forGetter(Entry::sourceDimension),
                Codec.LONG.fieldOf("created_at").forGetter(Entry::createdAt),
                Codec.STRING.optionalFieldOf("reason", "").forGetter(Entry::reason),
                STACKS_CODEC.optionalFieldOf("stacks", List.of()).forGetter(Entry::stacks)
        ).apply(instance, Entry::new)).flatXmap(
                entry -> entry.stacks().isEmpty()
                        ? DataResult.<Entry>error(() -> "暂存条目没有可解析物品: " + entry.id())
                        : DataResult.success(entry),
                entry -> DataResult.success(entry)
        );

        public Entry {
            stacks = normalizeStacks(stacks);
        }
    }
}
