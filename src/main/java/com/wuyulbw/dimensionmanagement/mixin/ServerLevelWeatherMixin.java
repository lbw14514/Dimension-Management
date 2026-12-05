package com.wuyulbw.dimensionmanagement.mixin;

import com.wuyulbw.dimensionmanagement.rules.TimeWeatherService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.WeatherData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {
    @Inject(method = "getWeatherData", at = @At("HEAD"), cancellable = true)
    private void dimensionmanagement$getWeatherData(CallbackInfoReturnable<WeatherData> callback) {
        WeatherData weather = TimeWeatherService.weatherFor((ServerLevel) (Object) this);
        if (weather != null) {
            callback.setReturnValue(weather);
        }
    }
}
