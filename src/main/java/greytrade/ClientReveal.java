package greytrade;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** 客户端只绘制和播放。早关、超时或丢失界面均不会发出领取请求。 */
@EventBusSubscriber(modid="greytrade",value=Dist.CLIENT)
public final class ClientReveal {
    private static ClientReveal current;
    private final Reveal start;
    private final long began=System.nanoTime();
    private final ChestMenu menu;
    private SoundInstance sound;
    private Reveal result;
    private long shown;
    private boolean notified;
    private ItemStack icon=ItemStack.EMPTY;
    private String name="";
    private long price;

    private ClientReveal(Minecraft mc,Reveal start) {
        this.start=start;
        menu=start.status()==Reveal.Status.SEARCHING && mc.player!=null && mc.player.containerMenu instanceof ChestMenu chest
                && chest.containerId==start.menuId()?chest:null;
    }

    private boolean visible(Minecraft mc) {
        return menu!=null && mc.player!=null && mc.player.containerMenu==menu
                && mc.screen instanceof AbstractContainerScreen<?> screen && screen.getMenu()==menu;
    }

    private void stopSound() {
        if (sound!=null) {
            Minecraft.getInstance().getSoundManager().stop(sound);
            sound=null;
        }
    }

    private void play(Minecraft mc,boolean reveal) {
        stopSound();
        var event=FindSounds.get(start.tier(),reveal);
        sound=new SimpleSoundInstance(event.getLocation(),SoundSource.PLAYERS,1.0f,1.0f,
                SoundInstance.createUnseededRandom(),false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
        mc.getSoundManager().play(sound);
    }

    static void reset() {
        if (current!=null) current.stopSound();
        current=null;
    }

    // 揭晓瞬间关闭或屏幕没有可用空位时，回执只提示一次；待入包已有服务端文字说明。
    private void fallback(Minecraft mc) {
        if (notified || result==null) return;
        notified=true;
        if (mc.screen!=null && result.status()!=Reveal.Status.STORED) return;
        var summary=Component.literal(Reveal.color(result.tier())+"色 · "+name+" · 回收价 "
                +price+" G · "+result.status().label);
        if (mc.screen==null) mc.gui.setOverlayMessage(summary,false);
        else mc.gui.getChat().addMessage(summary);
    }

    static void accept(Minecraft mc,Reveal signal,ShopCatalog catalog) {
        if (signal.status()==Reveal.Status.SEARCHING) {
            if (current!=null && current.start.request().equals(signal.request())) return;
            if (current!=null) {
                current.fallback(mc);
                // 连开下一箱时让上一次红色揭晓的余响自然结束，其他声音不叠加。
                if (current.result==null || current.result.tier()!=Reveal.tier("红")) current.stopSound();
            }
            current=new ClientReveal(mc,signal);
            if (current.visible(mc)) current.play(mc,false);
            return;
        }
        // 握手可能刚好在搜寻途中完成。没有开始通知时只报结果，不绑定当前箱子。
        if (current==null) current=new ClientReveal(mc,signal);
        else if (current.result!=null || !signal.completes(current.start)) return;
        var view=current;
        var find=catalog.prices.data().loot().items().stream()
                .filter(f->f.id().equals(signal.itemId()) && f.color().equals(Reveal.color(signal.tier())))
                .findFirst().orElse(null);
        if (find==null) { reset(); return; }
        view.result=signal;
        view.shown=System.nanoTime();
        view.icon=FindItems.stack(find,1);
        view.price=find.credits();
        view.name=view.icon.getHoverName().getString();
        view.play(mc,true);
        if (!view.visible(mc)) view.fallback(mc);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var view=current;
        if (view==null) return;
        long now=System.nanoTime();
        if (!ClientUI.connected() || (view.result==null ? now-view.began>30_000_000_000L : now-view.shown>8_000_000_000L))
            reset();
        else if (!view.visible(Minecraft.getInstance())) {
            if (view.result==null) view.stopSound();
            else view.fallback(Minecraft.getInstance());
        }
    }

    @SubscribeEvent
    public static void overlay(ScreenEvent.Render.Post e) {
        var view=current;
        if (view==null || !view.visible(Minecraft.getInstance())
                || !(e.getScreen() instanceof AbstractContainerScreen<?> screen) || screen.getMenu()!=view.menu) return;
        long now=System.nanoTime();
        boolean drawn=RevealPainter.draw(e.getGuiGraphics(),screen,view.start.tier(),(now-view.began)/1_000_000L,
                view.result==null?-1:(now-view.shown)/1_000_000L,view.icon,view.name,view.price,
                view.result==null?"":view.result.status().label);
        if (view.result!=null) {
            if (!drawn) view.fallback(Minecraft.getInstance());
            else if (now-view.shown>=700_000_000L) view.notified=true;
        }
    }
}
