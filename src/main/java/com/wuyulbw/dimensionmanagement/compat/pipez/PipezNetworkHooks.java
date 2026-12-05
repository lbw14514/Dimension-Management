package com.wuyulbw.dimensionmanagement.compat.pipez;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class PipezNetworkHooks {
    private static final Map<Object, Identifier> CONNECTION_DIMENSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private PipezNetworkHooks() {
    }

    public static void bind(Object connection, Level level) {
        if (level != null) {
            CONNECTION_DIMENSIONS.put(connection, level.dimension().identifier());
        }
    }

    public static boolean allows(Object connection, ItemStack stack) {
        Identifier dimension = CONNECTION_DIMENSIONS.get(connection);
        if (dimension == null) {
            return true;
        }
        return NetworkPolicy.allowsNetwork(dimension, "items") && NetworkPolicy.allowsItem(dimension, stack);
    }

    public static boolean allowsKind(Object tileEntity, String kind) {
        Object level = invoke(tileEntity, "getLevel");
        return !(level instanceof Level value) || NetworkPolicy.allowsNetwork(value, kind);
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
