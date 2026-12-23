package greytrade.mixin;

import greytrade.Openings;
import net.minecraft.server.level.ServerPlayer;
import noobanidus.mods.lootr.common.api.MenuBuilder;
import noobanidus.mods.lootr.common.api.data.ILootrInfoProvider;
import noobanidus.mods.lootr.common.impl.DefaultLootrAPIImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DefaultLootrAPIImpl.class)
abstract class OpenMixin {
    @Inject(method = "handleProviderOpen", at = @At("RETURN"))
    private void greytrade$opened(ILootrInfoProvider info, ServerPlayer player, MenuBuilder builder,
            boolean flag, CallbackInfo ci) {
        Openings.opened(info, player);
    }
}
