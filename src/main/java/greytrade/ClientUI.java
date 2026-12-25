package greytrade;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@EventBusSubscriber(modid="greytrade",value=Dist.CLIENT)
public final class ClientUI {
    private static ClientPacketListener active;
    private static ShopCatalog catalog;
    static boolean connected() { return catalog!=null && active!=null && active==Minecraft.getInstance().getConnection(); }
    static ShopCatalog catalog() { return catalog; }
    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        active=null;
        catalog=null;
        ClientReveal.reset();
        Channel.discovery=signal->{};
        Channel.receive=(id,page)->{};
    }
    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn e) {
        active=null;
        catalog=null;
        ClientReveal.reset();
        Channel.discovery=signal->{};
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
            else if (connected() && mc.screen instanceof ShopScreen shop) shop.accept(id,page);
        };
        Channel.discovery=signal->{
            if (connected() && link==mc.getConnection()) ClientReveal.accept(mc,signal,catalog);
        };
        PacketDistributor.sendToServer(new Channel.Ask(0,"hello|12"));
    }
}
