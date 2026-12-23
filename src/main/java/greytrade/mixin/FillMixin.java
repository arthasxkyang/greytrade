package greytrade.mixin;

import greytrade.Openings;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import noobanidus.mods.lootr.common.api.data.DefaultLootFiller;
import noobanidus.mods.lootr.common.api.data.ILootrInfoProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DefaultLootFiller.class)
abstract class FillMixin {
    @Inject(method = "performFill", at = @At("RETURN"))
    private static void greytrade$filled(ILootrInfoProvider info, Player player, ResourceKey<LootTable> key,
            LootTable table, Container inventory, LootParams params, long seed, CallbackInfo ci) {
        Openings.filled(info, player, key, table, inventory);
    }
}
