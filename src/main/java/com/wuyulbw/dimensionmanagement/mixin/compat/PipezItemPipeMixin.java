package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.pipez.PipezNetworkHooks;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.ItemPipeType", remap = false)
public abstract class PipezItemPipeMixin {
    @Inject(
            method = "canInsert(Lnet/minecraft/core/HolderLookup$Provider;Lde/maxhenkel/pipez/blocks/tileentity/PipeTileEntity$Connection;Lnet/minecraft/world/item/ItemStack;Ljava/util/List;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockItem(
            HolderLookup.Provider provider,
            @Coerce Object connection,
            ItemStack stack,
            List<?> filters,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (!PipezNetworkHooks.allows(connection, stack)) {
            callback.setReturnValue(false);
        }
    }
}
