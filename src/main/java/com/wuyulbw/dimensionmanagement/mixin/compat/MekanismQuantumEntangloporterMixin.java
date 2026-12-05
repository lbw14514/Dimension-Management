package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.tile.TileEntityQuantumEntangloporter", remap = false)
public abstract class MekanismQuantumEntangloporterMixin {
    @Inject(
            method = "onUpdateServer(Lnet/minecraft/server/level/ServerLevel;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockGlobalNetwork(
            ServerLevel level,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (!NetworkPolicy.allowsNetwork(level, "all")) {
            callback.setReturnValue(false);
        }
    }
}
