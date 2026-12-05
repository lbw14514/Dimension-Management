package com.wuyulbw.dimensionmanagement.quarantine;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class QuarantineStore extends SavedData {
    public static final UUID SYSTEM_PLAYER = new UUID(0L, 0L);

    private static final Codec<QuarantineStore> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Entry.CODEC.listOf().optionalFieldOf("entries", List.of())
                    .forGetter(store -> List.copyOf(store.entries))
    ).apply(instance, QuarantineStore::new));

    public static final SavedDataType<QuarantineStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "quarantine"),
            QuarantineStore::new,
            CODEC
    );

    private final List<Entry> entries = new ArrayList<>();

    private QuarantineStore() {
    }

    private QuarantineStore(List<Entry> entries) {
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
        Entry entry = find(id);
        if (entry == null) {
            return 0;
        }

        List<ItemStack> remaining = new ArrayList<>();
        int moved = 0;
        for (ItemStack stack : entry.stacks()) {
            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            int freeSlot = player.getInventory().getFreeSlot();
            if (itemId != null
                    && policy.isAllowed(player.level(), itemId, ContentPolicyService.CATEGORY_ITEMS)
                    && freeSlot >= 0) {
                player.getInventory().setItem(freeSlot, stack.copy());
                moved++;
            } else {
                remaining.add(stack);
            }
        }

        if (remaining.isEmpty()) {
            remove(id);
        } else if (remaining.size() != entry.stacks().size()) {
            int index = entries.indexOf(entry);
            entries.set(index, new Entry(
                    entry.id(),
                    entry.player(),
                    entry.sourceDimension(),
                    entry.createdAt(),
                    entry.reason(),
                    List.copyOf(remaining)
            ));
            setDirty();
        }
        return moved;
    }

    private Entry addEntry(UUID player, Identifier sourceDimension, ItemStack stack, String reason) {
        if (stack.isEmpty()) {
            return null;
        }
        Entry entry = new Entry(
                UUID.randomUUID().toString(),
                player,
                sourceDimension,
                System.currentTimeMillis(),
                reason == null ? "" : reason,
                List.of(stack.copy())
        );
        entries.add(entry);
        setDirty();
        return entry;
    }

    public int releaseAllowed(ServerPlayer player, ContentPolicyService policy) {
        Level level = player.level();
        int released = 0;
        boolean changed = false;

        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            if (!entry.player().equals(player.getUUID())) {
                continue;
            }

            List<ItemStack> remaining = new ArrayList<>();
            for (ItemStack stack : entry.stacks()) {
                Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                int freeSlot = player.getInventory().getFreeSlot();
                if (id != null
                        && policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)
                        && freeSlot >= 0) {
                    player.getInventory().setItem(freeSlot, stack.copy());
                    released++;
                } else {
                    remaining.add(stack);
                }
            }

            changed = true;
            if (remaining.isEmpty()) {
                entries.remove(index);
                index--;
            } else if (remaining.size() != entry.stacks().size()) {
                entries.set(index, new Entry(
                        entry.id(),
                        entry.player(),
                        entry.sourceDimension(),
                        entry.createdAt(),
                        entry.reason(),
                        List.copyOf(remaining)
                ));
            }
        }

        if (changed) {
            setDirty();
        }
        return released;
    }

    public record Entry(
            String id,
            UUID player,
            Identifier sourceDimension,
            long createdAt,
            String reason,
            List<ItemStack> stacks
    ) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(Entry::id),
                Codec.STRING.fieldOf("player").forGetter(entry -> entry.player().toString()),
                Codec.STRING.xmap(Identifier::parse, Identifier::toString)
                        .fieldOf("source_dimension").forGetter(Entry::sourceDimension),
                Codec.LONG.fieldOf("created_at").forGetter(Entry::createdAt),
                Codec.STRING.optionalFieldOf("reason", "").forGetter(Entry::reason),
                ItemStack.CODEC.listOf().fieldOf("stacks").forGetter(Entry::stacks)
        ).apply(instance, (id, player, source, createdAt, reason, stacks) -> new Entry(
                id,
                UUID.fromString(player),
                source,
                createdAt,
                reason,
                List.copyOf(stacks)
        )));
    }
}
