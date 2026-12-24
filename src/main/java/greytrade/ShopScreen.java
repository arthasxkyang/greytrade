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
    final ShopLink link=new ShopLink((id,body)->PacketDistributor.sendToServer(new Channel.Ask(id,body)));
    final ShopView view;
    private final ShopModels models=new ShopModels();
    private final ShopDetails details;
    private record Action(int x,int y,int w,int h,Runnable click,String hint) {
        boolean hit(double px,double py){return px>=x&&px<x+w&&py>=y&&py<y+h;}
    }
    private final List<Action> actions=new ArrayList<>();
    private EditBox box;
    private float scale;
    private int w,h,l,r,top,bottom,gridY,cardH,columns,gridWidth,maxScroll,queryX,queryW;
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
    public boolean isPauseScreen(){return false;}
    protected void init(){
        scale=Math.min(width/780f,height/460f);
        if(scale>=1&&scale<1.10f)scale=1;
        w=Math.round(width/scale);h=Math.round(height/scale);
        int content=Math.min(w-28,Math.min(1070,Math.round(h*1.93f)));
        l=(w-content)/2;r=w-l;
        top=(h-Math.min(h,560))/2+49;bottom=h-top+21;
        gridWidth=Math.round((content-11)*.681f);
        columns=gridWidth>=674?4:3;
        gridY=top+Math.min(Math.round(gridWidth/5.08f),Math.round((bottom-top)*.28f))+68;
        cardH=Math.min(129,(bottom-gridY-8)/2);
        box=new EditBox(font,0,0,120,13,Component.literal("搜索商品"));
        box.setBordered(false);box.setTextShadow(false);box.setTextColor(TEXT);
        box.setMaxLength(64);
        box.setFilter(t->!t.contains("|"));
        box.setResponder(t->{
            if(responding)return;
            if(picker()){pickQuery=t;modalScroll=0;}
            else{view.s.query=t;view.filter();}
        });
        resetBox();
        if(!started){started=true;link.refresh();}
    }
    private void resetBox(){
        responding=true;
        box.setValue(picker()?pickQuery:view.s.query);box.setFocused(false);
        responding=false;
    }
    public void tick(){
        if(!ClientUI.connected()){minecraft.setScreen(null);return;}
        link.tick();
        if(view.revision!=link.revision)view.update();
    }
    void accept(long id,Counter.Page page){
        var before=link.dialog;
        link.accept(id,page);
        if(before!=link.dialog){
            actions.clear();modalScroll=0;modal="";resetBox();
        }
        if(link.revision!=view.revision)view.update();
    }
    private boolean picker(){return modal.equals("选择枪型")||modal.equals("适配枪械");}
    private boolean overlay(){return link.busy||link.dialog!=null||!modal.isEmpty();}
    void open(String title){modal=title;modalScroll=0;pickQuery="";resetBox();}
    void toast(String t){notice=t;noticeUntil=System.currentTimeMillis()+2600;}
    private void closeDialog(){link.dismiss();open("");}
    void jump(int store,int tab,String id,String cat,String fit,String q){
        open("");view.jump(store,tab,id,cat,fit,q);resetBox();reveal();
    }
    private void reveal(){
        if(view.selected==null)return;
        int row=view.items.indexOf(view.selected)/columns,unit=cardH+8;
        if(row*unit<view.s.scroll)view.s.scroll=row*unit;
        else if(row*unit+cardH>view.s.scroll+bottom-gridY)view.s.scroll=row*unit+cardH-(bottom-gridY);
    }
    private void store(int shop){view.store(shop);resetBox();}
    void resetFromDetails(){resetBox();reveal();}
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
        int face=active?(primary?(hover?mix(p.accent,WHITE,20):p.accent):hover?mix(PLATE,p.accent,12):PLATE):0xff222c38;
        int ink=active?(primary?INK:hover?p.accent:TEXT):0xff95a3b4;
        p.panel(x,y,width,height,face,primary&&active?p.accent:hover?p.accent:EDGE);
        int size=13,delta=icon.isEmpty()?0:label.isEmpty()?size:size+4;
        float z=primary?1.08f:.96f;
        String shown=p.fit(label,width-delta-7,z);
        int start=x+(width-p.width(shown,z)-delta)/2;
        if(!icon.isEmpty())p.icon(icon,start,y+(height-size)/2,size,ink);
        p.text(shown,start+delta,y+(height-9)/2,ink,z);
        if(active)action(x,y,width,height,run,shown.equals(label)?"":label);
    }
    void iconButton(String icon,int x,int y,int size,boolean selected,String hint,Runnable run){
        boolean hover=p.over(x,y,size,size);
        p.panel(x,y,size,size,selected||hover?mix(PLATE,p.accent,13):PANEL,selected||hover?p.accent:EDGE);
        p.icon(icon,x+(size-13)/2,y+(size-13)/2,13,selected||hover?p.accent:SOFT);
        action(x,y,size,size,run,hint);
    }
    static String number(long n){return String.format(Locale.ROOT,"%,d",n);}
    private void header(){
        int y=top-49;
        p.fill(l,y+39,r-l,1,EDGE);
        p.image("wings",l,y+10,31,21,0,0,1,1,1,1,GOLD);
        p.text("归航贸易",l+36,y+13,0xffffe9bc,1.43f);
        int start=l+(r-l)*36/100-76;
        for(int idx=0;idx<3;idx++){
            int i=idx,x=start+i*84;
            boolean here=i==view.s.shop;
            int color=here||p.over(x,y,82,40)?ACCENT[i]:SOFT;
            if(here){
                p.g.fillGradient(x,y,x+82,y+39,INK,mix(INK,color,13));
                p.fill(x,y+38,82,2,color);p.fill(x+39,y+36,4,2,color);
            }
            p.icon(SHOP[i],x+9,y+13,13,color);
            p.text(STORES[i],x+26,y+15,color,1.04f);
            action(x,y,82,40,()->store(i),"");
        }
        button("背包","bag",r-52,y+8,52,24,false,true,this::leave);
        int x=r-64;
        String[] colors={"红","金","紫"};
        for(String color:colors){
            String val=link.balance<0?"–":number(view.memory(color));
            int tw=p.width(val,1);
            p.right(val,x,y+15,TEXT,1);p.icon("gem",x-tw-14,y+13,12,hue(color));x-=tw+21;
        }
        p.fill(x,y+13,1,13,EDGE);
        String value=link.balance<0?"同步中":number(link.balance)+" G";
        int tx=x-9-p.width(value,1.08f);
        p.text(value,tx,y+15,GOLD,1.08f);p.icon("gold",tx-15,y+13,13,WHITE);
        action(tx-20,y+5,r-tx-40,30,()->open("我的账户"),"查看余额、记忆和材料");
    }
    private void search(int x,int y,int width,String placeholder,float delta){
        queryX=x;queryW=width;
        p.panel(x,y,width,23,PANEL,box.isFocused()?p.accent:EDGE);
        p.icon("search",x+6,y+5,12,SOFT);
        box.setX(x+22);box.setY(y+7);box.setWidth(width-42);
        box.setHint(Component.literal(p.fit(placeholder,width-45,1)));
        box.render(p.g,p.mx,p.my,delta);
        action(x,y,width,23,()->box.setFocused(true),"");
        if(box.getValue().isEmpty())p.right("/",x+width-7,y+7,SOFT,1);
        else{
            p.icon("close",x+width-16,y+6,11,SOFT);
            action(x+width-20,y,20,23,()->box.setValue(""),"清空搜索");
        }
    }
    private void toolbar(float delta){
        var s=view.s;
        int y=gridY-68,x=l;
        for(int idx=0;idx<TABS[s.shop].length;idx++){
            int i=idx;
            String t=caption(TABS[s.shop][idx]);
            if(t.equals("待交货")&&!link.trip.isEmpty())t+=" "+link.trip.values().stream().mapToLong(Long::longValue).sum();
            int size=p.width(t,1.03f)+6;
            boolean here=s.tab==i;
            p.text(t,x+2,y+13,here||p.over(x,y,size,35)?p.accent:SOFT,1.03f);
            if(here)p.fill(x,y+33,size,2,p.accent);
            action(x,y,size,35,()->{view.tab(i);resetBox();},"");x+=size+(s.shop==2?9:13);
        }
        int end=l+gridWidth;
        p.fill(l,y+35,gridWidth,1,EDGE);
        int length=Math.min(170,end-x-56);
        String hint=switch(s.section()){
            case "枪械"->"搜索枪名或弹药";case "配件"->"搜索配件或枪型";case "供货"->"搜索物资或许可";
            case "弹药"->"搜索弹药或枪型";case "会员"->"搜索会员档位";case "扩展"->"搜索装备";default->"搜索搜获物";};
        if(picker()){
            p.panel(end-56-length,y+6,length,23,PANEL,EDGE);
            p.text(p.fit(s.query.isBlank()?hint:s.query,length-20,1),end-46-length,y+13,SOFT);
        }else search(end-56-length,y+6,length,hint,delta);
        iconButton("star",end-51,y+6,23,s.favorites,"只看收藏",()->{s.favorites=!s.favorites;view.filter();});
        iconButton("filter",end-23,y+6,23,s.afford||s.sort>0,"筛选与排序",()->open("筛选与排序"));
        int cy=y+41;x=l;
        if(s.shop==2){
            Item gun=get(s.fit);
            int gw=gun==null?100:139;
            button(gun==null?"按枪型适配":name(gun),"tech",x,cy,gw,20,false,true,()->open("选择枪型"));
            if(gun!=null){p.icon("close",x+gw+3,cy+4,12,p.accent);action(x+gw,cy,18,20,()->{s.fit="";view.filter();},"取消适配筛选");gw+=18;}
            x+=gw+6;
        }
        var cats=new ArrayList<>(view.categories());cats.addFirst("全部");
        for(String cat:cats){
            int cw=p.width(cat,.93f)+13;
            boolean on=cat.equals(s.category);
            if(on||p.over(x,cy,cw,20))p.round(x,cy,cw,20,on?mix(INK,p.accent,15):PLATE);
            p.center(cat,x+cw/2,cy+6,on?p.accent:SOFT,.93f);
            action(x,cy,cw,20,()->{s.category=cat;view.filter();},"");x+=cw+3;
        }
        p.right((s.afford?"已筛 · ":"")+view.items.size()+" 项",end-2,cy+6,s.afford?p.accent:SOFT,.92f);
    }
    private void card(Item i,int x,int y,int cw,int ch){
        var s=view.s;
        boolean picked=view.selected==i,hover=p.over(x,y,cw,ch)&&p.my>=gridY&&p.my<bottom;
        int edge=picked?p.accent:hover?mix(EDGE,p.accent,65):EDGE;
        int face=picked?mix(PANEL,p.accent,9):hover?PLATE:PANEL;
        p.panel(x,y,cw,ch,face,edge);
        p.g.fillGradient(x+2,y+2,x+cw-2,y+ch-2,mix(face,hue(i.tier()),picked?10:7),face);
        if(picked)p.fill(x+2,y+1,cw-4,1,mix(edge,face,55));
        int a=x+8;
        if(!i.tier().isEmpty())a+=p.badge(i.tier(),a,y+6)+5;
        String qty=switch(s.section()){
            case "回收"->"×"+link.sell.get(i.id());case "待撤"->"×"+link.trip.get(i.id());
            case "图鉴"->link.seen.contains(i.id())?"":"未发现";
            case "枪械"->s.kit?"起装":"";default->i.qty()>1?"×"+i.qty():"";};
        if(!i.available())qty="停售";
        p.text(qty,a,y+9,SOFT,.89f);
        if(view.locked(i))p.icon("lock",a+p.width(qty,.89f),y+7,11,SOFT);
        boolean star=stars.contains(i.id());
        p.icon(star?"saved":"star",x+cw-20,y+7,13,star||p.over(x+cw-25,y,25,25)?GOLD:SOFT);
        String title=name(i);
        boolean member=i.tab().equals("会员");
        String value=member?(view.owns(i)?"已解锁":"解锁 "+i.unlock()+" 款"):number(view.price(i))+" G";
        int gem=i.tab().equals("配件")&&!i.memory().isEmpty()?14:0;
        int nw=cw-20-p.width(value,.92f)-(member?0:13)-gem;
        boolean wrap=p.width(title,.95f)>nw;
        int sy=y+ch-18;
        String first=wrap?p.font.plainSubstrByWidth(title,(int)(nw/.95f)):title;
        if(wrap)p.text(first,x+8,sy-11,TEXT,.95f);
        p.text(p.fit(wrap?title.substring(first.length()).strip():title,nw,.95f),x+8,sy,TEXT,.95f);
        p.right(value,x+cw-8,sy,member?SOFT:GOLD,.92f);
        int px=x+cw-21-p.width(value,.92f);
        if(!member)p.icon("gold",px,sy-1,11,WHITE);
        if(gem!=0)p.icon("gem",px-13,sy-1,11,hue(i.memory()));
        p.product(i,x+8,y+20,cw-16,ch-(wrap?52:43));
        int start=Math.max(gridY,y),stop=Math.min(bottom,y+ch);
        action(x,start,cw,stop-start,()->view.choose(i),wrap?title:"");
        if(y+24>start)action(x+cw-25,start,25,Math.min(stop,y+24)-start,()->view.star(i),star?"取消收藏":"收藏");
    }
    private void rack(){
        int size=view.items.size(),area=bottom-gridY;
        maxScroll=Math.max(0,((size+columns-1)/columns)*(cardH+8)-8-area);
        view.s.scroll=Math.clamp(view.s.scroll,0,maxScroll);
        if(size==0){
            boolean empty=view.s.section().equals("回收")&&link.sell.isEmpty(),pending=view.s.section().equals("待撤")&&link.trip.isEmpty();
            int cx=l+gridWidth/2,cy=gridY+area/2;
            p.panel(l,gridY,gridWidth,area,PANEL,EDGE);
            p.icon(empty||pending?"grey":"search",cx-15,cy-48,30,p.accent);
            p.center((empty||pending)&&link.syncing?"正在核对货单…":empty?"还没有可回收的货物":pending?"这趟还没有待交货物":"没有符合条件的商品",cx,cy-5,TEXT,1.13f);
            if(empty||pending){
                boolean cargo=empty&&(!link.trip.isEmpty()||link.pendingValue>0);
                p.center(cargo?"本趟货物交付后即可回收":"探索世界中的箱桶，收集个人搜获物。",cx,cy+13,SOFT,1);
                button(cargo?"查看待交货物":"查看搜获物图鉴","grey",cx-62,cy+33,124,25,false,true,()->{view.tab(cargo?1:3);resetBox();});
            }else button("清空搜索与筛选","reset",cx-62,cy+20,124,25,false,true,()->{view.tab(view.s.tab);view.s.fit="";view.update();resetBox();});
            return;
        }
        p.clip(l,gridY,gridWidth,area);
        int available=gridWidth-5-(columns-1)*8;
        for(int n=0;n<size;n++){
            int row=n/columns,col=n%columns,y=gridY+row*(cardH+8)-view.s.scroll;
            if(y+cardH<=gridY||y>=bottom)continue;
            int x=l+available*col/columns+col*8,cw=available*(col+1)/columns-available*col/columns;
            card(view.items.get(n),x,y,cw,cardH);
        }
        p.unclip();
        if(maxScroll>0){
            int sh=Math.max(18,area*area/(area+maxScroll));
            int sy=gridY+(area-sh)*view.s.scroll/maxScroll;
            p.fill(l+gridWidth-2,gridY,2,area,PANEL);p.fill(l+gridWidth-3,sy,3,sh,0xff516276);
            action(l+gridWidth-5,gridY,7,area,()->{dragging=p.my>=sy&&p.my<sy+sh?p.my-sy:sh/2;drag(p.my);},"");
        }
    }
    private void drag(int my){
        int area=bottom-gridY;
        int sh=Math.max(18,area*area/(area+maxScroll));
        view.s.scroll=Math.clamp((my-gridY-dragging)*maxScroll/Math.max(1,area-sh),0,maxScroll);
    }
    private void footer(){
        int y=bottom+10;
        p.icon("back",l,y-2,13,p.accent);
        p.text(view.backTitle(),l+17,y,p.accent,.93f);
        action(l,y-7,86,23,this::onClose,"");
        p.icon("reset",l+100,y-1,11,SOFT);
        p.text(link.syncing?"同步中…":"刷新货单",l+115,y,SOFT,.93f);
        action(l+94,y-6,74,21,()->{if(!link.syncing)link.refresh();},"重新核对账户、货单和会员");
        p.center("1  2  3   切换商店      /   搜索      Esc   返回",w/2,y,SOFT,.91f);
        p.right("恢复店位",r-79,y,SOFT,.91f);
        action(r-133,y-6,60,21,()->{Sidebar.place(true);toast("已恢复三店侧栏位置");},"恢复背包侧栏的三家商店");
        p.icon("history",r-55,y-2,12,SOFT);p.right("交易记录",r,y,SOFT,.93f);
        action(r-62,y-6,62,21,()->open("交易记录"),"本次打开三店期间的成交记录");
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
                case "会员"->"只看可升级";case "图鉴"->"只看已发现";case "回收","待撤","扩展"->"";default->"只看买得起且已解锁";};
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
                p.panel(x,row,width-6,30,active?PLATE:INK,active?p.accent:EDGE);
                p.product(i,x+5,row+2,62,26);
                p.text(p.fit(name(i),width-148,1),x+78,row+11,TEXT);
                p.badge(i.tier(),end-55,row+8);p.icon(i.id().equals(view.s.fit)?"tick":"right",end-25,row+9,12,p.accent);
                int start=Math.max(head,row);
                action(x,start,width-6,Math.min(head+space,row+30)-start,()->{if(pick)fitGun(i.id());else jump(1,0,i.id(),i.category(),"","");},"");
            }
            p.unclip();
            scrollbar(end-2,head,space);
            return;
        }
        var page=link.dialog;
        boolean confirm=page!=null&&page.type().equals("view");
        String body="";
        if(page!=null){
            body=page.text();
            if(confirm){
                body=page.title()+"\n\n"+body.lines().takeWhile(line->line.startsWith("变动 ")||line.startsWith("结余 ")||line.startsWith("交付 ")||line.startsWith("扣除 ")).collect(java.util.stream.Collectors.joining("\n"))+"\n\n请在 30 秒内确认。";
            }else if(page.type().equals("info")&&body.lines().count()>=3)body=body.lines().limit(2).collect(java.util.stream.Collectors.joining("\n"));
        }else if(modal.equals("我的账户")){
            body="可用余额    "+(link.balance<0?"同步中":number(link.balance)+" G")+"\n\n紫色记忆  "+link.purple+"     金色记忆  "+link.gold+"     红色记忆  "+link.red+"\n军火贸易许可  "+link.permits+"     铁锭  "+link.iron+"     钻石  "+link.diamond+
                "\n\n待交货物估值    "+number(link.pendingValue)+" G\n"+link.route;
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
            if(lineY>y-13&&lineY<y+space)p.g.drawString(font,lines.get(i),x,lineY,i==0?p.accent:TEXT,false);
        }
        p.unclip();scrollbar(end-2,y,space);
        if(confirm){
            button("取消","",x,y+height-28,96,28,false,true,this::closeDialog);
            button("确认成交","tick",x+104,y+height-28,width-104,28,true,true,link::confirm);
        }else button("返回商店","back",x,y+height-28,width,28,false,true,this::closeDialog);
    }
    private void scrollbar(int x,int y,int space){
        if(modalMax>0){
            int thumb=Math.max(12,space*space/(space+modalMax));
            p.fill(x,y,2,space,EDGE);p.fill(x,y+(space-thumb)*modalScroll/modalMax,2,thumb,p.accent);
        }
    }
    private void fitGun(String id){
        open("");view.tab(0);view.s.fit=id;view.filter();resetBox();
    }
    private void dialog(float delta){
        actions.clear();
        int width=350,height=link.busy?98:picker()?350:modal.equals("筛选与排序")?200:230;
        int x=(w-width)/2,y=(h-height)/2;
        p.fill(0,0,w,h,0xb0070b12);
        p.panel(x,y,width,height,PANEL,0xff556375);
        String title=link.busy?"归航贸易":link.dialog==null?modal:switch(link.dialog.type()){
            case "view"->"确认交易";case "error"->"未能完成";case "result"->"服务器回执";default->"交易条件";};
        p.text(title,x+16,y+14,TEXT,1.25f);
        if(!link.busy)iconButton("close",x+width-33,y+8,22,false,"关闭",this::closeDialog);
        p.fill(x,y+37,width,1,EDGE);
        modalContent(x+16,y+51,width-32,height-65,delta);
    }
    public void render(GuiGraphics g,int mouseX,int mouseY,float delta){
        int mx=(int)(mouseX/scale),my=(int)(mouseY/scale);
        g.fill(0,0,width,height,INK);
        var pose=g.pose();
        pose.pushPose();pose.scale(scale,scale,1);
        actions.clear();
        boolean block=overlay();
        p=new ShopPainter(g,font,models,view.s.shop,block?-1:mx,block?-1:my,scale);
        try{
            header();p.banner(view.s.shop,l,top,gridWidth,gridY-top-68);toolbar(delta);rack();
            details.render(p,l+gridWidth+11,top,r-l-gridWidth-11,bottom-top);
            footer();
            g.flush();pose.translate(0,0,340);
            if(block){
                p=new ShopPainter(g,font,models,view.s.shop,mx,my,scale);
                dialog(delta);
            }else if(noticeUntil>System.currentTimeMillis()){
                int width=p.width(notice,1)+30;
                p.panel((w-width)/2,bottom-26,width,23,INK,p.accent);p.center(notice,w/2,bottom-19,TEXT,1);
            }else{
                for(var a:actions.reversed())if(a.hit(mx,my)){
                    if(!a.hint().isEmpty()){
                        int bw=font.width(a.hint())+14,xx=Math.clamp(mx+8,2,w-bw-2),yy=my>h-40?my-25:my+13;
                        p.panel(xx,yy,bw,19,INK,EDGE);p.text(a.hint(),xx+7,yy+5,TEXT);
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
        else view.s.scroll=Math.clamp(view.s.scroll-(int)Math.round(dy*(cardH+8)),0,maxScroll);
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
        if(key>=49&&key<=51){store(key-49);return true;}
        if(key==69){leave();return true;}
        int step=switch(key){case 262->1;case 263->-1;case 264->columns;case 265->-columns;default->0;};
        if(step!=0&&view.selected!=null){
            int idx=Math.clamp(view.items.indexOf(view.selected)+step,0,view.items.size()-1);
            view.choose(view.items.get(idx));reveal();return true;
        }
        return super.keyPressed(key,scan,mods);
    }
}
