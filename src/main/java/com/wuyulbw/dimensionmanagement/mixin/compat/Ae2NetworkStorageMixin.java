package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.ae2.Ae2NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "appeng.me.storage.NetworkStorage", remap = false)
public abstract class Ae2NetworkStorageMixin {
    @Inject(method = "insert", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockInsert(
            @Coerce Object what,
            long amount,
            @Coerce Object mode,
            @Coerce Object source,
            CallbackInfoReturnable<Long> callback
    ) {
        if (!Ae2NetworkHooks.allowsInsert(this, what, source)) {
            callback.setReturnValue(0L);
        }
    }

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockExtract(
            @Coerce Object what,
            long amount,
            @Coerce Object mode,
            @Coerce Object source,
            CallbackInfoReturnable<Long> callback
    ) {
        if (!Ae2NetworkHooks.allowsExtract(this, what, source)) {
            callback.setReturnValue(0L);
        }
    }

    @Inject(method = "getAvailableStacks", at = @At("RETURN"), remap = false)
    private void dimensionmanagement$filterAvailable(@Coerce Object out, CallbackInfo callback) {
        Ae2NetworkHooks.filterAvailable(this, out);
    }
}
