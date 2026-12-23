package greytrade;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static greytrade.Counter.*;

final class ShopScreen extends Screen {
    private static final String[] STORES={"格雷商行","北方兵器","泰克改枪店"};
    private static final String[][] TABS={{"回收","待撤","图鉴","供货"},{"枪械","弹药","会员","扩展"},{"配件"}};
    private static String lastGun="手枪";
    private record View(int shop,int tab,String query,int page,boolean affordable) {}
    private final Deque<View> history=new ArrayDeque<>();
    private final Screen parent;
    private int shop,tab,page,left,w,scroll;
    private String query="";
    private boolean affordable,waiting;
    private static long sequence;
    private long deadline, pending;
    private int requestedSize;
    private EditBox box;
    private Page response;
    ShopScreen(Screen parent,int shop) {
        super(Component.literal("归航贸易"));
        this.parent=parent;
        this.shop=shop;
        if (shop==1) query=lastGun;
    }
    public boolean isPauseScreen() { return false; }
    private boolean listing() { return response!=null && response.type().equals("page"); }
    private void send(String request) {
        if (waiting || !ClientUI.connected()) return;
        waiting=true;
        pending=++sequence;
        requestedSize=capacity(height);
        deadline=System.currentTimeMillis()+5000;
        PacketDistributor.sendToServer(new Channel.Ask(pending,request));
    }
    private void refresh() {
        send("page|"+TABS[shop][tab]+"|"+page+"|"+capacity(height)+"|"+(affordable?1:0)+"|"+query);
    }
    protected void init() {
        w=Math.min(480,width-12);
        left=(width-w)/2;
        if (response==null || listing()) refresh();
        else if (!waiting) controls();
    }
    public void tick() {
        if (!ClientUI.connected()) { minecraft.setScreen(null); return; }
        if (waiting && System.currentTimeMillis()>deadline)
            accept(pending,Page.note("error","响应超时，请刷新并核对账户。请勿重复下单。"));
    }
    void accept(long id,Page next) {
        if (!waiting || pending!=id) return;
        waiting=false;
        scroll=0;
        response=next;
        if (listing() && requestedSize!=capacity(height)) { refresh(); return; }
        if (listing() && page>=next.pages()) { page=next.pages()-1; refresh(); return; }
        controls();
    }
    private void button(int x,int y,int size,String text,Runnable run) {
        String shown=font.width(text)>size-8 ? font.plainSubstrByWidth(text,size-20)+"…" : text;
        var b=Button.builder(Component.literal(shown),ignored->{ if (!waiting) run.run(); })
                .bounds(left+x,y,size,18).build();
        if (!shown.equals(text)) b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(text)));
        addRenderableWidget(b);
    }
    private void jump(int target,int category,String term) {
        if (history.size()==16) history.removeLast();
        history.push(new View(shop,tab,query,page,affordable));
        shop=target; tab=category; query=term; page=0; affordable=false;
        refresh();
    }
    private void search() {
        query=box.getValue().strip();
        if (shop==1 && tab==0) lastGun=query;
        page=0;
        refresh();
    }
    private void controls() {
        clearWidgets();
        box=null;
        int bottom=height-23;
        button(0,bottom,50,"返回",this::onClose);
        button(w-54,bottom,54,"背包",()->minecraft.setScreen(parent));
        if (!listing()) {
            if (response.type().equals("view")) button(w/2-36,bottom,72,"确认成交",()->send("confirm|"+response.token()));
            else if (shop==1) button(w/2-36,bottom,72,"格雷许可",()->jump(0,3,"northern_permit"));
            int n=lines().size();
            if (n>visible()) {
                button(w-24,30,24,"↑",()->scroll=Math.max(0,scroll-visible()));
                button(w-24,bottom-22,24,"↓",()->scroll=Math.min(n-visible(),scroll+visible()));
            }
            return;
        }
        int third=w/3;
        for (int i=0;i<3;i++) {
            int index=i;
            button(i*third,4,third-2,(shop==i?"◆ ":"")+STORES[i],()->jump(index,0,index==1?lastGun:""));
        }
        int step=w/5;
        for (int i=0;i<TABS[shop].length;i++) {
            int index=i;
            button(i*step,48,step-2,(tab==i?"· ":"")+TABS[shop][i],()->{
                tab=index; query=shop==1 && tab==0?lastGun:""; page=0; refresh();
            });
        }
        if (shop==0) button(step*4,48,step,"交货",()->send("deliver"));
        if (shop==1) button(step*4,48,step,"买许可",()->jump(0,3,"northern_permit"));
        if (shop==2) button(step,48,step*2,"余额筛选 "+(affordable?"开":"关"),()->{ affordable=!affordable; page=0; refresh(); });
        box=new EditBox(font,left+2,70,w-108,16,Component.literal("搜索"));
        box.setMaxLength(64);
        box.setFilter(s->!s.contains("|"));
        box.setHint(Component.literal("名称 / ID / 枪型 / T档"));
        box.setValue(query);
        addRenderableWidget(box);
        button(w-102,69,50,"搜索",this::search);
        button(w-50,69,50,"重置",()->{ box.setValue(""); affordable=false; search(); });
        for (int i=0;i<response.labels().size();i++) {
            int index=i;
            button(0,90+21*i,w,response.labels().get(i),()->send("view|"+index));
        }
        button(53,bottom,36,"上页",()->{ if (page>0) { page--; refresh(); } });
        button(w-93,bottom,36,"下页",()->{ if (page+1<response.pages()) { page++; refresh(); } });
        button(w/2-36,bottom,72,"恢复店位",()->Sidebar.place(true));
    }
    private int visible() { return Math.max(1,(height-58)/11); }
    private List<net.minecraft.util.FormattedCharSequence> lines() {
        return font.split(Component.literal(response.text()),w-32);
    }
    public boolean keyPressed(int key,int scan,int mods) {
        if (box!=null && box.isFocused() && key==257 && !waiting) { search(); return true; }
        return super.keyPressed(key,scan,mods);
    }
    public void onClose() {
        if (waiting) { minecraft.setScreen(parent); return; }
        if (!listing()) { refresh(); return; }
        if (history.isEmpty()) { minecraft.setScreen(parent); return; }
        var v=history.pop();
        shop=v.shop; tab=v.tab; query=v.query; page=v.page; affordable=v.affordable;
        refresh();
    }
    public void render(GuiGraphics g,int x,int y,float delta) {
        super.render(g,x,y,delta);
        if (waiting || response==null) {
            g.fill(left,24,left+w,46,0xff152229);
            g.drawCenteredString(font,"正在核对货单…",width/2,30,0xffe6aa);
        } else if (listing()) {
            g.drawString(font,font.plainSubstrByWidth(response.title(),w),left,25,0xffdf94);
            g.drawString(font,font.plainSubstrByWidth(response.text(),w),left,37,0xa1e6dd);
            g.drawCenteredString(font,response.labels().isEmpty()?"没有匹配项":(page+1)+" / "+response.pages(),width/2,height-34,0xffffff);
        } else {
            g.drawString(font,font.plainSubstrByWidth(response.title(),w),left,10,0xffdf94);
            var list=lines();
            scroll=Math.clamp(scroll,0,Math.max(0,list.size()-visible()));
            for (int i=0;i<visible() && scroll+i<list.size();i++)
                g.drawString(font,list.get(scroll+i),left,28+11*i,0xffffff);
        }
    }
}
