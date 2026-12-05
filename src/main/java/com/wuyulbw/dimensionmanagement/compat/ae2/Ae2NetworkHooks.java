package com.wuyulbw.dimensionmanagement.compat.ae2;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Ae2NetworkHooks {
    private static final Logger LOGGER = LoggerFactory.getLogger("dimensionmanagement/ae2");
    private static final Map<Object, Identifier> STORAGE_DIMENSIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static final Map<String, Optional<Field>> FIELDS = new ConcurrentHashMap<>();

    private Ae2NetworkHooks() {
    }

    public static void bindStorage(Object storageService, @Nullable Object node) {
        Object storage = field(storageService, "storage");
        Identifier dimension = dimensionOfNode(node);
        if (storage != null && dimension != null) {
            STORAGE_DIMENSIONS.put(storage, dimension);
        }
    }

    public static boolean allowsInsert(Object storage, Object key, @Nullable Object source) {
        Identifier dimension = dimensionOfSource(source);
        if (dimension == null) {
            dimension = STORAGE_DIMENSIONS.get(storage);
        }
        return allows(key, dimension);
    }

    public static boolean allowsExtract(Object storage, Object key, @Nullable Object source) {
        return allowsInsert(storage, key, source);
    }

    public static void filterAvailable(Object storage, Object counter) {
        Identifier dimension = STORAGE_DIMENSIONS.get(storage);
        if (dimension == null || counter == null) {
            return;
        }
        Object keys = invoke(counter, "keySet");
        if (!(keys instanceof Iterable<?> iterable)) {
            return;
        }
        try {
            Iterator<?> iterator = iterable.iterator();
            while (iterator.hasNext()) {
                Object key = iterator.next();
                if (!allows(key, dimension)) {
                    iterator.remove();
                }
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
            Object fluid = invoke(key, "getFluid");
            return !(fluid instanceof net.minecraft.world.level.material.Fluid value)
                    || NetworkPolicy.allowsFluid(dimension, value);
        }
        if (!type.equals("appeng.api.stacks.AEItemKey")) {
            return true;
        }
        Identifier itemId = itemId(key);
        if (itemId == null) {
            return true;
        }
        return com.wuyulbw.dimensionmanagement.content.ContentPolicyService.allowed(
                dimension,
                itemId,
                com.wuyulbw.dimensionmanagement.content.ContentPolicyService.CATEGORY_ITEMS
        );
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
