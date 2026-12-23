package greytrade.mixin;

import greytrade.Trips;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class DeathMixin {
    // 只观察完整走完的死亡流程，跳过 NeoForge 取消死亡的提前返回。
    @Inject(method = "die", at = @At("TAIL"), require = 1)
    private void greytrade$death(DamageSource source, CallbackInfo ci) {
        Trips.death((ServerPlayer)(Object)this);
    }
}
