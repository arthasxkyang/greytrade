package greytrade;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@EventBusSubscriber(modid="greytrade",value=Dist.CLIENT)
public final class ClientUI {
    private static ClientPacketListener active;
    private static ShopCatalog catalog;
    private static String award="";
    private static long until;
    static boolean connected() { return catalog!=null && active!=null && active==Minecraft.getInstance().getConnection(); }
    static ShopCatalog catalog() { return catalog; }
    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        active=null;
        catalog=null;
        award="";
        Channel.receive=(id,page)->{};
    }
    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn e) {
        active=null;
        catalog=null;
        award="";
        Channel.receive=(id,page)->{};
        var mc=Minecraft.getInstance();
        var link=mc.getConnection();
        if (link==null || !NetworkRegistry.hasChannel(link,Channel.Ask.TYPE.id())) return;
        Channel.receive=(id,page)->{
            if (link!=mc.getConnection()) return;
            if (id==0 && page.type().equals("hello")) {
                try {
                    catalog=ShopCatalog.sync(page);
                    active=link;
                } catch (java.io.IOException | RuntimeException ex) {
                    active=null; catalog=null;
                    com.mojang.logging.LogUtils.getLogger().warn("商店目录同步失败",ex);
                    mc.gui.getChat().addMessage(Component.literal("归航贸易 · 价格同步失败，请重新连接服务器。"));
                }
            } else if (id==0 && page.type().equals("error")) {
                mc.gui.getChat().addMessage(Component.literal("归航贸易 · "+page.text()));
            } else if (connected() && id==0 && page.type().equals("public_crate")) {
                // 右键箱子后玩家可能已经切入别的界面，迟到的开箱通知不能覆盖现有操作。
                if (mc.screen==null && mc.level!=null && mc.player!=null && mc.player.isAlive())
                    mc.setScreen(new ShopScreen(page));
            }
            else if (connected() && page.type().equals("award")) {
                award=page.text();
                until=System.currentTimeMillis()+8000;
            } else if (connected() && id==0 && page.type().equals("delivery")) {
                award=page.text();
                until=System.currentTimeMillis()+6000;
                if(mc.screen instanceof ShopScreen shop)shop.accept(id,page);
            } else if (connected() && mc.screen instanceof ShopScreen shop) shop.accept(id,page);
        };
        PacketDistributor.sendToServer(new Channel.Ask(0,"hello|10"));
    }
    @SubscribeEvent
    public static void overlay(ScreenEvent.Render.Post e) {
        if (!connected() || award.isEmpty() || System.currentTimeMillis()>until ||
                !(e.getScreen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) return;
        var font=Minecraft.getInstance().font;
        int x=(e.getScreen().width-font.width(award))/2;
        int y=e.getScreen().height-14;
        e.getGuiGraphics().fill(x-4,y-2,x+font.width(award)+4,y+11,0xef132126);
        e.getGuiGraphics().drawString(font,Component.literal(award),x,y,0xffe6a3);
    }
}
