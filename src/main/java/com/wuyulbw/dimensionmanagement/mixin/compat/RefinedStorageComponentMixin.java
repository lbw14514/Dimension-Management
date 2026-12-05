package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.refinedstorage.RefinedStorageNetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.refinedmods.refinedstorage.api.network.impl.storage.StorageNetworkComponentImpl", remap = false)
public abstract class RefinedStorageComponentMixin {
    @Inject(method = "onContainerAdded", at = @At("HEAD"), remap = false)
    private void dimensionmanagement$bindStorage(@Coerce Object container, CallbackInfo callback) {
        RefinedStorageNetworkHooks.bindStorage(this, container);
    }
}
