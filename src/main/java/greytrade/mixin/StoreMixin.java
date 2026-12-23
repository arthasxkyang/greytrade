package greytrade.mixin;

import greytrade.Openings;
import net.minecraft.server.level.ServerPlayer;
import noobanidus.mods.lootr.common.api.data.ILootrInfoProvider;
import noobanidus.mods.lootr.common.api.data.LootFiller;
import noobanidus.mods.lootr.common.data.LootrInventory;
import noobanidus.mods.lootr.common.data.LootrSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LootrSavedData.class)
abstract class StoreMixin {
    @Inject(method = "createInventory(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;"
            + "Lnet/minecraft/server/level/ServerPlayer;Lnoobanidus/mods/lootr/common/api/data/LootFiller;)"
            + "Lnoobanidus/mods/lootr/common/data/LootrInventory;", at = @At("RETURN"))
    private void greytrade$stored(ILootrInfoProvider info, ServerPlayer player, LootFiller filler,
            CallbackInfoReturnable<LootrInventory> ci) {
        Openings.stored(info, player, (LootrSavedData)(Object)this, ci.getReturnValue());
    }
}
