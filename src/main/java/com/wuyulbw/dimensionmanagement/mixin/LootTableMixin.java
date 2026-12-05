package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.function.Consumer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LootTable.class)
public abstract class LootTableMixin {
    @Inject(
            method = "getRandomItems(Lnet/minecraft/world/level/storage/loot/LootContext;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void dimensionmanagement$filterLoot(
            LootContext context,
            CallbackInfoReturnable<ObjectArrayList<ItemStack>> callback
    ) {
        if (denied(context)) {
            callback.setReturnValue(new ObjectArrayList<>());
        }
    }

    @Inject(
            method = "getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void dimensionmanagement$filterRawLoot(
            LootContext context,
            Consumer<ItemStack> output,
            CallbackInfo callback
    ) {
        if (denied(context)) {
            callback.cancel();
        }
    }

    private boolean denied(LootContext context) {
        Identifier id = ((LootTable) (Object) this).getLootTableId();
        return id != null && !ContentPolicyService.allowed(context.getLevel(), id, "loot");
    }
}
