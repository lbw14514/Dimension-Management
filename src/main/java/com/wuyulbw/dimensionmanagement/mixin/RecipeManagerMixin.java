package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {
    /**
     * 三参数入口是合成界面的通用查询：命中被拒配方后不能直接返回 empty，
     * 要在同类型候选里按原版顺序找第一条允许的，否则会连本来能用的配方一起锁死。
     */
    @Inject(
            method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void dimensionmanagement$filterRecipe(
            RecipeType<?> type,
            RecipeInput input,
            Level level,
            CallbackInfoReturnable<Optional<?>> callback
    ) {
        Optional<?> result = callback.getReturnValue();
        if (result != null
                && result.isPresent()
                && result.get() instanceof RecipeHolder<?> holder
                && ContentPolicyService.allowed(level, holder.id().identifier(), "recipes")) {
            return;
        }
        // 命中的配方被拒（内层过滤后可能已是 empty），按原版顺序遍历候选找第一条允许的
        RecipeManager manager = (RecipeManager) (Object) this;
        @SuppressWarnings({"rawtypes", "unchecked"})
        Stream<RecipeHolder<?>> candidates =
                manager.recipeMap().getRecipesFor((RecipeType) type, input, level);
        RecipeHolder<?> firstAllowed = candidates
                .filter(candidate -> ContentPolicyService.allowed(
                        level, candidate.id().identifier(), "recipes"))
                .findFirst()
                .orElse(null);
        callback.setReturnValue(firstAllowed == null ? Optional.empty() : Optional.of(firstAllowed));
    }

    /**
     * 熔炉和切石机走 createCheck/CachedCheck，最终落到下面两个带提示的入口；
     * 提示代表调用方已选定某条配方，这里只过滤，不替换成别的候选，避免改动缓存下来的配方选择。
     * 因此切石机的可选列表仍可能显示被拒配方，属于已知限制。
     */
    @Inject(
            method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/RecipeHolder;)Ljava/util/Optional;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void dimensionmanagement$filterRecipeHint(
            RecipeType<?> type,
            RecipeInput input,
            Level level,
            RecipeHolder<?> hint,
            CallbackInfoReturnable<Optional<?>> callback
    ) {
        filter(level, callback);
    }

    @Inject(
            method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void dimensionmanagement$filterRecipeKey(
            RecipeType<?> type,
            RecipeInput input,
            Level level,
            ResourceKey<?> hint,
            CallbackInfoReturnable<Optional<?>> callback
    ) {
        filter(level, callback);
    }

    private static void filter(Level level, CallbackInfoReturnable<Optional<?>> callback) {
        Optional<?> result = callback.getReturnValue();
        if (result == null || result.isEmpty() || !(result.get() instanceof RecipeHolder<?> holder)) {
            return;
        }
        Identifier id = holder.id().identifier();
        if (!ContentPolicyService.allowed(level, id, "recipes")) {
            callback.setReturnValue(Optional.empty());
        }
    }
}
