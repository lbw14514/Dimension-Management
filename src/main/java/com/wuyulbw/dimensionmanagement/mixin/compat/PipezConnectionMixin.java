package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.PipeTileEntity$Connection", remap = false)
public abstract class PipezConnectionMixin {
    @Inject(
            method = "<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;I)V",
            at = @At("RETURN"),
            remap = false
    )
    private void dimensionmanagement$bind(
            ServerLevel level,
            BlockPos pos,
            Direction direction,
            int distance,
            CallbackInfo callback
    ) {
        PipezNetworkHooks.bind(this, level);
    }
}
