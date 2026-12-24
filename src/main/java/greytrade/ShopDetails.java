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
        Payment mode=v.s.payment;
        buy(label,()->link.quote(section,key,mode),link.balance>=0);
    }
    private void payPanel(int yy){
        p.fill(x-10,yy,w+20,bottom+6-yy,0xffb5b5b5);
        p.rule(x-10,yy,w+20);
    }
    private void gunStats(){
        Item pin=get(v.s.pin);
        boolean compare=pin!=null&&!pin.id().equals(i.id());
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
        int n=fitting(i).size();
        int left=w*55/100;
        screen.button(n>0?"适配配件 "+n:"暂无配件","tech",x+left+2,y,w-left-2,25,false,n>0,
            ()->screen.jump(2,0,"","全部",i.id(),""));
        screen.button(name(ammo),"",x,y,left-2,25,false,true,()->screen.jump(1,1,ammo.id(),"全部","",""));
    }
    private void choice(String label,int left,int yy,int width,boolean selected,Runnable choose){
        p.bevel(left,yy,width,23,selected?p.shade:PLATE,p.over(left,yy,width,23));
        if(selected)p.fill(left+3,yy+19,width-6,2,p.accent);
        String text=p.fit(label,width-8,.95f);
        p.shadow(text,left+(width-p.width(text,.95f))/2,yy+7,selected?p.accent:WHITE,.95f);
        screen.action(left,yy,width,23,()->{
            choose.run();
            if(v.s.afford&&!v.possible(i)){v.s.afford=false;screen.toast("支付方式已变化，已关闭余额筛选");}
            v.update();
        },text.equals(label)?"":label);
    }
    private void gunOptions(){
        int yy=bottom-164,half=w*38/100;
        choice("裸枪",x,yy,half-2,!v.s.kit,()->v.s.kit=false);
        choice("起装 "+i.rounds()+" 发  +"+number(i.pack()-i.price())+" G",x+half+2,yy,w-half-2,v.s.kit,()->v.s.kit=true);
        for(var mode:Payment.values()){
            int pos=mode.ordinal(),start=(w+4)*pos/3,end=(w+4)*(pos+1)/3;
            choice(mode.label,x+start,yy+27,end-start-4,v.s.payment==mode,()->v.s.payment=mode);
        }
        var due=link.catalog.estimate(v.orderKey(i),v.s.payment,link.inventory);
        String amount=due.enough()?"预估 "+number(due.credits())+" G":"材料不足";
        p.text("材料 · 持有 / 所需",x,yy+56,SOFT,.93f);
        int limit=w-p.width("材料 · 持有 / 所需",.93f)-6;
        p.right(p.fit(amount+"  ›",limit,.93f),x+w,yy+56,due.enough()?p.shade:RED,.93f);
        screen.action(x,yy+52,w,18,()->screen.open("材料明细"),"查看材料单价和扣款明细");
        int n=0;
        for(var e:link.catalog.prices.recipe(i.id()).entrySet()){
            String id=e.getKey(),material=name(get(id));
            int left=x+n%2*(w/2+3),row=yy+71+(n/2)*19,width=w/2-3;
            long have=link.inventory.getOrDefault(id,0L);
            String count=have+"/"+e.getValue();
            if(p.over(left,row,width,17))p.fill(left,row,width,17,0xffeeeeee);
            p.models.draw(p.g,id,left,row,15);
            p.text(p.fit(material,width-p.width(count,.9f)-20,.9f),left+17,row+4,TEXT,.9f);
            p.right(count,left+width-1,row+4,v.s.payment==Payment.G?SOFT:have>=e.getValue()?MINT:RED,.9f);
            String hint=material+" · "+link.catalog.prices.unit(id)+" G / 件 · 点击查看明细";
            screen.action(left,row,width,17,()->screen.open("材料明细"),hint);
            n++;
        }
    }
    void ingredients(ShopPainter paint,int left,int top,int width,int height){
        Item gun=v.selected;
        if(gun==null||!gun.tab().equals("枪械")){
            paint.text("所选商品已变化，请重新选择。",left,top,TEXT);return;
        }
        var due=link.catalog.estimate(v.orderKey(gun),v.s.payment,link.inventory);
        String title=name(gun)+" · "+(v.s.kit?"起装":"裸枪")+" · "+v.s.payment.label;
        paint.text(paint.fit(title,width,1.05f),left,top,TEXT,1.05f);
        int right=left+width;
        paint.text("物资",left,top+25,SOFT);
        paint.right("单价",right-196,top+25,SOFT,1);
        paint.right("持有 / 所需",right-115,top+25,SOFT,1);
        paint.right("扣除",right-75,top+25,SOFT,1);
        paint.right("折合 G",right-4,top+25,SOFT,1);
        paint.rule(left,top+39,width);
        int row=top+44;
        for(var e:link.catalog.prices.recipe(gun.id()).entrySet()){
            String id=e.getKey();
            long have=link.inventory.getOrDefault(id,0L),cost=link.catalog.prices.unit(id),take=due.take().getOrDefault(id,0L);
            boolean shortfall=have<e.getValue()&&v.s.payment!=Payment.G;
            if(paint.over(left,row,width,26))paint.fill(left,row,width,26,0xffededed);
            paint.models.draw(paint.g,id,left+2,row+2,21);
            paint.text(paint.fit(name(get(id)),width-274,.97f),left+28,row+9,TEXT,.97f);
            paint.right(number(cost)+" G",right-196,row+9,TEXT,.96f);
            paint.right(have+" / "+e.getValue(),right-115,row+9,shortfall?RED:TEXT,1);
            paint.right(number(take),right-75,row+9,MINT,1);
            String value=shortfall&&v.s.payment==Payment.MATERIAL?"缺 "+(e.getValue()-have):number(cost*(e.getValue()-take));
            paint.right(value,right-4,row+9,shortfall&&v.s.payment==Payment.MATERIAL?RED:PRICE,1);
            row+=28;
        }
        paint.rule(left,top+186,width);
        String policy=switch(v.s.payment){
            case MATERIAL->"全部枪械材料从背包扣除。";
            case MIXED->"先用背包材料，不足部分按格雷单价补 G。";
            case G->"按全部材料的总价支付，保留背包中的材料。";
        };
        paint.text(policy,left,top+196,SOFT);
        if(v.s.kit)paint.text("另付弹药  "+gun.rounds()+" 发 · "+number(gun.pack()-gun.price())+" G",left,top+213,PRICE);
        paint.text("配送至空投箱",left,top+233,SOFT);
        paint.right(due.enough()?"预估支付 "+number(due.credits())+" G":"材料不足",right,top+232,due.enough()?PRICE:RED,1.1f);
        screen.button("返回商品","back",left,top+height-28,width,28,false,true,screen::onClose);
    }
    private void checkout(){
        if(!i.available()){buy("暂停供应",()->{},false);return;}
        if(v.locked(i)){
            Item gun=tab.equals("弹药")?get(i.fits().getFirst()):i;
            String need=tab.equals("枪械")?i.category()+" "+i.tier():"适配枪型";
            buy("查看会员条件  ·  "+need,()->{v.member(gun);screen.resetFromDetails();},true);
            return;
        }
        long payable=v.price(i);
        if(tab.equals("枪械")){
            var due=link.catalog.estimate(v.orderKey(i),v.s.payment,link.inventory);
            if(!due.enough()){buy("材料不足  ·  查看明细",()->screen.open("材料明细"),true);return;}
            payable=due.credits();
        }
        String missing=link.balance<0?"正在同步账户":link.balance<payable?"还差 "+number(payable-link.balance)+" G":
            v.memory(i.memory())==0?"缺少 1 枚"+i.memory()+"色记忆":"";
        if(!missing.isEmpty()){
            buy(link.balance<0?missing:missing+"  ·  去回收",()->screen.jump(0,0,"","全部","",""),link.balance>=0);
            return;
        }
        String choice=tab.equals("枪械")?v.s.kit?"起装":"裸枪":"";
        if(tab.equals("枪械"))quote("购买"+choice+"  ·  加入空投箱");
        else quote((v.s.shop==0?"购买  ":"加入空投箱  ")+number(payable)+" G"+(i.memory().isEmpty()?"":"  +  "+i.memory()+" 1"));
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
        if(i.available())note(tab.equals("配件")?"送至空投箱，取出后自行安装。":"购买后送至空投箱。",1);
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
        if(link.permits<i.permits())jump("permit","购买军火贸易许可",()->screen.jump(0,1,PERMIT,"许可","",""));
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
        boolean trip=!v.s.old;
        var list=trip?link.trip:link.sell;
        label(trip?"待交数量":"可收数量",list.getOrDefault(i.id(),0L)+" 件",TEXT);
        var total=trip?v.trip:v.old;
        y=bottom-119;
        label((trip?"交货合计":"直接回收")+" · "+total.count()+" 件",number(total.credits())+" G",PRICE,true);
        label("额外记忆","紫 "+total.purple()+"    金 "+total.gold()+"    红 "+total.red(),TEXT);
        note(v.hidden()?"含筛选隐藏的货物，请先查看全组。":trip?"交货后，本趟收益自动到账。":"这批货物可以直接回收。",1);
        if(trip){
            String where=p.fit(link.route,w,.87f);
            p.text(where,x,y+5,SOFT,.87f);screen.action(x,y,w,18,()->screen.open("我的账户"),link.route);
            if(link.delivering())buy("交货处理中…",()->{},false);
            else if(v.hidden())buy("查看本趟全部货物",screen::clearCargoFilters,true);
            else buy(link.route.contains("停留 5 秒")?"交货并回收 · 5 秒":"交货并回收",link::deliver,true);
        }else{
            String key=i.id();
            screen.button("只回收一件  "+i.price()+" G","",x,bottom-57,w,23,false,true,()->link.quote("回收",key));
            if(v.hidden())buy("查看全部可收货物",screen::clearCargoFilters,true);
            else buy("回收全部存货  "+number(total.credits())+" G",()->link.quote("回收","all"),true);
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
            p.center(v.cargo()?"回收合计":"没有选中的商品",left+width/2,cy-7,TEXT,1.15f);
            if(v.cargo()){
                y=cy+12;
                label("待交 · "+v.trip.count()+" 件",number(v.trip.credits())+" G",PRICE,true);
                label("可收 · "+v.old.count()+" 件",number(v.old.credits())+" G",PRICE,true);
                p.center(p.fit(link.route,w,.87f),left+width/2,y+5,SOFT,.87f);
            }
            return;
        }
        y=top+10;
        int offset=i.tier().isEmpty()?0:p.badge(i.tier(),x,y+2)+7;
        p.text(i.category()+(v.cargo()?v.s.old?" · 可直接回收":" · 待交货":""),x+offset,y+5,SOFT);
        boolean gun=tab.equals("枪械"),star=stars.contains(i.id());
        screen.iconButton(star?"saved":"star",x+w-21,y,21,star,star?"取消收藏":"收藏",()->v.star(i));
        if(gun)screen.button(v.s.pin.isEmpty()?"对比":"取消对比","compare",x+w-99,y,73,21,false,true,()->v.s.pin=v.s.pin.isEmpty()?i.id():"");
        String name=name(i);
        float sz=p.width(name,1.37f)>w?1.07f:1.37f;
        p.text(p.fit(name,w,sz),x,y+25,TEXT,sz);
        screen.action(x,y+22,w,20,()->{},i.name()+" · "+i.id());
        int reserved=switch(tab){
            case "枪械"->v.s.pin.isEmpty()?262:288;
            case "会员"->193;case "回收"->236;case "配件","弹药"->174;default->160;};
        y+=43;
        stage(bottom-y-reserved);
        int payHeight=switch(tab){
            case "枪械"->170;case "回收"->125;default->35;};
        payPanel(bottom-payHeight);
        switch(tab){
            case "枪械"->{gunStats();gunOptions();checkout();}
            case "配件","弹药"->parts();
            case "会员"->member();
            case "回收","图鉴"->loot();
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
