package greytrade;

import java.util.*;
import dev.ftb.mods.ftblibrary.config.FTBLibraryClientConfig;
import dev.ftb.mods.ftblibrary.sidebar.SidebarButtonManager;
import dev.ftb.mods.ftblibrary.snbt.config.StringSidebarMapValue.SideButtonInfo;
import net.minecraft.client.Minecraft;

public final class Sidebar {
    private static final List<String> IDS=List.of("greytrade:grey","greytrade:north","greytrade:tech");
    private static Set<String> saved=Set.of();
    public static void remember() {
        saved=Set.copyOf(FTBLibraryClientConfig.SIDEBAR_BUTTONS.get().keySet());
    }
    public static void place(boolean restore) {
        var config=FTBLibraryClientConfig.SIDEBAR_BUTTONS.get();
        var buttons=SidebarButtonManager.INSTANCE.getButtonList();
        var used=new HashSet<Integer>();
        config.forEach((key,pos)->{
            if (pos.enabled() && (!IDS.contains(key) || (!restore && saved.contains(key))))
                used.add(pos.yPos()*4+pos.xPos());
        });
        boolean changed=false;
        for (int i=0;i<IDS.size();i++) {
            String id=IDS.get(i);
            for (var b:buttons) {
                var button=b.getSidebarButton();
                if (!button.getId().toString().equals(id)) continue;
                if (!restore) button.addVisibilityCondition(ClientUI::connected);
                if (!restore && saved.contains(id)) continue;
                int cell=Counter.location(used,List.of(9,10,6).get(i));
                used.add(cell);
                b.setEnabled(true);
                b.setGridLocation(cell%4,cell/4);
                config.put(id,SideButtonInfo.at(cell%4,cell/4));
                changed=true;
            }
        }
        if (changed) FTBLibraryClientConfig.save();
    }
    private static void open(int shop) {
        var mc=Minecraft.getInstance();
        if (ClientUI.connected()) mc.setScreen(new ShopScreen(mc.screen,shop));
    }
    public static void grey() { open(0); }
    public static void north() { open(1); }
    public static void tech() { open(2); }
}
