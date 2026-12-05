package com.wuyulbw.dimensionmanagement.compat.ae2;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Ae2NetworkHooks {
    private static final Logger LOGGER = LoggerFactory.getLogger("dimensionmanagement/ae2");
    private static final Map<Object, Set<Identifier>> STORAGE_DIMENSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static final Map<String, Optional<Field>> FIELDS = new ConcurrentHashMap<>();

    private Ae2NetworkHooks() {
    }

    public static void bindStorage(Object storageService, @Nullable Object node) {
        Object storage = field(storageService, "storage");
        Identifier dimension = dimensionOfNode(node);
        if (storage != null && dimension != null) {
            // 量子网络桥会把多个维度并进同一个网格，单值记录会被后加入节点覆盖
            STORAGE_DIMENSIONS.computeIfAbsent(storage, ignored -> ConcurrentHashMap.newKeySet())
                    .add(dimension);
        }
    }

    public static boolean allowsInsert(Object storage, Object key, @Nullable Object source) {
        // 来源维度、以及网格里所有存储节点所在维度都要放行
        if (!allows(key, dimensionOfSource(source))) {
            return false;
        }
        Set<Identifier> dimensions = STORAGE_DIMENSIONS.get(storage);
        if (dimensions == null) {
            return true;
        }
        for (Identifier dimension : dimensions) {
            if (!allows(key, dimension)) {
                return false;
            }
        }
        return true;
    }

    public static boolean allowsExtract(Object storage, Object key, @Nullable Object source) {
        return allowsInsert(storage, key, source);
    }

    public static void filterAvailable(Object storage, Object counter) {
        Set<Identifier> dimensions = STORAGE_DIMENSIONS.get(storage);
        if (dimensions == null || dimensions.isEmpty() || counter == null) {
            return;
        }
        Object keys = invoke(counter, "keySet");
        if (!(keys instanceof Iterable<?> iterable)) {
            return;
        }
        try {
            // keySet 是副本，iterator.remove 改不到原计数器，先收集再按 key 删除
            List<Object> denied = new ArrayList<>();
            for (Object key : iterable) {
                for (Identifier dimension : dimensions) {
                    if (!allows(key, dimension)) {
                        denied.add(key);
                        break;
                    }
                }
            }
            for (Object key : denied) {
                removeKey(counter, key);
            }
        } catch (RuntimeException exception) {
            LOGGER.debug("AE2 网络列表过滤失败", exception);
        }
    }

    private static boolean allows(Object key, @Nullable Identifier dimension) {
        if (dimension == null || key == null) {
            return true;
        }
        String type = key.getClass().getName();
        if (type.equals("appeng.api.stacks.AEFluidKey")) {
            if (!NetworkPolicy.allowsNetwork(dimension, "fluid")) {
                return false;
            }
            Object fluid = invoke(key, "getFluid");
            return !(fluid instanceof Fluid value) || NetworkPolicy.allowsFluid(dimension, value);
        }
        if (!type.equals("appeng.api.stacks.AEItemKey")) {
            // 非物品/流体键没有细分开关，但仍要受 isolation.network 总开关约束
            return NetworkPolicy.allowsNetwork(dimension, "all");
        }
        if (!NetworkPolicy.allowsNetwork(dimension, "items")) {
            return false;
        }
        Identifier itemId = itemId(key);
        if (itemId == null) {
            return true;
        }
        return ContentPolicyService.allowed(dimension, itemId, ContentPolicyService.CATEGORY_ITEMS);
    }

    @Nullable
    private static Identifier itemId(Object key) {
        Object item = invoke(key, "getItem");
        if (!(item instanceof Item value)) {
            return null;
        }
        return BuiltInRegistries.ITEM.getKey(value);
    }

    @Nullable
    private static Identifier dimensionOfNode(@Nullable Object node) {
        if (node == null) {
            return null;
        }
        Object level = invoke(node, "getLevel");
        return level instanceof Level value ? value.dimension().identifier() : null;
    }

    @Nullable
    private static Identifier dimensionOfSource(@Nullable Object source) {
        if (source == null) {
            return null;
        }
        Object machine = optional(invoke(source, "machine"));
        if (machine != null) {
            Object node = invoke(machine, "getActionableNode");
            Identifier dimension = dimensionOfNode(node);
            if (dimension != null) {
                return dimension;
            }
        }
        Object player = optional(invoke(source, "player"));
        if (player instanceof Player value) {
            return value.level().dimension().identifier();
        }
        return null;
    }

    @Nullable
    private static Object optional(@Nullable Object value) {
        if (value instanceof Optional<?> optional) {
            return optional.orElse(null);
        }
        return value;
    }

    private static void removeKey(Object counter, Object key) {
        Method method = METHODS.computeIfAbsent(counter.getClass().getName() + "#removeOne", name -> {
            for (Method candidate : counter.getClass().getMethods()) {
                if (candidate.getName().equals("remove") && candidate.getParameterCount() == 1) {
                    candidate.setAccessible(true);
                    return candidate;
                }
            }
            return null;
        });
        if (method == null) {
            return;
        }
        try {
            method.invoke(counter, key);
        } catch (ReflectiveOperationException exception) {
            LOGGER.debug("AE2 网络列表条目移除失败", exception);
        }
    }

    @Nullable
    private static Object field(Object target, String name) {
        Optional<Field> found = FIELDS.computeIfAbsent(target.getClass().getName() + "#" + name, key -> {
            Class<?> type = target.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return Optional.of(field);
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
            return Optional.empty();
        });
        if (found.isEmpty()) {
            return null;
        }
        try {
            return found.get().get(target);
        } catch (IllegalAccessException exception) {
            return null;
        }
    }

    @Nullable
    private static Object invoke(Object target, String name) {
        Method method = METHODS.computeIfAbsent(target.getClass().getName() + "#" + name, key -> {
            Class<?> type = target.getClass();
            while (type != null) {
                try {
                    Method found = type.getDeclaredMethod(name);
                    found.setAccessible(true);
                    return found;
                } catch (NoSuchMethodException ignored) {
                    type = type.getSuperclass();
                }
            }
            return null;
        });
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException exception) {
            return null;
        }
    }
}
