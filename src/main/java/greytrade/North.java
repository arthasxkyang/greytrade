package greytrade;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.*;
import com.tacz.guns.api.item.builder.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static greytrade.WorldLedger.check;

/** 只在 TaCZ 已加载时调用。每次交易重新读取当前枪包。 */
final class North {
    static ItemStack attachment(String key) {
        var id = ResourceLocation.parse(key);
        TimelessAPI.getCommonAttachmentIndex(id).orElseThrow();
        var stack = AttachmentItemBuilder.create().setId(id).setCount(1).build();
        var part = IAttachment.getIAttachmentOrNull(stack);
        check(stack.getCount()==1 && stack.getMaxStackSize()==1 && id.equals(part.getAttachmentId(stack))
                && part.getType(stack).name().equals(Market.TECH.get(key).slot().name()));
        return stack;
    }

    static ItemStack make(ServerPlayer p, String key, BundledCatalog.Quote q) {
        return make(p.registryAccess(),key,q);
    }

    static ItemStack make(net.minecraft.core.RegistryAccess registries, String key, BundledCatalog.Quote q) {
        var id = ResourceLocation.parse(key);
        if (q.kind()==BundledCatalog.Kind.AMMO) {
            int limit = TimelessAPI.getCommonAmmoIndex(id).orElseThrow().getStackSize();
            var stack = AmmoItemBuilder.create().setId(id).setCount(1).build();
            check(stack.getCount()==1 && id.equals(IAmmo.getIAmmoOrNull(stack).getAmmoId(stack))
                    && limit==Market.SAMPLES.get(key).limit() && limit==stack.getMaxStackSize() && limit>=q.count());
            return stack;
        }
        var index = TimelessAPI.getCommonGunIndex(id).orElseThrow();
        var data = index.getGunData();
        var mode = data.getFireModeSet().getFirst();
        check(data.getAmmoId().toString().equals(q.ammo()) && index.getType().equalsIgnoreCase(q.level().type().name()));
        var ammo = make(registries,q.ammo(),Market.NORTH.get(q.ammo()));
        var stack = GunItemBuilder.create().setId(id).setCount(1).setAmmoCount(0).setAmmoInBarrel(false)
                .setFireMode(mode).setHeatData(data.hasHeatData()).build(registries);
        var gun = IGun.getIGunOrNull(stack);
        // r7 的 build 路径未写入热量标签。
        if (data.hasHeatData()) {
            gun.setHeatAmount(stack,0);
            gun.setOverheatLocked(stack,false);
            check(gun.getHeatAmount(stack)==0 && !gun.isOverheatLocked(stack));
        }
        check(stack.getCount()==1 && stack.getMaxStackSize()==1 && id.equals(gun.getGunId(stack))
                && gun.getCurrentAmmoCount(stack)==0 && !gun.hasBulletInBarrel(stack)
                && gun.getFireMode(stack)==mode && gun.hasHeatData(stack)==data.hasHeatData()
                && IAmmo.getIAmmoOrNull(ammo).isAmmoOfGun(stack,ammo));
        return stack;
    }
}
