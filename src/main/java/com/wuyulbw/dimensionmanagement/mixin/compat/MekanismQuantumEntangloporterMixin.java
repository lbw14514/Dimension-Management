package com.wuyulbw.dimensionmanagement.mixin.compat;

import com.wuyulbw.dimensionmanagement.compat.network.NetworkPolicy;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.tile.TileEntityQuantumEntangloporter", remap = false)
public abstract class MekanismQuantumEntangloporterMixin {
    // 只拦服务端 tick 的总开关。26.1.2 没有稳定的能力层 hook，外部管道或自动化直接调用
    // 量子纠缠器暴露的能量/气体/物品能力时仍可能绕过 isolation.network，这是已知限制。
    // 不为它引入反射式能力注入，避免版本变化导致启动崩溃。
    @Inject(
            method = "onUpdateServer(Lnet/minecraft/server/level/ServerLevel;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private void dimensionmanagement$blockGlobalNetwork(
            ServerLevel level,
            CallbackInfoReturnable<Boolean> callback
    ) {
        if (!NetworkPolicy.allowsNetwork(level, "all")) {
            callback.setReturnValue(false);
        }
    }
}
