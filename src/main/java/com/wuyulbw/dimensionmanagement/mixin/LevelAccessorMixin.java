package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.rules.DimensionRulesService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelAccessor.class)
public interface LevelAccessorMixin {
    @Inject(method = "getDifficulty", at = @At("HEAD"), cancellable = true)
    private void dimensionmanagement$getDifficulty(CallbackInfoReturnable<Difficulty> callback) {
        if (this instanceof ServerLevel level) {
            Difficulty difficulty = DimensionRulesService.difficultyFor(level.dimension().identifier());
            if (difficulty != null) {
                callback.setReturnValue(difficulty);
            }
        }
    }
}
