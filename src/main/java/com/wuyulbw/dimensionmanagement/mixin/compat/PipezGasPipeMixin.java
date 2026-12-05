package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.GasPipeType", remap = false)
public abstract class PipezGasPipeMixin {
    @Inject(
            method = "tick(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockGas(@Coerce Object tileEntity, CallbackInfo callback) {
        if (!PipezNetworkHooks.allowsKind(tileEntity, "chemical")) {
            callback.cancel();
        }
    }
}
