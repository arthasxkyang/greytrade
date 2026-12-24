package greytrade;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static greytrade.ShopCatalog.*;
import static greytrade.ShopView.*;
import static greytrade.ShopPainter.*;

final class ShopScreen extends Screen {
    private final Screen parent;
    final ShopLink link=new ShopLink((id,body)->PacketDistributor.sendToServer(new Channel.Ask(id,body)),
        Objects.requireNonNull(ClientUI.catalog()));
    final ShopView view;
    private final ShopModels models=new ShopModels();
    private final ShopDetails details;
    private record Action(int x,int y,int w,int h,Runnable click,String hint) {
        boolean hit(double px,double py){return px>=x&&px<x+w&&py>=y&&py<y+h;}
    }
    private final List<Action> actions=new ArrayList<>();
    private EditBox box;
    private float scale;
    private ShopLayout layout;
    private int w,h,l,r,top,bottom,gridX,gridY,cardH,gridWidth,maxScroll,queryX,queryW;
    private final int columns=ShopLayout.COLUMNS;
    private int modalScroll,modalMax,dragging=-1;
    private String modal="",pickQuery="";
    private boolean responding,started,skipSlash;
    private long noticeUntil;
    private String notice="";
    ShopPainter p;
    ShopScreen(Screen parent,int shop){
        super(Component.literal("归航贸易"));
        this.parent=parent;view=new ShopView(link,shop);details=new ShopDetails(this);
    }
    ShopScreen(Counter.Page crate){
        this(null,0);
        link.openPublic(crate);
    }
    public boolean isPauseScreen(){return false;}
    protected void init(){
        layout=ShopLayout.measure(width,height);
        scale=layout.scale();w=layout.width();h=layout.height();
        l=layout.left();r=layout.right();top=layout.top();bottom=layout.bottom();
        gridWidth=layout.panelWidth();gridX=layout.gridX();gridY=layout.gridY();cardH=layout.cardH();
        dragging=-1;actions.clear();
        box=new EditBox(font,0,0,120,13,Component.literal("搜索商品"));
        box.setBordered(false);box.setTextShadow(false);box.setTextColor(WHITE);
        box.setMaxLength(64);
        box.setFilter(t->!t.contains("|"));
        box.setResponder(t->{
            if(responding)return;
            if(picker()){pickQuery=t;modalScroll=0;}
            else{view.s.query=t;view.filter();}
        });
        resetBox();
        if(!started&&!link.publicOnly()){started=true;syncInventory();link.refresh();}
    }
    private void resetBox(){
        responding=true;
        box.setValue(picker()?pickQuery:view.s.query);box.setFocused(false);
        responding=false;
    }
    public void tick(){
        if(!ClientUI.connected()||link.catalog!=ClientUI.catalog()){minecraft.setScreen(null);return;}
        if(!link.publicOnly())syncInventory();
        var before=link.dialog;
        link.tick();
        if(before!=link.dialog){actions.clear();modalScroll=0;}
        if(view.revision!=link.revision)view.update();
    }
    // 与服务端订单快照一致，材料只取主背包及快捷栏内没有额外组件的普通物品。
    private void syncInventory(){
        if(minecraft.player==null)return;
        var items=new HashMap<String,Long>();
        for(var stack:minecraft.player.getInventory().items){
            if(stack.isEmpty()||!stack.getComponentsPatch().isEmpty())continue;
            String id=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            items.merge(id,(long)stack.getCount(),Math::addExact);
        }
        link.inventory(items);
    }
    void accept(long id,Counter.Page page){
        var before=link.dialog;
        link.accept(id,page);
        if(id==0&&page.type().equals("delivery")){
            toast(page.text());noticeUntil=System.currentTimeMillis()+6000;
        }
        if(before!=link.dialog){
            actions.clear();
            if(before==null||!before.type().equals("crate")||!link.inCrate()||!before.token().equals(link.dialog.token()))
                modalScroll=0;
            modal="";resetBox();
        }
        if(link.revision!=view.revision){actions.clear();view.update();}
    }
    private boolean picker(){return modal.equals("选择枪型")||modal.equals("适配枪械");}
    private boolean overlay(){return link.busy||link.dialog!=null||!modal.isEmpty();}
    void open(String title){modal=title;modalScroll=0;pickQuery="";resetBox();}
    void toast(String t){notice=t;noticeUntil=System.currentTimeMillis()+2600;}
    private void closeDialog(){
        link.dismiss();
        if(link.publicOnly())leave();
        else open("");
    }
    void jump(int store,int tab,String id,String cat,String fit,String q){
        open("");view.jump(store,tab,id,cat,fit,q);resetBox();reveal();
    }
    private void reveal(){
        if(view.selected==null)return;
        view.s.scroll=layout.reveal(view.s.scroll,view.index(),view.items.size());
    }
    private void store(int shop){view.store(shop);resetBox();}
    void resetFromDetails(){resetBox();reveal();}
    void clearCargoFilters(){view.clearCargoFilters();resetFromDetails();}
    void returnMember(){
        if(view.returningToMember()){onClose();return;}
        jump(1,2,"","全部","","");
    }
    int inventoryCount(net.minecraft.world.item.ItemStack sample){
        return minecraft.player.getInventory().items.stream()
            .filter(stack->net.minecraft.world.item.ItemStack.isSameItemSameComponents(sample,stack))
            .mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
    }
    private void leave(){minecraft.setScreen(parent);}
    public void onClose(){
        actions.clear();
        if(link.busy){leave();return;}
        if(overlay()){closeDialog();return;}
        if(box.isFocused()){box.setFocused(false);return;}
        if(view.back()){resetBox();return;}
        leave();
    }
    void action(int x,int y,int width,int height,Runnable click,String hint){
        actions.add(new Action(x,y,width,height,click,hint));
    }
    void button(String label,String icon,int x,int y,int width,int height,boolean primary,boolean active,Runnable run){
        boolean hover=active&&p.over(x,y,width,height);
        int ink=active?WHITE:0xffd2d2d2;
        if(active)p.bevel(x,y,width,height,primary?BUY:PLATE,hover);
        else{
            p.slot(x,y,width,height,0xff858587);
            p.outline(x,y,width,height,SOFT);
        }
        int size=13,delta=icon.isEmpty()?0:label.isEmpty()?size:size+4;
        float z=primary?1.08f:.96f;
        String shown=p.fit(label,width-delta-7,z);
        int start=x+(width-p.width(shown,z)-delta)/2;
        if(!icon.isEmpty())p.icon(icon,start,y+(height-size)/2,size,ink);
        p.shadow(shown,start+delta,y+(height-9)/2,ink,z);
        if(active)action(x,y,width,height,run,shown.equals(label)?"":label);
    }
    void iconButton(String icon,int x,int y,int size,boolean selected,String hint,Runnable run){
        boolean hover=p.over(x,y,size,size);
        p.bevel(x,y,size,size,selected?p.shade:PLATE,hover);
        p.icon(icon,x+(size-13)/2,y+(size-13)/2,13,selected?p.accent:WHITE);
        action(x,y,size,size,run,hint);
    }
    static String number(long n){return String.format(Locale.ROOT,"%,d",n);}
    private void header(){
        int y=top-49;
        p.image("wings",l-7,y+12,26,16,0,0,1,1,1,1,WHITE);
        p.shadow("归航贸易",l+25,y+13,0xffffe9bc,1.43f);
        int start=l+(r-l)*36/100-65;
        for(int idx=0;idx<3;idx++){
            int i=idx,x=start+i*84;
            boolean here=i==view.s.shop;
            p.bevel(x,y+7,82,26,here?PANEL:0xff555457,p.over(x,y,82,40));
            if(here){
                p.fill(x+2,y+29,78,1,p.shade);p.fill(x+2,y+30,78,2,p.accent);
            }
            int ix=x+(82-p.width(STORES[i],1.04f)-20)/2;
            p.icon(SHOP[i],ix,y+12,16,WHITE);
            if(here)p.text(STORES[i],ix+20,y+15,TEXT,1.04f);
            else p.shadow(STORES[i],ix+20,y+15,WHITE,1.04f);
            action(x,y,82,40,()->store(i),"");
        }
        button("空投箱","crate",r-59,y+8,66,24,false,true,link::showCrate);
        String value=link.balance<0?"同步中":number(link.balance)+" G";
        String[] colors={"红","金","紫"};
        int x=r-74,total=p.width(value,1.08f)+29;
        String[] counts=new String[3];
        for(int n=0;n<colors.length;n++){
            counts[n]=link.balance<0?"–":number(view.memory(colors[n]));
            total+=p.width(counts[n],1)+21;
        }
        int left=Math.max(start+257,x-total),width=x+7-left;
        p.fill(left,y+9,width,22,0xff181416);
        p.outline(left,y+9,width,22,p.over(left,y+9,width,22)?WHITE:0xff0c090b);
        action(left,y+9,width,22,()->open("我的账户"),"查看余额、记忆和材料");
        // 数字过长时保留余额，完整的三色记忆在账户内查看。
        if(width>=total){
            for(int n=0;n<colors.length;n++){
                int tw=p.width(counts[n],1);
                p.shadow(counts[n],x-tw,y+15,WHITE,1);
                p.icon("gem",x-tw-14,y+13,12,hue(colors[n]));x-=tw+21;
            }
            p.fill(x,y+13,1,13,PLATE);x-=8;
        }
        p.icon("gold",left+4,y+13,13,WHITE);
        p.shadow(p.fit(value,x-left-19,1.08f),left+19,y+15,GOLD,1.08f);
    }
    private void search(int x,int y,int width,String placeholder,float delta){
        queryX=x;queryW=width;
        p.slot(x,y,width,23,INK);
        if(box.isFocused())p.outline(x,y,width,23,p.accent);
        p.icon("search",x+6,y+5,12,WHITE);
        box.setX(x+22);box.setY(y+7);box.setWidth(width-42);
        box.setHint(Component.literal(p.fit(placeholder,width-45,1)));
        box.render(p.g,p.mx,p.my,delta);
        action(x,y,width,23,()->box.setFocused(true),"");
        if(box.getValue().isEmpty())p.right("/",x+width-7,y+7,LIGHT,1);
        else{
            p.icon("close",x+width-16,y+6,11,WHITE);
            action(x+width-20,y,20,23,()->box.setValue(""),"清空搜索");
        }
    }
    private void sidebar(){
        var s=view.s;
        var cats=new ArrayList<>(view.categories());cats.addFirst("全部");
        var pages=TABS[s.shop];
        var menu=layout.navigation(pages.length,cats.size());
        int y=layout.navTop(),width=layout.navWidth();
        p.slot(l,y,width,layout.navHeight(),0xffaeadaf);
        p.fill(gridX-6,y,1,layout.navHeight(),EDGE);
        p.fill(gridX-5,y,1,layout.navHeight(),WHITE);
        for(int idx=0;idx<pages.length;idx++){
            int tab=idx,h=menu.mainStep()-2;
            boolean current=idx==s.tab;
            String name=caption(pages[idx]);
            p.bevel(l,y,width,h,current?p.shade:PLATE,p.over(l,y,width,h));
            p.shadow(name,l+9,y+(h-9)/2,current?p.accent:WHITE,1.04f);
            p.icon(current?"down":"right",l+width-18,y+(h-10)/2,10,current?p.accent:WHITE);
            action(l,y,width,h,()->{view.tab(tab);resetBox();},name);
            y+=menu.mainStep();
            if(!current)continue;
            int step=menu.subStep();
            for(String cat:cats){
                boolean selected=cat.equals(s.category);
                p.fill(l+2,y,width-4,step,selected?p.shade:p.over(l+2,y,width-4,step)?0xfff0f0ef:PANEL);
                p.fill(l+4,y,selected?3:1,step,selected?p.accent:EDGE);
                p.text(cat,l+15,y+(step-9)/2,selected?WHITE:TEXT,.96f);
                if(selected)p.icon("tick",l+width-18,y+(step-10)/2,10,p.accent);
                action(l+2,y,width-4,step,()->{s.category=cat;view.filter();},cat);
                y+=step;
            }
        }
    }
    private void toolbar(float delta){
        sidebar();
        var s=view.s;
        int y=layout.navTop(),end=l+gridWidth;
        String count=(s.afford?"已筛 · ":"")+view.items.size()+" 项";
        int right=end-Math.max(43,p.width(count,.94f)+12);
        p.right(count,end-2,y+7,s.afford?p.shade:SOFT,.94f);
        iconButton("star",right-51,y,23,s.favorites,"只看收藏",()->{s.favorites=!s.favorites;view.filter();});
        iconButton("filter",right-23,y,23,s.afford||s.sort>0,"筛选与排序",()->open("筛选与排序"));
        right-=56;
        if(s.shop==2){
            Item gun=get(s.fit);
            int width=gun==null?91:Math.min(128,layout.gridWidth()/3);
            right-=width;
            button(gun==null?"按枪型适配":name(gun),"tech",right,y,width-(gun==null?0:23),23,false,true,()->open("选择枪型"));
            if(gun!=null)iconButton("close",right+width-22,y,22,false,"取消适配筛选",()->{s.fit="";view.filter();});
            right-=5;
        }
        String hint=switch(s.section()){
            case "枪械"->"搜索枪名或弹药";case "配件"->"搜索配件或枪型";case "供货"->"搜索物资或许可";
            case "弹药"->"搜索弹药或枪型";case "会员"->"搜索会员档位";case "扩展"->"搜索装备";default->"搜索搜获物";};
        int length=right-gridX;
        if(picker()){
            p.slot(gridX,y,length,23,INK);
            p.text(p.fit(s.query.isBlank()?hint:s.query,length-20,1),gridX+10,y+7,LIGHT);
        }else search(gridX,y,length,hint,delta);
    }
    private void card(int index,int x,int y,int cw,int ch){
        var i=view.items.get(index);
        var s=view.s;
        boolean picked=view.selected==i&&(!view.cargo()||s.old==(index>=view.tripSize));
        boolean hover=p.over(x,y,cw,ch)&&p.my>=gridY&&p.my<bottom;
        int face=p.itemFace(i);
        p.slot(x,y,cw,ch,picked?mix(face,p.accent,15):hover?mix(face,WHITE,18):face);
        if(picked||hover){
            p.outline(x,y,cw,ch,INK);
            p.outline(x+1,y+1,cw-2,ch-2,picked?p.accent:WHITE);
            if(picked)p.outline(x+2,y+2,cw-4,ch-4,p.accent);
        }
        int a=x+6;
        if(!i.tier().isEmpty())a+=p.badge(i.tier(),a,y+4)+4;
        String qty=switch(s.section()){
            case "回收"->view.cargoLabel(index);
            case "图鉴"->link.seen.contains(i.id())?"":"未发现";
            case "枪械"->s.kit?"起装":"";default->i.qty()>1?"×"+i.qty():"";};
        if(!i.available())qty="停售";
        boolean lock=view.locked(i),star=stars.contains(i.id());
        String count=p.fit(qty,x+cw-23-a-(lock?12:0),.89f);
        p.shadow(count,a,y+7,view.cargo()&&index<view.tripSize?ACCENT[0]:WHITE,.89f);
        if(lock)p.icon("lock",a+p.width(count,.89f),y+5,11,WHITE);
        p.icon(star?"saved":"star",x+cw-18,y+5,12,star||p.over(x+cw-22,y+3,20,16)?GOLD:WHITE);
        String title=name(i);
        boolean member=i.tab().equals("会员");
        String value=member?(view.owns(i)?"已解锁":"解锁 "+i.unlock()+" 款"):number(view.price(i))+" G";
        int gem=i.tab().equals("配件")&&!i.memory().isEmpty()?13:0;
        int nw=Math.max(16,cw-16-p.width(value,.9f)-(member?0:12)-gem);
        int band=19,inset=picked?3:2,sy=y+ch-15;
        p.fill(x+inset,y+ch-band,cw-2*inset,band-inset,picked?p.shade:0xff343337);
        String shown=p.fit(title,nw,.92f);
        p.shadow(shown,x+6,sy,WHITE,.92f);
        int px=x+cw-6-p.width(value,.9f);
        p.shadow(value,px,sy,member?WHITE:GOLD,.9f);
        if(!member)p.icon("gold",px-12,sy-1,10,WHITE);
        if(gem!=0)p.icon("gem",px-25,sy-1,10,hue(i.memory()));
        if(layout.clippedHeight(y+18,ch-band-19)>0)p.product(i,x+6,y+18,cw-12,ch-band-19);
        String hint=shown.equals(title)&&count.equals(qty)?"":title+(qty.isEmpty()?"":" · "+qty);
        action(x,layout.clippedTop(y),cw,layout.clippedHeight(y,ch),()->{view.choose(index);reveal();},hint);
        if(layout.clippedHeight(y+5,12)==12)
            action(x+cw-22,layout.clippedTop(y+3),20,layout.clippedHeight(y+3,16),()->view.star(i),star?"取消收藏":"收藏");
    }
    private void rack(){
        int size=view.items.size(),area=layout.gridHeight(),width=layout.gridWidth();
        maxScroll=layout.maxScroll(size);
        view.s.scroll=Math.clamp(view.s.scroll,0,maxScroll);
        if(size==0){
            boolean empty=view.cargo()&&link.sell.isEmpty()&&link.trip.isEmpty();
            int cx=gridX+width/2,cy=gridY+area/2;
            p.slot(gridX,gridY,width,area,0xffb7b7b7);
            p.icon(empty?"grey":"search",cx-15,cy-48,30,SOFT);
            p.center(empty&&link.syncing?"正在核对货单…":empty?"还没有可回收的货物":"没有符合条件的商品",cx,cy-5,TEXT,1.13f);
            if(empty){
                p.center("探索世界中的箱桶，收集个人搜获物。",cx,cy+13,SOFT,1);
                button("查看搜获物图鉴","grey",cx-62,cy+33,124,25,false,true,()->{view.tab(2);resetBox();});
            }else button("清空搜索与筛选","reset",cx-62,cy+20,124,25,false,true,()->{view.tab(view.s.tab);view.s.fit="";view.update();resetBox();});
            return;
        }
        p.clip(gridX,gridY,width,area);
        try{
            for(int n=0;n<size;n++){
                int col=n%columns,y=layout.cardY(n/columns,view.s.scroll,size);
                if(layout.clippedHeight(y,cardH)==0)continue;
                card(n,layout.cardX(col),y,layout.cardWidth(col),cardH);
            }
        }finally{p.unclip();}
        if(maxScroll>0){
            int sh=layout.thumb(maxScroll),sy=layout.thumbTop(view.s.scroll,maxScroll);
            int x=l+gridWidth-4;
            p.fill(x,gridY,4,area,0xffababab);p.fill(x,sy,4,sh,p.shade);
            action(x-3,gridY,8,area,()->{dragging=p.my>=sy&&p.my<sy+sh?p.my-sy:sh/2;drag(p.my);},"");
        }
    }
    private void drag(int my){
        view.s.scroll=layout.dragTo(my-dragging,maxScroll);
    }
    private void footer(){
        int y=bottom+18;
        p.icon("back",l,y-2,13,p.accent);
        p.shadow(view.backTitle(),l+17,y,p.accent,.93f);
        action(l,y-7,86,23,this::onClose,"");
        p.icon("reset",l+100,y-1,11,LIGHT);
        p.shadow(link.syncing?"同步中…":"刷新货单",l+115,y,LIGHT,.93f);
        action(l+94,y-6,74,21,()->{if(!link.syncing)link.refresh();},"重新核对账户、货单和会员");
        int kx=w/2-93;
        String[] keys={"1","2","3","/","Esc"},labels={"","","切换商店","搜索","返回"};
        for(int n=0;n<keys.length;n++){
            int kw=p.width(keys[n],.9f)+8;
            p.bevel(kx,y-4,kw,16,0xff615e60,false);
            p.shadow(keys[n],kx+4,y,WHITE,.9f);
            kx+=kw+3;
            if(!labels[n].isEmpty()){
                p.shadow(labels[n],kx,y,LIGHT,.91f);
                kx+=p.width(labels[n],.91f)+9;
            }
        }
        p.right("恢复店位",r-79,y,LIGHT,.91f);
        action(r-133,y-6,60,21,()->{Sidebar.place(true);toast("已恢复三店侧栏位置");},"恢复背包侧栏的三家商店");
        p.icon("history",r-55,y-2,12,LIGHT);p.right("交易记录",r,y,LIGHT,.93f);
        action(r-62,y-6,62,21,()->open("交易记录"),"本次打开三店期间的成交记录");
    }
    private void crate(int x,int y,int width,int height){
        var queue=link.crate;
        var page=link.dialog;
        boolean waiting=page.title().equals("待投放"),landed=page.title().equals("已落地");
        p.text(page.title()+"  ·  "+queue.size()+" 种",x,y+3,landed?MINT:TEXT,1.07f);
        p.right(landed?"公开领取 · 领空即移除":"降落伞投放",x+width,y+4,SOFT,.96f);
        int head=y+22;
        for(String label:page.labels()){
            if(head>y+54)break;
            p.text(p.fit(label,width,.96f),x,head,SOFT,.96f);
            head+=16;
        }
        head+=6;
        int space=y+height-head-(waiting?84:41);
        p.slot(x,head-3,width,space+6,0xff605f63);
        modalMax=Math.max(0,queue.size()*37-space);
        modalScroll=Math.clamp(modalScroll,0,modalMax);
        p.clip(x+3,head,width-7,space);
        if(queue.isEmpty()){
            p.icon("crate",x+width/2-16,head+space/2-38,32,WHITE);
            p.center("空投箱里还没有物品",x+width/2,head+space/2+8,WHITE,1.1f);
            p.center("购买枪械、弹药或配件后，可在这里查看。",x+width/2,head+space/2+28,LIGHT,.95f);
        }
        int cy=head-modalScroll;
        for(var e:queue.entrySet()){
            int row=cy; cy+=37;
            if(cy<=head||row>=head+space)continue;
            var item=link.catalog.product(e.getKey());
            p.fill(x+4,row,width-12,35,0xff403e43);
            if(item!=null)p.product(item,x+8,row+3,62,29);
            String amount="×"+number(e.getValue());
            int size=width-94-p.width(amount,1);
            p.shadow(p.fit(item==null?e.getKey():name(item),size,1),x+78,row+7,WHITE,1);
            p.shadow(p.fit(e.getKey(),width-98,.86f),x+78,row+21,LIGHT,.86f);
            p.shadow(amount,x+width-15-p.width(amount,1),row+8,GOLD,1);
        }
        p.unclip();scrollbar(x+width-6,head,space);
        int foot=y+height-28;
        if(waiting){
            p.text("落地即收伞。任何玩家都能开箱取走物品，领空后货箱消失。",x,foot-39,RED,1);
            p.text("落地 5 分钟（6000 游戏刻）后，剩余物品退回呼叫者的待投放清单。",x,foot-21,SOFT,.96f);
        }
        button(link.publicOnly()?"返回游戏":"返回商店","back",x,foot,96,28,false,true,this::closeDialog);
        button(link.checkingCrate()?"刷新中":"刷新清单","reset",x+102,foot,92,28,false,!link.checkingCrate(),link::showCrate);
        if(waiting)button("呼叫降落伞空投","crate",x+200,foot,width-200,28,true,link.canAct("待投放"),link::dispatch);
        else if(landed)button("领取箱内物品","crate",x+200,foot,width-200,28,true,link.canAct("已落地"),link::collect);
        else button("投放中 · 自动刷新","",x+200,foot,width-200,28,false,false,()->{});
    }
    private void modalContent(int x,int y,int width,int height,float delta){
        int end=x+width;
        if(link.busy){p.center("正在核对服务器回执…",x+width/2,y+17,TEXT,1.12f);return;}
        if(modal.equals("筛选与排序")){
            var s=view.s;
            for(int n=0;n<SORT.length;n++){
                int idx=n;
                button(SORT[n],s.sort==n?"tick":"",x+n%2*(width/2+3),y+n/2*33,width/2-4,27,s.sort==n,true,()->{s.sort=idx;view.filter();});
            }
            String text=switch(s.section()){
                case "会员"->"只看可升级";case "图鉴"->"只看已发现";case "回收","扩展"->"";default->"只看买得起且已解锁";};
            if(!text.isEmpty())button(text,s.afford?"tick":"filter",x,y+73,width,27,s.afford,true,()->{s.afford=!s.afford;view.filter();});
            button("查看结果 · "+view.items.size()+" 项","",x,y+height-28,width,28,true,true,this::closeDialog);
            return;
        }
        if(picker()){
            boolean pick=modal.equals("选择枪型");
            search(x,y,width,"搜索枪名、枪种或 ID",delta);
            var guns=all().stream().filter(i->i.tab().equals("枪械")&&(pick||view.selected.fits().contains(i.id()))&&ShopView.search(i,pickQuery)).toList();
            int head=y+31,space=height-31;
            modalMax=Math.max(0,(guns.size()+(pick?1:0))*34-space);
            modalScroll=Math.clamp(modalScroll,0,modalMax);
            p.clip(x,head,width,space);
            int cy=head-modalScroll;
            if(pick){
                if(cy>=head)button("查看所有枪型","reset",x,cy,width-6,30,false,true,()->fitGun(""));
                cy+=34;
            }
            if(guns.isEmpty())p.center("没有匹配的枪型",x+width/2,cy+14,SOFT,1);
            for(var i:guns){
                int row=cy;cy+=34;
                if(row+30<=head||row>=head+space)continue;
                boolean active=p.over(x,row,width-6,30);
                p.bevel(x,row,width-6,30,PLATE,active);
                p.product(i,x+5,row+2,62,26);
                p.shadow(p.fit(name(i),width-148,1),x+78,row+11,WHITE,1);
                p.badge(i.tier(),end-55,row+8);p.icon(i.id().equals(view.s.fit)?"tick":"right",end-25,row+9,12,p.accent);
                int start=Math.max(head,row);
                action(x,start,width-6,Math.min(head+space,row+30)-start,()->{if(pick)fitGun(i.id());else jump(1,0,i.id(),i.category(),"","");},"");
            }
            p.unclip();
            scrollbar(end-2,head,space);
            return;
        }
        var page=link.dialog;
        if(page!=null&&page.type().equals("crate")){crate(x,y,width,height);return;}
        if(modal.equals("材料明细")){details.ingredients(p,x,y,width,height);return;}
        boolean confirm=page!=null&&page.type().equals("view");
        String body="";
        if(page!=null){
            body=page.text();
            if(confirm){
                body=link.summary(page);
            }else if(page.type().equals("result")){
                body=body.lines().map(ShopLink::readable).collect(java.util.stream.Collectors.joining("\n"));
            }else if(page.type().equals("info")&&body.lines().count()>=3)body=body.lines().limit(2).collect(java.util.stream.Collectors.joining("\n"));
        }else if(modal.equals("我的账户")){
            body="可用余额    "+(link.balance<0?"同步中":number(link.balance)+" G")+"\n\n紫色记忆  "+link.purple+"     金色记忆  "+link.gold+"     红色记忆  "+link.red+"\n军火贸易许可  "+link.permits+"     铁锭  "+link.iron+"     钻石  "+link.diamond+
                "\n\n本趟预计到账    "+number(link.pendingValue)+" G\n"+link.route;
        }else if(modal.equals("交易记录")){
            body=link.log.isEmpty()?"本次打开商店后还没有成交记录。":String.join("\n\n",link.log);
        }
        var lines=font.split(Component.literal(body),width-12);
        int space=height-39;
        modalMax=Math.max(0,lines.size()*15-space);
        modalScroll=Math.clamp(modalScroll,0,modalMax);
        p.clip(x,y,width,space);
        for(int i=0;i<lines.size();i++){
            int lineY=y+15*i-modalScroll;
            if(lineY>y-13&&lineY<y+space)p.g.drawString(font,lines.get(i),x,lineY,i==0?p.shade:TEXT,false);
        }
        p.unclip();scrollbar(end-2,y,space);
        if(confirm){
            button("取消","",x,y+height-28,96,28,false,true,this::closeDialog);
            button("确认成交","tick",x+104,y+height-28,width-104,28,true,true,link::confirm);
        }else button(link.publicOnly()?"返回游戏":"返回商店","back",x,y+height-28,width,28,false,true,this::closeDialog);
    }
    private void scrollbar(int x,int y,int space){
        if(modalMax>0){
            int thumb=Math.max(12,space*space/(space+modalMax));
            p.fill(x,y,2,space,EDGE);p.fill(x,y+(space-thumb)*modalScroll/modalMax,2,thumb,p.shade);
        }
    }
    private void fitGun(String id){
        open("");view.tab(0);view.s.fit=id;view.filter();resetBox();
    }
    private void dialog(float delta){
        actions.clear();
        boolean list=modal.equals("材料明细");
        int width=link.inCrate()?446:list?410:350,height=link.busy?98:link.inCrate()?384:picker()||list?350:modal.equals("筛选与排序")?200:287;
        int x=(w-width)/2,y=(h-height)/2;
        p.fill(0,0,w,h,0xb0070b12);
        p.frame(x,y,width,height);
        String title=link.busy?"归航贸易":link.dialog==null?modal:switch(link.dialog.type()){
            case "view"->"确认交易";case "crate"->link.dialog.title().equals("已落地")?"公共空投箱":"空投箱";case "error"->"未能完成";
            case "result"->"服务器回执";default->link.publicOnly()||link.dialog.text().contains("本箱已领空")?"空投箱":"交易条件";};
        p.text(title,x+16,y+14,TEXT,1.25f);
        if(!link.busy)iconButton("close",x+width-33,y+8,22,false,"关闭",this::closeDialog);
        p.rule(x+4,y+37,width-8);
        modalContent(x+16,y+51,width-32,height-65,delta);
    }
    public void render(GuiGraphics g,int mouseX,int mouseY,float delta){
        int mx=(int)(mouseX/scale),my=(int)(mouseY/scale);
        if(!link.publicOnly())g.fill(0,0,width,height,INK);
        var pose=g.pose();
        pose.pushPose();pose.scale(scale,scale,1);
        actions.clear();
        boolean block=overlay();
        p=new ShopPainter(g,font,models,view.s.shop,block?-1:mx,block?-1:my,scale);
        try{
            if(link.publicOnly()){
                p=new ShopPainter(g,font,models,view.s.shop,mx,my,scale);
                dialog(delta);
                return;
            }
            p.backdrop(w,h);
            header();
            p.frame(l-8,top-8,gridWidth+16,bottom-top+16);
            p.banner(view.s.shop,l,top,gridWidth,layout.bannerHeight());toolbar(delta);rack();
            details.render(p,l+gridWidth+14,top-8,r-l-gridWidth-6,bottom-top+16);
            footer();
            g.flush();pose.translate(0,0,340);
            if(block){
                p=new ShopPainter(g,font,models,view.s.shop,mx,my,scale);
                dialog(delta);
            }else if(noticeUntil>System.currentTimeMillis()){
                int width=p.width(notice,1)+30;
                p.tip((w-width)/2,bottom-26,width,23);p.center(notice,w/2,bottom-19,WHITE,1);
            }else{
                for(var a:actions.reversed())if(a.hit(mx,my)){
                    boolean inMenu=mx>=l&&mx<l+layout.navWidth()&&my>=layout.navTop()&&my<bottom;
                    if(!inMenu&&!a.hint().isEmpty()){
                        int bw=font.width(a.hint())+14,xx=Math.clamp(mx+8,2,w-bw-2),yy=my>h-40?my-25:my+13;
                        p.tip(xx,yy,bw,19);p.text(a.hint(),xx+7,yy+5,WHITE);
                    }
                    break;
                }
            }
        }finally{pose.popPose();}
    }
    public boolean mouseClicked(double x,double y,int key){
        if(key!=0)return false;
        int mx=(int)(x/scale),my=(int)(y/scale);
        boolean edit=!overlay()||picker();
        if(box.isFocused())box.setFocused(false);
        if(edit&&mx>=queryX+19&&mx<queryX+queryW-20&&my>=box.getY()-7&&my<box.getY()+16){
            box.setFocused(true);box.mouseClicked(mx,my,key);return true;
        }
        for(var a:actions.reversed())if(a.hit(mx,my)){
            actions.clear();
            a.click().run();
            return true;
        }
        return true;
    }
    public boolean mouseReleased(double x,double y,int key){dragging=-1;return true;}
    public boolean mouseDragged(double x,double y,int key,double dx,double dy){
        if(dragging>=0)drag((int)(y/scale));return true;
    }
    public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(overlay())modalScroll=Math.clamp(modalScroll-(int)Math.round(dy*34),0,modalMax);
        else view.s.scroll=layout.wheel(view.s.scroll,dy,view.items.size());
        actions.clear();return true;
    }
    public boolean charTyped(char ch,int mods){
        if(box.isFocused()&&(!overlay()||picker())){
            if(skipSlash&&ch=='/'){skipSlash=false;return true;}
            return box.charTyped(ch,mods);
        }
        return false;
    }
    public boolean keyPressed(int key,int scan,int mods){
        skipSlash=false;
        if(key==256){onClose();return true;}
        if(link.busy||link.dialog!=null)return true;
        if(box.isFocused()){
            if(key==257||key==335){box.setFocused(false);return true;}
            box.keyPressed(key,scan,mods);return true;
        }
        if(key==47&&(!overlay()||picker())){skipSlash=true;box.setFocused(true);box.moveCursorToEnd(false);box.setHighlightPos(0);return true;}
        if(overlay())return true;
        if(key>=49&&key<=51){actions.clear();store(key-49);return true;}
        if(key==69){leave();return true;}
        int step=switch(key){case 262->1;case 263->-1;case 264->columns;case 265->-columns;default->0;};
        if(step!=0&&view.selected!=null){
            int idx=Math.clamp(view.index()+step,0,view.items.size()-1);
            view.choose(idx);reveal();actions.clear();return true;
        }
        return super.keyPressed(key,scan,mods);
    }
}
