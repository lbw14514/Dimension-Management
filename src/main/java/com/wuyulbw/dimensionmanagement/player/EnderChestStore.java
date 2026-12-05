package com.wuyulbw.dimensionmanagement.player;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapLike;
import com.wuyulbw.dimensionmanagement.DimensionManagement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class EnderChestStore extends SavedData {
    // 根结构保持旧的“玩家|维度 -> 物品列表”映射，解码时逐条容错
    static final Codec<EnderChestStore> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<EnderChestStore, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<MapLike<T>> mapResult = ops.getMap(input);
            Optional<MapLike<T>> map = mapResult.result();
            if (map.isEmpty()) {
                return DataResult.error(() -> "末影箱数据不是对象: " + message(mapResult));
            }

            Map<String, List<ItemStack>> inventories = new LinkedHashMap<>();
            Map<String, Map<Integer, Dynamic<?>>> rawSlots = new LinkedHashMap<>();
            map.get().entries().forEach(pair -> {
                try {
                    decodeEntry(ops, pair, inventories, rawSlots);
                } catch (RuntimeException error) {
                    DimensionManagement.LOGGER.warn("末影箱条目解码异常，已跳过: {}", error.toString());
                }
            });
            return DataResult.success(Pair.of(new EnderChestStore(inventories, rawSlots), input));
        }

        @Override
        public <T> DataResult<T> encode(EnderChestStore input, DynamicOps<T> ops, T prefix) {
            Map<T, T> encoded = new LinkedHashMap<>();
            input.inventories.forEach((key, stacks) -> {
                Map<Integer, Dynamic<?>> raw = input.rawSlots.get(key);
                List<T> encodedStacks = new ArrayList<>(stacks.size());
                for (int index = 0; index < stacks.size(); index++) {
                    Dynamic<?> rawStack = raw == null ? null : raw.get(index);
                    if (rawStack != null) {
                        try {
                            // 上次读不出来的未知物品按原样写回，等物品重新可用后再解析
                            encodedStacks.add(rawStack.convert(ops).getValue());
                            continue;
                        } catch (RuntimeException error) {
                            DimensionManagement.LOGGER.warn("末影箱条目 {} 槽位 {} 的原始数据无法转换: {}",
                                    key, index, error.toString());
                        }
                    }
                    Optional<T> value = encodeStack(stacks.get(index), ops, key, index);
                    if (value.isEmpty()) {
                        value = encodeStack(ItemStack.EMPTY, ops, key, index);
                    }
                    value.ifPresent(encodedStacks::add);
                }
                encoded.put(ops.createString(key), ops.createList(encodedStacks.stream()));
            });
            return DataResult.success(ops.createMap(encoded));
        }
    };

    public static final SavedDataType<EnderChestStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(DimensionManagement.MOD_ID, "ender_chests"),
            EnderChestStore::new,
            CODEC
    );

    private final Map<String, List<ItemStack>> inventories = new LinkedHashMap<>();
    // 只在读取失败时保存原始元素，玩家真正保存该条目后清空
    private final Map<String, Map<Integer, Dynamic<?>>> rawSlots = new LinkedHashMap<>();

    private EnderChestStore() {
    }

    EnderChestStore(Map<String, List<ItemStack>> inventories) {
        this(inventories, Map.of());
    }

    private EnderChestStore(Map<String, List<ItemStack>> inventories, Map<String, Map<Integer, Dynamic<?>>> rawSlots) {
        inventories.forEach((key, value) -> this.inventories.put(key, copyStacks(value)));
        rawSlots.forEach((key, value) -> this.rawSlots.put(key, Map.copyOf(value)));
    }

    public static EnderChestStore get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean contains(UUID player, Identifier dimension) {
        return inventories.containsKey(key(player, dimension));
    }

    public boolean hasAny(UUID player) {
        String prefix = player + "|";
        for (String key : inventories.keySet()) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public List<ItemStack> load(UUID player, Identifier dimension) {
        List<ItemStack> stacks = inventories.get(key(player, dimension));
        return stacks == null ? List.of() : copyStacks(stacks);
    }

    public void save(UUID player, Identifier dimension, List<ItemStack> stacks) {
        String key = key(player, dimension);
        List<ItemStack> copy = copyStacks(stacks);
        inventories.put(key, copy);
        // 未知物品在列表里只是空占位，只有被真实非空物品覆盖的槽位才丢弃原始 NBT
        Map<Integer, Dynamic<?>> raw = rawSlots.get(key);
        if (raw != null) {
            Map<Integer, Dynamic<?>> retained = new LinkedHashMap<>();
            for (Map.Entry<Integer, Dynamic<?>> entry : raw.entrySet()) {
                int index = entry.getKey();
                if (index < copy.size() && copy.get(index).isEmpty()) {
                    retained.put(index, entry.getValue());
                }
            }
            if (retained.isEmpty()) {
                rawSlots.remove(key);
            } else {
                rawSlots.put(key, Map.copyOf(retained));
            }
        }
        setDirty();
    }

    private static <T> void decodeEntry(
            DynamicOps<T> ops,
            Pair<T, T> pair,
            Map<String, List<ItemStack>> inventories,
            Map<String, Map<Integer, Dynamic<?>>> rawSlots
    ) {
        DataResult<String> keyResult = ops.getStringValue(pair.getFirst());
        Optional<String> key = keyResult.result();
        if (key.isEmpty()) {
            DimensionManagement.LOGGER.warn("丢弃键名无法读取的末影箱条目: {}", message(keyResult));
            return;
        }
        if (!isValidKey(key.get())) {
            DimensionManagement.LOGGER.warn("丢弃玩家或维度非法的末影箱条目: {}", key.get());
            return;
        }

        Decoded decoded = decodeStacks(ops, pair.getSecond(), key.get());
        if (decoded == null) {
            return;
        }
        inventories.put(key.get(), decoded.stacks());
        if (!decoded.rawSlots().isEmpty()) {
            rawSlots.put(key.get(), decoded.rawSlots());
        }
    }

    private static <T> Decoded decodeStacks(DynamicOps<T> ops, T input, String key) {
        DataResult<Stream<T>> streamResult = ops.getStream(input);
        Optional<Stream<T>> stream = streamResult.result();
        if (stream.isEmpty()) {
            DimensionManagement.LOGGER.warn("丢弃物品列表格式错误的末影箱条目 {}: {}", key, message(streamResult));
            return null;
        }

        List<ItemStack> stacks = new ArrayList<>();
        Map<Integer, Dynamic<?>> raw = new LinkedHashMap<>();
        stream.get().forEach(element -> {
            int index = stacks.size();
            ItemStack parsed = parseStack(ops, element, key, index);
            if (parsed == null) {
                // 用空槽占位，避免后面的物品整体前移错位
                stacks.add(ItemStack.EMPTY);
                raw.put(index, new Dynamic<>(ops, element));
            } else {
                stacks.add(parsed);
            }
        });
        return new Decoded(List.copyOf(stacks), Map.copyOf(raw));
    }

    private static <T> ItemStack parseStack(DynamicOps<T> ops, T element, String key, int index) {
        try {
            DataResult<ItemStack> result = ItemStack.OPTIONAL_CODEC.parse(ops, element);
            Optional<ItemStack> stack = result.result();
            if (stack.isPresent()) {
                return stack.get();
            }
            DimensionManagement.LOGGER.warn("末影箱条目 {} 槽位 {} 的物品无法解析，保留原始数据: {}",
                    key, index, message(result));
        } catch (RuntimeException error) {
            DimensionManagement.LOGGER.warn("末影箱条目 {} 槽位 {} 的物品解析异常，保留原始数据: {}",
                    key, index, error.toString());
        }
        return null;
    }

    private static <T> Optional<T> encodeStack(ItemStack stack, DynamicOps<T> ops, String key, int index) {
        try {
            DataResult<T> result = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack);
            Optional<T> value = result.result();
            if (value.isPresent()) {
                return value;
            }
            DimensionManagement.LOGGER.warn("末影箱条目 {} 槽位 {} 的物品无法编码，改存空槽: {}",
                    key, index, message(result));
        } catch (RuntimeException error) {
            DimensionManagement.LOGGER.warn("末影箱条目 {} 槽位 {} 的物品编码异常，改存空槽: {}",
                    key, index, error.toString());
        }
        return Optional.empty();
    }

    private static boolean isValidKey(String key) {
        int separator = key.indexOf('|');
        if (separator <= 0 || separator != key.lastIndexOf('|') || separator == key.length() - 1) {
            return false;
        }
        try {
            UUID.fromString(key.substring(0, separator));
        } catch (IllegalArgumentException error) {
            return false;
        }
        return Identifier.tryParse(key.substring(separator + 1)) != null;
    }

    private static String message(DataResult<?> result) {
        return result.error().map(error -> error.message()).orElse("未知错误");
    }

    private static List<ItemStack> copyStacks(List<ItemStack> stacks) {
        List<ItemStack> copy = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            copy.add(stack.copy());
        }
        return List.copyOf(copy);
    }

    private static String key(UUID player, Identifier dimension) {
        return player + "|" + dimension;
    }

    private record Decoded(List<ItemStack> stacks, Map<Integer, Dynamic<?>> rawSlots) {
    }
}
