package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// EnergyPipeType.tick 是空方法，真实传输走 pullEnergy 和 receive
@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.EnergyPipeType", remap = false)
public abstract class PipezEnergyPipeMixin {
    @Inject(
            method = "pullEnergy(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockPull(
            @Coerce Object tileEntity,
            Direction direction,
            CallbackInfo callback
    ) {
        if (!PipezNetworkHooks.allowsKind(tileEntity, "energy")) {
            callback.cancel();
        }
    }

    @Inject(
            method = "receive(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;"
                    + "Lnet/minecraft/core/Direction;I"
                    + "Lnet/neoforged/neoforge/transfer/transaction/TransactionContext;)I",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockReceive(
            @Coerce Object tileEntity,
            Direction direction,
            int amount,
            @Coerce Object transaction,
            CallbackInfoReturnable<Integer> callback
    ) {
        if (!PipezNetworkHooks.allowsKind(tileEntity, "energy")) {
            callback.setReturnValue(0);
        }
    }
}
