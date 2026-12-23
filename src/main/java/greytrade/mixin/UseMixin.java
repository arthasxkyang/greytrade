package greytrade.mixin;

import greytrade.Openings;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class UseMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleUseItemOn", at = @At("HEAD"))
    private void greytrade$begin(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        Openings.begin(player, packet);
    }

    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void greytrade$end(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        Openings.end(player, packet);
    }
}
