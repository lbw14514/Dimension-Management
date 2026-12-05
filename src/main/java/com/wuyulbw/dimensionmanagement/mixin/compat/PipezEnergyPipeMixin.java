package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.EnergyPipeType", remap = false)
public abstract class PipezEnergyPipeMixin {
    @Inject(
            method = "tick(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockEnergy(@Coerce Object tileEntity, CallbackInfo callback) {
        if (!PipezNetworkHooks.allowsKind(tileEntity, "energy")) {
            callback.cancel();
        }
    }
}
