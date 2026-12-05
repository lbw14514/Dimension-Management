package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.rules.DimensionRulesService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(method = "getGameRules", at = @At("HEAD"), cancellable = true)
    private void dimensionmanagement$getGameRules(CallbackInfoReturnable<GameRules> callback) {
        GameRules dimensionRules = DimensionRulesService.rulesFor(
                ((ServerLevel) (Object) this).dimension().identifier()
        );
        if (dimensionRules != null) {
            callback.setReturnValue(dimensionRules);
        }
    }
}
