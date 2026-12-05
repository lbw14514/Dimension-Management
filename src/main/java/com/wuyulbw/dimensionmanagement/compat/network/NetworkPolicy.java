package com.wuyulbw.dimensionmanagement.compat.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.wuyulbw.dimensionmanagement.config.DimensionConfig;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

public final class NetworkPolicy {
    private NetworkPolicy() {
    }

    public static boolean allowsItem(@Nullable Level level, ItemStack stack) {
        return level == null || allowsItem(level.dimension().identifier(), stack);
    }

    public static boolean allowsItem(@Nullable Identifier dimension, ItemStack stack) {
        if (dimension == null || stack == null || stack.isEmpty()) {
            return true;
        }
        return allowsItem(dimension, stack.getItem());
    }

    public static boolean allowsItem(@Nullable Identifier dimension, Item item) {
        if (dimension == null || item == null) {
            return true;
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(item);
        return id == null || ContentPolicyService.allowed(dimension, id, ContentPolicyService.CATEGORY_ITEMS);
    }

    public static boolean allowsFluid(@Nullable Level level, Fluid fluid) {
        return level == null || allowsFluid(level.dimension().identifier(), fluid);
    }

    public static boolean allowsFluid(@Nullable Identifier dimension, Fluid fluid) {
        if (dimension == null || fluid == null || fluid == Fluids.EMPTY) {
            return true;
        }
        // 原版没有独立流体策略分类，用桶物品近似
        Item bucket = fluid.getBucket();
        return bucket == null || allowsItem(dimension, bucket);
    }

    public static boolean allowsNetwork(@Nullable Level level, String kind) {
        return level == null || allowsNetwork(level.dimension().identifier(), kind);
    }

    public static boolean allowsNetwork(@Nullable Identifier dimension, String kind) {
        if (dimension == null) {
            return true;
        }
        ContentPolicyService active = ContentPolicyService.active();
        if (active != null && active.isSafeMode()) {
            return false;
        }
        DimensionConfig config = RuntimeProfileService.dimension(dimension);
        if (config == null) {
            return true;
        }
        JsonObject isolation = config.isolation();
        if (isolation == null) {
            return true;
        }
        if (!flag(isolation, "network", true)) {
            return false;
        }
        return flag(isolation, "network_" + kind, true);
    }

    private static boolean flag(JsonObject object, String key, boolean fallback) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return element.getAsBoolean();
    }
}
