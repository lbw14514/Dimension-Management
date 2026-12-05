package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import java.util.Optional;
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
        filter(level, callback);
    }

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
