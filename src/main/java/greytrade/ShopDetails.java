package greytrade;

import java.util.*;
import static greytrade.ShopCatalog.*;
import static greytrade.ShopPainter.*;
import static greytrade.ShopView.*;
import static greytrade.ShopScreen.number;

final class ShopDetails {
    private static final int PRICE=0xff694000;
    private final ShopScreen screen;
    private final ShopView v;
    private final ShopLink link;
    private ShopPainter p;
    private int x,y,w,bottom;
    private Item i;
    private String tab;

    ShopDetails(ShopScreen screen){
        this.screen=screen;v=screen.view;link=screen.link;
    }
    private void label(String k,String value,int color){
        label(k,value,color,false);
    }
    private void label(String k,String value,int color,boolean coin){
        int keyWidth=p.width(k,.97f);
        int n=w-keyWidth-9;
        p.text(k,x,y+4,SOFT,.97f);
        float size=p.width(value,1)>n?.9f:1f;
        String fit=p.fit(value,n,size);
        int start=x+w-p.width(fit,size);
        if(coin&&start-14>=x+keyWidth+3)p.icon("gold",start-14,y+2,12,WHITE);
        p.text(fit,start,y+4,color,size);
        if(!fit.equals(value))screen.action(x,y,w,18,()->{},value);
        y+=20;
    }
    private void jump(String icon,String label,Runnable act){
        boolean hover=p.over(x,y,w,25);
        p.bevel(x,y,w,25,PLATE,hover);
        p.icon(icon,x+7,y+5,15,WHITE);
        p.shadow(p.fit(label,w-52,.96f),x+28,y+8,WHITE,.96f);
        p.icon("right",x+w-19,y+7,11,WHITE);
        screen.action(x,y,w,25,act,"");y+=29;
    }
    private void note(String text,int lines){
        String rest=text;
        for(int n=0;n<lines&&!rest.isEmpty();n++){
            String t=p.font.plainSubstrByWidth(rest,w);
            if(n==lines-1&&t.length()<rest.length()){
                t=p.fit(rest,w,1);screen.action(x,y,w,15,()->{},text);
            }
            p.text(t,x,y+3,SOFT);
            rest=rest.substring(Math.min(t.length(),rest.length())).strip();y+=15;
        }
    }
    private void buy(String label,Runnable run,boolean enabled){
        screen.button(label,"",x,bottom-29,w,29,true,enabled,run);
    }
    private void quote(String label){
        String key=v.orderKey(i),section=tab;
        buy(label,()->link.quote(section,key),link.balance>=0);
    }
    private void payPanel(int yy){
        p.fill(x-10,yy,w+20,bottom+6-yy,0xffb5b5b5);
        p.rule(x-10,yy,w+20);
    }
    private void gunStats(){
        Item pin=get(v.s.pin);
        boolean compare=pin!=null&&pin!=i;
        String[] values={i.damage(),i.rpm(),i.capacity(),i.pierce()};
        String[] base=compare?new String[]{pin.damage(),pin.rpm(),pin.capacity(),pin.pierce()}:values;
        String[] labels={i.modes().contains("弹丸")?"整发伤害":"首段伤害","射速 / 分","弹容","穿甲率"};
        for(int n=0;n<4;n++){
            int mid=x+(2*n+1)*w/8;
            if(n>0){
                int divider=x+w*n/4;
                p.fill(divider,y+1,1,compare?34:23,EDGE);
                p.fill(divider+1,y+1,1,compare?34:23,0xffe9e9e9);
            }
            p.center(labels[n],mid,y,SOFT,.86f);
            p.center(values[n],mid,y+13,TEXT,1.13f);
            if(compare){
                try{
                    double delta=Double.parseDouble(values[n].replace("%",""))-Double.parseDouble(base[n].replace("%",""));
                    String text=(delta>0?"+":"")+java.math.BigDecimal.valueOf(delta).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
                    p.center(delta==0?"–":text+(n==3?"%":""),mid,y+26,delta==0?SOFT:delta>0?MINT:RED,.86f);
                }catch(NumberFormatException ignored){p.center("–",mid,y+26,SOFT,.86f);}
            }
        }
        y+=compare?40:30;
        p.rule(x,y,w);y+=5;
        if(pin!=null){
            p.text(p.fit(compare?"对比  "+name(pin):"再选一把枪，查看性能差值",w,.93f),x,y+2,p.shade,.93f);y+=16;
        }
        label("射击模式",i.modes(),TEXT);
        Item ammo=get(i.ammo());
        int start=y;
        if(p.over(x,y,w,19))p.fill(x,y,w,19,0xffeeeeee);
        label("配套弹药",name(ammo)+"  ›",p.shade);
        screen.action(x,start,w,19,()->screen.jump(1,1,ammo.id(),"全部","",""),"查看配套弹药");
        int n=fitting(i).size();
        if(n>0)jump("tech","查看适配配件 · "+n,()->screen.jump(2,0,"","全部",i.id(),""));
        else label("改装","暂无在售配件",SOFT);
    }
    private void gunOptions(){
        int yy=bottom-89;
        for(int idx=0;idx<2;idx++){
            boolean kit=idx==1,on=v.s.kit==kit;
            int cx=x+(w+8)*idx/2,cw=(w-8)/2;
            boolean hover=p.over(cx,yy,cw,52);
            if(on){
                p.fill(cx,yy,cw,52,hover?WHITE:INK);
                p.fill(cx+1,yy+1,cw-2,50,p.accent);
                p.fill(cx+3,yy+3,cw-6,46,p.shade);
            }else p.bevel(cx,yy,cw,52,0xff646367,hover);
            p.shadow(kit?"起装":"裸枪",cx+8,yy+7,on?p.accent:WHITE,1.05f);
            if(on)p.icon("tick",cx+cw-20,yy+6,12,p.accent);
            p.shadow(kit?"含 "+i.rounds()+" 发弹药":"不含弹药",cx+8,yy+21,0xffeeeeee,.9f);
            p.icon("gold",cx+7,yy+34,12,WHITE);
            p.shadow(number(kit?i.pack():i.price())+" G",cx+22,yy+36,GOLD,1f);
            screen.action(cx,yy,cw,52,()->{
                v.s.kit=kit;
                if(v.s.afford&&!v.possible(i)){v.s.afford=false;screen.toast("价格已变化，已关闭余额筛选");}
                v.update();
            },"");
        }
    }
    private void checkout(){
        if(!i.available()){buy("暂停供应",()->{},false);return;}
        if(v.locked(i)){
            Item gun=tab.equals("弹药")?get(i.fits().getFirst()):i;
            String need=tab.equals("枪械")?i.category()+" "+i.tier():"适配枪型";
            buy("查看会员条件  ·  "+need,()->{v.member(gun);screen.resetFromDetails();},true);
            return;
        }
        String missing=link.balance<0?"正在同步账户":link.balance<v.price(i)?"还差 "+number(v.price(i)-link.balance)+" G":
            v.memory(i.memory())==0?"缺少 1 枚"+i.memory()+"色记忆":"";
        if(!missing.isEmpty()){
            buy(link.balance<0?missing:missing+"  ·  去回收",()->screen.jump(0,0,"","全部","",""),link.balance>=0);
            return;
        }
        String choice=tab.equals("枪械")?v.s.kit?"起装":"裸枪":"";
        quote("购买"+choice+"  "+number(v.price(i))+" G"+(i.memory().isEmpty()?"":"  +  "+i.memory()+" 1"));
    }
    private void parts(){
        if(tab.equals("配件")){
            label("安装槽位",i.slot(),TEXT);
            if(p.width(i.note(),1)<=w-36)label("性能",i.note(),TEXT);
            else note(i.note(),2);
            if(!v.s.fit.isEmpty())label("当前适配",name(get(v.s.fit)),MINT);
        }else{
            label("每批发放",i.qty()+" 发",TEXT);
            note("解锁条件  "+i.note(),3);
        }
        y+=5;
        if(!i.fits().isEmpty())jump("north","查看适配枪械 · "+i.fits().size(),()->screen.open("适配枪械"));
        if(tab.equals("配件")&&i.available())note("配件单独发放，需自行安装。",1);
        checkout();
    }
    private void member(){
        int level=v.level(i);
        label("当前会员",level<0?"核对中":level==0?"尚未开通":"T"+level,TEXT);
        label("本级新增",i.unlock()+" 款枪械",TEXT);
        if(v.owns(i)){
            long n=all().stream().filter(g->g.tab().equals("枪械")&&g.category().equals(i.category())&&v.owns(g)).count();
            label("累计解锁",n+" 款"+i.category(),MINT);
            if(level>1)jump("north","查看 "+i.category()+" T"+(level-1)+" 升级条件",()->{v.member(i);screen.resetFromDetails();});
            else note("这个类别的枪械已全部解锁。",1);
            buy("查看本档 "+i.unlock()+" 款枪械",this::showTier,true);
            return;
        }
        y+=3;
        p.text("升级材料   ·   持有 / 所需",x,y,TEXT);y+=12;
        label("铁锭",link.iron+" / "+i.iron(),link.iron<i.iron()?RED:TEXT);
        label("钻石",link.diamond+" / "+i.diamond(),link.diamond<i.diamond()?RED:TEXT);
        label("军火贸易许可",link.permits+" / "+i.permits(),link.permits<i.permits()?RED:TEXT);
        if(link.permits<i.permits())jump("permit","购买军火贸易许可",()->screen.jump(0,2,PERMIT,"许可","",""));
        else jump("north","预览本档 "+i.unlock()+" 款枪械",this::showTier);
        if(level<0)buy("正在核对会员等级",()->{},false);
        else if(tier(i)!=v.nextTier(i))buy("先解锁 "+i.category()+" T"+v.nextTier(i),()->{v.member(i);screen.resetFromDetails();},true);
        else if(!v.possible(i))buy("升级材料不足",()->{},false);
        else quote("升级至 "+i.name());
    }
    private void showTier(){screen.jump(1,0,"",i.category(),"",i.tier());}
    private void loot(){
        note(i.note(),2);y+=3;
        label("常见地点",i.source(),TEXT);
        label("单件回收",i.price()+" G"+(i.memory().isEmpty()?"":"  +  "+i.memory()+" 1"),PRICE,true);
        if(tab.equals("图鉴")){
            label("图鉴记录",link.seen.contains(i.id())?"已发现":"尚未发现",TEXT);
            buy("查看可回收货物",()->screen.jump(0,0,i.id(),"全部","",""),true);return;
        }
        boolean trip=tab.equals("待撤");
        var list=trip?link.trip:link.sell;
        label(trip?"本趟找到":"可回收数量",list.getOrDefault(i.id(),0L)+" 件",TEXT);
        long sum=0,total=0,purple=0,gold=0,red=0;
        for(var e:list.entrySet()){
            Item item=get(e.getKey());long n=e.getValue();
            sum+=item.price()*n;total+=n;
            switch(item.tier()){case "紫"->purple+=n;case "金"->gold+=n;case "红"->red+=n;default->{}}
        }
        y=bottom-99;
        label((trip?"待交货":"整单回收")+" · "+total+" 件",number(sum)+" G",PRICE,true);
        label("额外记忆","紫 "+purple+"    金 "+gold+"    红 "+red,TEXT);
        if(trip){
            String where=p.fit(link.route,w,.87f);
            p.text(where,x,y+5,SOFT,.87f);screen.action(x,y,w,18,()->screen.open("我的账户"),link.route);
            buy(link.route.contains("停留 5 秒")?"开始交货 · 5 秒":"直接交货",link::deliver,true);
        }else{
            String key=i.id();
            screen.button("只回收一件  "+i.price()+" G","",x,bottom-57,w,23,false,true,()->link.quote("回收",key));
            buy("全部回收  "+number(sum)+" G",()->link.quote("回收","all"),true);
        }
    }
    private void stage(int area){
        p.slot(x,y,w,area,p.itemFace(i));
        int mark=0x55ffffff;
        for(int n=0;n<4;n++){
            boolean right=(n&1)!=0,lower=(n&2)!=0;
            int cornerX=right?x+w-9:x+7,cornerY=lower?y+area-13:y+7;
            p.fill(right?cornerX-6:cornerX,cornerY,8,2,mark);
            p.fill(cornerX,lower?cornerY-6:cornerY,2,8,mark);
        }
        p.product(i,x+5,y+4,w-10,area-13);
        y+=area;
        for(int k=0;k<=50;k++){
            int tick=k%5==0?4:2;
            p.fill(x+8+k*(w-17)/50,y-4-tick,1,tick,0x88eeeeee);
        }
        y+=9;
    }
    void render(ShopPainter paint,int left,int top,int width,int height){
        p=paint;i=v.selected;tab=v.s.section();
        p.frame(left,top,width,height);
        x=left+14;w=width-28;bottom=top+height-10;
        if(i==null){
            int cy=top+height/2;
            p.icon("bag",left+width/2-15,cy-50,30,WHITE);
            p.center(v.s.shop==0?"本趟待交货物":"没有选中的商品",left+width/2,cy-7,TEXT,1.15f);
            if(v.s.shop==0){
                p.center(number(link.pendingValue)+" G",left+width/2,cy+12,PRICE,1.28f);
                p.center(p.fit(link.route,w,.87f),left+width/2,cy+36,SOFT,.87f);
            }
            return;
        }
        y=top+10;
        int offset=i.tier().isEmpty()?0:p.badge(i.tier(),x,y+2)+7;
        p.text(i.category(),x+offset,y+5,SOFT);
        boolean gun=tab.equals("枪械"),star=stars.contains(i.id());
        screen.iconButton(star?"saved":"star",x+w-21,y,21,star,star?"取消收藏":"收藏",()->v.star(i));
        if(gun)screen.button(v.s.pin.isEmpty()?"对比":"取消对比","compare",x+w-99,y,73,21,false,true,()->v.s.pin=v.s.pin.isEmpty()?i.id():"");
        String name=name(i);
        float sz=p.width(name,1.37f)>w?1.07f:1.37f;
        p.text(p.fit(name,w,sz),x,y+25,TEXT,sz);
        screen.action(x,y+22,w,20,()->{},i.name()+" · "+i.id());
        int reserved=switch(tab){
            case "枪械"->v.s.pin.isEmpty()?218:244;
            case "会员"->193;case "回收","待撤"->208;case "配件","弹药"->174;default->160;};
        y+=43;
        stage(bottom-y-reserved);
        int payHeight=switch(tab){
            case "枪械"->97;case "回收","待撤"->105;default->35;};
        payPanel(bottom-payHeight);
        switch(tab){
            case "枪械"->{gunStats();gunOptions();checkout();}
            case "配件","弹药"->parts();
            case "会员"->member();
            case "回收","待撤","图鉴"->loot();
            case "供货"->{
                label("每份数量",i.qty()+" 件",TEXT);
                if(i.id().equals(PERMIT))label("已有许可",link.permits+" 张",TEXT);
                else{
                    var stack=p.models.stack(i.id());
                    if(!stack.isEmpty())label("背包已有",screen.inventoryCount(stack)+" 件",TEXT);
                }
                note(i.note(),3);
                if(i.id().equals(PERMIT))jump("north","查看会员升级",screen::returnMember);
                checkout();
            }
            default->{note(i.note(),3);checkout();}
        }
    }
}
