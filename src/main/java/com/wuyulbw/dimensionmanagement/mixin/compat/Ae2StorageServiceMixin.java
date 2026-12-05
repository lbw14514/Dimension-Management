package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.ae2.Ae2NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "appeng.me.service.StorageService", remap = false)
public abstract class Ae2StorageServiceMixin {
    @Inject(method = "addNode", at = @At("TAIL"), remap = false)
    private void dimensionmanagement$bindStorage(
            @Coerce Object node,
            @Coerce Object savedData,
            CallbackInfo callback
    ) {
        Ae2NetworkHooks.bindStorage(this, node);
    }
}
