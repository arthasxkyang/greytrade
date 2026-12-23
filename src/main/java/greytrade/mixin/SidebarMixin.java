package greytrade.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="dev.ftb.mods.ftblibrary.sidebar.SidebarButtonManager",remap=false)
public abstract class SidebarMixin {
    private static final String APPLY="apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V";
    @Inject(method=APPLY,at=@At("HEAD"))
    private void greytrade$remember(CallbackInfo ci) { greytrade.Sidebar.remember(); }
    @Inject(method=APPLY,at=@At("RETURN"))
    private void greytrade$place(CallbackInfo ci) { greytrade.Sidebar.place(false); }
}
