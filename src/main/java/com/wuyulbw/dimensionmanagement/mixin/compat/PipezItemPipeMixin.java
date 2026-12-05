package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// 注入过滤谓词的最终返回值，不能拦 canInsert：调用方会把结果和过滤模式做异或
@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.ItemPipeType", remap = false)
public abstract class PipezItemPipeMixin {
    @Inject(
            method = "lambda$insertOrdered$0(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;"
                    + "Lde/maxhenkel/pipez/blocks/tileentity/PipeTileEntity$Connection;"
                    + "Lnet/minecraft/core/Direction;"
                    + "Lnet/neoforged/neoforge/transfer/item/ItemResource;)Z",
            at = @At("RETURN"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockOrdered(
            @Coerce Object pipe,
            @Coerce Object connection,
            Direction direction,
            ItemResource resource,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (callback.getReturnValueZ() && !PipezNetworkHooks.allows(connection, resource.toStack())) {
            callback.setReturnValue(false);
        }
    }

    @Inject(
            method = "lambda$insertEqually$0(Lde/maxhenkel/pipez/blocks/tileentity/PipeLogicTileEntity;"
                    + "Lde/maxhenkel/pipez/blocks/tileentity/PipeTileEntity$Connection;"
                    + "Lnet/minecraft/core/Direction;"
                    + "Lnet/neoforged/neoforge/transfer/item/ItemResource;)Z",
            at = @At("RETURN"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockEqually(
            @Coerce Object pipe,
            @Coerce Object connection,
            Direction direction,
            ItemResource resource,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (callback.getReturnValueZ() && !PipezNetworkHooks.allows(connection, resource.toStack())) {
            callback.setReturnValue(false);
        }
    }
}
