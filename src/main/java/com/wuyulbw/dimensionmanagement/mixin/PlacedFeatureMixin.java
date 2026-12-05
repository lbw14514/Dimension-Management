package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlacedFeature.class)
public abstract class PlacedFeatureMixin {
    @Inject(method = "placeWithContext", at = @At("HEAD"), cancellable = true)
    private void dimensionmanagement$filterFeature(
            PlacementContext context,
            RandomSource random,
            BlockPos origin,
            CallbackInfoReturnable<Boolean> callback
    ) {
        ServerLevel level = context.getLevel().getLevel();
        Identifier featureId = level.registryAccess()
                .lookupOrThrow(Registries.PLACED_FEATURE)
                .getKey((PlacedFeature) (Object) this);
        if (featureId != null && !ContentPolicyService.allowed(level, featureId, "features")) {
            callback.setReturnValue(false);
            return;
        }

        Identifier biomeId = context.getLevel().getBiome(origin).unwrapKey()
                .map(key -> key.identifier())
                .orElse(null);
        if (biomeId != null && !ContentPolicyService.allowed(level, biomeId, "biomes")) {
            callback.setReturnValue(false);
        }
    }
}
