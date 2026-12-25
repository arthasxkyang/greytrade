package greytrade;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class FindSounds {
    private static final Map<String,Supplier<SoundEvent>> SOUNDS=new HashMap<>();
    private FindSounds() {}

    static void register(IEventBus bus) {
        var sounds=DeferredRegister.create(Registries.SOUND_EVENT,"greytrade");
        for (int i=0;i<6;i++) {
            for (boolean result:new boolean[]{false,true}) {
                String key=Reveal.sound(i,result);
                var id=ResourceLocation.fromNamespaceAndPath("greytrade",key);
                SOUNDS.put(key,sounds.register(key,()->SoundEvent.createFixedRangeEvent(id,16.0f)));
            }
        }
        sounds.register(bus);
    }

    static SoundEvent get(int tier, boolean result) {
        return SOUNDS.get(Reveal.sound(tier,result)).get();
    }
}
