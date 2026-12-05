package com.wuyulbw.dimensionmanagement.compat.lootr;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class LootrNetworkHooks {
    // 用弱引用缓存库存维度，避免 Lootr 库存对象被长期强引用
    private static final Map<Object, Identifier> DIMENSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private LootrNetworkHooks() {
    }

    public static boolean allows(Object inventory, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return true;
        }
        Identifier dimension = dimension(inventory);
        return dimension == null || NetworkPolicy.allowsItem(dimension, stack);
    }

    public static void sanitize(Object inventory) {
        Identifier dimension = dimension(inventory);
        if (dimension == null) {
            return;
        }
        Object contents = invoke(inventory, "getInventoryContents");
        if (!(contents instanceof List<?> list)) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<ItemStack> stacks = (List<ItemStack>) list;
        for (int index = 0; index < stacks.size(); index++) {
            ItemStack stack = stacks.get(index);
            if (!stack.isEmpty() && !NetworkPolicy.allowsItem(dimension, stack)) {
                stacks.set(index, ItemStack.EMPTY);
            }
        }
    }

    @Nullable
    private static Identifier dimension(Object inventory) {
        Identifier cached = DIMENSIONS.get(inventory);
        if (cached != null) {
            return cached;
        }
        Object store = invoke(inventory, "getInventoryStore");
        Object data = invoke(store, "getData");
        Object dimensionKey = invoke(data, "getDataDimension");
        Object location = invoke(dimensionKey, "identifier");
        if (location == null) {
            location = invoke(dimensionKey, "location");
        }
        if (location instanceof Identifier id) {
            DIMENSIONS.put(inventory, id);
            return id;
        }
        return null;
    }

    @Nullable
    private static Object invoke(Object target, String name) {
        if (target == null) {
            return null;
        }
        Method method = METHODS.computeIfAbsent(target.getClass().getName() + "#" + name, key -> {
            Class<?> type = target.getClass();
            while (type != null) {
                try {
                    Method found = type.getDeclaredMethod(name);
                    found.setAccessible(true);
                    return found;
                } catch (NoSuchMethodException ignored) {
                    for (Class<?> iface : type.getInterfaces()) {
                        try {
                            Method found = iface.getDeclaredMethod(name);
                            found.setAccessible(true);
                            return found;
                        } catch (NoSuchMethodException ignoredInterface) {
                            // 继续找父类型
                        }
                    }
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
