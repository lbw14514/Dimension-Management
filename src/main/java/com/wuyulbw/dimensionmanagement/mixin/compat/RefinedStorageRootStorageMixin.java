package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.refinedstorage.RefinedStorageNetworkHooks;
import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl", remap = false)
public abstract class RefinedStorageRootStorageMixin {
    @Inject(method = "insert", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockInsert(
            @Coerce Object resource,
            long amount,
            @Coerce Object action,
            @Coerce Object actor,
            CallbackInfoReturnable<Long> callback
    ) {
        if (!RefinedStorageNetworkHooks.allows(this, resource)) {
            callback.setReturnValue(0L);
        }
    }

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockExtract(
            @Coerce Object resource,
            long amount,
            @Coerce Object action,
            @Coerce Object actor,
            CallbackInfoReturnable<Long> callback
    ) {
        if (!RefinedStorageNetworkHooks.allows(this, resource)) {
            callback.setReturnValue(0L);
        }
    }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockGet(
            @Coerce Object resource,
            CallbackInfoReturnable<Long> callback
    ) {
        if (!RefinedStorageNetworkHooks.allows(this, resource)) {
            callback.setReturnValue(0L);
        }
    }

    @Inject(method = "contains", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockContains(
            @Coerce Object resource,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (!RefinedStorageNetworkHooks.allows(this, resource)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "getAll", at = @At("RETURN"), cancellable = true, remap = false)
    private void dimensionmanagement$filterAll(CallbackInfoReturnable<Collection<?>> callback) {
        callback.setReturnValue(RefinedStorageNetworkHooks.filterAll(this, callback.getReturnValue()));
    }
}
