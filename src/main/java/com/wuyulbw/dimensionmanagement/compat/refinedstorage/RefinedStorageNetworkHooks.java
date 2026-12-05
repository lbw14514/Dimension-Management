package com.wuyulbw.dimensionmanagement.compat.refinedstorage;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

public final class RefinedStorageNetworkHooks {
    private static final Map<Object, Identifier> STORAGE_DIMENSIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private RefinedStorageNetworkHooks() {
    }

    public static void bindStorage(Object storage, Object container) {
        Object position = invoke(container, "getPosition");
        Object dimensionKey = invoke(position, "dimension");
        Object location = invoke(dimensionKey, "identifier");
        if (location == null) {
            location = invoke(dimensionKey, "location");
        }
        if (location instanceof Identifier id) {
            STORAGE_DIMENSIONS.put(storage, id);
        }
    }

    public static boolean allows(Object storage, @Nullable Object resource) {
        Identifier dimension = STORAGE_DIMENSIONS.get(storage);
        if (dimension == null || resource == null) {
            return true;
        }
        String type = resource.getClass().getName();
        if (type.equals("com.refinedmods.refinedstorage.common.support.resource.FluidResource")) {
            if (!NetworkPolicy.allowsNetwork(dimension, "fluid")) {
                return false;
            }
            Object fluid = invoke(resource, "fluid");
            return !(fluid instanceof net.minecraft.world.level.material.Fluid value)
                    || NetworkPolicy.allowsFluid(dimension, value);
        }
        if (!type.equals("com.refinedmods.refinedstorage.common.support.resource.ItemResource")) {
            return true;
        }
        if (!NetworkPolicy.allowsNetwork(dimension, "items")) {
            return false;
        }
        Identifier itemId = itemId(resource);
        return itemId == null || ContentPolicyService.allowed(
                dimension,
                itemId,
                ContentPolicyService.CATEGORY_ITEMS
        );
    }

    public static Collection<?> filterAll(Object storage, @Nullable Collection<?> resources) {
        if (resources == null || resources.isEmpty() || !STORAGE_DIMENSIONS.containsKey(storage)) {
            return resources;
        }
        ArrayList<Object> filtered = new ArrayList<>(resources.size());
        for (Object resourceAmount : resources) {
            Object resource = invoke(resourceAmount, "resource");
            if (allows(storage, resource)) {
                filtered.add(resourceAmount);
            }
        }
        return filtered;
    }

    @Nullable
    private static Identifier itemId(Object resource) {
        Object item = invoke(resource, "item");
        if (!(item instanceof Item value)) {
            return null;
        }
        return BuiltInRegistries.ITEM.getKey(value);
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
