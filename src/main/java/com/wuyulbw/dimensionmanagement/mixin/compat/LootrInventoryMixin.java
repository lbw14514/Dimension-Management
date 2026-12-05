package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.lootr.LootrNetworkHooks;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "noobanidus.mods.lootr.common.data.LootrInventory", remap = false)
public abstract class LootrInventoryMixin {
    @Inject(method = "setItem", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimensionmanagement$blockSetItem(int index, ItemStack stack, CallbackInfo callback) {
        if (!LootrNetworkHooks.allows(this, stack)) {
            callback.cancel();
        }
    }

    @Inject(method = "setLootrSavedData", at = @At("RETURN"), remap = false)
    private void dimensionmanagement$sanitize(@Coerce Object savedData, CallbackInfo callback) {
        LootrNetworkHooks.sanitize(this);
    }
}
