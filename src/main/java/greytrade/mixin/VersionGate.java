package greytrade.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** 只在核对过字节码的版本安装观察点。 */
public final class VersionGate implements IMixinConfigPlugin {
    private boolean enabled;
    public void onLoad(String pkg) {
        enabled = LoadingModList.get().getMods().stream().anyMatch(m -> m.getModId().equals("lootr")
                && m.getVersion().toString().equals("1.21.1-1.11.38.127"));
        if (!enabled) System.getLogger("greytrade").log(System.Logger.Level.WARNING,
                "Lootr 版本未验证，停用首开发放");
    }
    public boolean shouldApplyMixin(String target, String mixin) { if (mixin.endsWith(".SidebarMixin")) return LoadingModList.get().getMods().stream().anyMatch(m -> m.getModId().equals("ftblibrary") && m.getVersion().toString().equals("2101.1.37"));
        return enabled || mixin.endsWith(".PlayerSave") || mixin.endsWith(".DeathMixin"); }
    public String getRefMapperConfig() { return null; }
    public List<String> getMixins() { return null; }
    public void acceptTargets(Set<String> targets, Set<String> others) {}
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
