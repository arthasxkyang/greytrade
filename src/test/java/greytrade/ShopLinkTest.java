package greytrade;

import java.util.*;
import static greytrade.ShopCatalog.Payment.*;
import static greytrade.Counter.*;

/** 按 v12 分页和连接内行号模拟延迟回复，不需要游戏或网络。 */
public final class ShopLinkTest {
    private long now=1000,last=-1000,id;
    private String body;
    private final ShopLink link=new ShopLink((tag,message)->{
        assert body==null && now-last>=125 && tag>id && message.length()<=192;
        last=now; id=tag; body=message;
    },new ShopLink.Pacer(()->now));
    private final Counter counter=new Counter();
    private final TradeRules.Account account;
    private final BundledCatalog data;
    private final List<Row> rows;
    private final Map<FindRules.Find,Long> sell=new HashMap<>();
    private final long resaleValue;
    private int confirms;
    private String issued;

    private ShopLinkTest() throws Exception {
        data=BundledCatalog.load();
        UUID owner=UUID.randomUUID();
        account=TradeRules.Account.initial(owner);
        var discovered=new HashSet<String>();
        int n=0;
        for (var item:data.loot().items()) {
            if (++n==36) break;
            discovered.add(item.id());
            if (n<=30) sell.put(item,(long)n);
        }
        resaleValue=sell.entrySet().stream().mapToLong(e->e.getKey().credits()*e.getValue()).sum();
        // 首次开箱记录、旧账待补发与实际携带的搜获物彼此独立。
        discovered.remove(data.loot().items().getFirst().id());
        discovered.add(data.loot().items().getLast().id());
        var pouch=new FindRules.Pouch(owner,1,Map.of(data.loot().items().getLast(),2L),
                Map.of(data.loot().items().get(34),1L),discovered);
        rows=list(data,descriptions(),new WorldLedger.State(account,pouch,0),sell);
    }
    private Page reply() {
        assert body!=null;
        var f=body.split("\\|",-1);
        body=null;
        switch(f[0]) {
            case "page" -> {
                int index=Integer.parseInt(f[2]), size=Integer.parseInt(f[3]);
                assert size==8 && f[5].length()<=64;
                var list=rows.stream().filter(r->r.matches(f[1],f[5],account,false)).toList();
                int begin=Math.min(index*size,list.size());
                counter.rows=list.subList(begin,Math.min(begin+size,list.size()));
                return new Page("page","4000 G · 紫 4 金 3 红 2 证 1 可收 "+resaleValue+" G",
                        "随地回收 · 冷却 0 秒 · 待入包 2 件 · 铁 88 钻 10",
                        counter.rows.stream().map(Row::label).toList(),"",Math.max(1,(list.size()+size-1)/size));
            }
            case "view" -> {
                var r=counter.rows.get(Integer.parseInt(f[1]));
                String text=r.key()+"\n"+r.info();
                if (r.info().startsWith("暂停供应") || r.tab().equals("扩展") || r.key().equals("PISTOL") && r.quantity()==3)
                    return Page.note("info",r.label()+"\n条件不符\n"+text);
                long delta=-r.price(),pass=r.key().equals(Market.PERMIT)?1:0;
                long[] changes=new long[3];
                var colors=List.of("紫","金","红");
                if ("会员".equals(r.tab())) pass=-data.membership().get(new TradeRules.Level(
                        TradeRules.Weapon.valueOf(r.key()),r.quantity())).permits();
                if (!r.color().isEmpty()) changes[colors.indexOf(r.color())]=-1;
                var taken=new TreeMap<String,Long>();
                if ("回收".equals(r.tab())) {
                    for (var e:sell.entrySet()) {
                        boolean all=r.key().equals("all");
                        if (!all && !e.getKey().id().equals(r.key())) continue;
                        long units=all?e.getValue():1;
                        taken.put(e.getKey().id(),units);
                        delta+=e.getKey().credits()*units;
                        int color=colors.indexOf(e.getKey().color());
                        if (color>=0) changes[color]+=units;
                    }
                }
                issued=UUID.randomUUID().toString();
                String change="变动 "+delta+" G · 紫 "+changes[0]+" 金 "+changes[1]+" 红 "+changes[2]+" 证 "+pass;
                return new Page("view",r.label(),change+"\n结余 0 G · 紫 0 金 0 红 0 证 0\n"+(taken.isEmpty()?"":"扣除 "+taken+"\n")+text,List.of(),issued,0);
            }
            case "confirm" -> {
                assert issued.equals(f[1]);
                confirms++;
                return Page.note("result","成交 #0 · 核对");
            }
            default -> throw new AssertionError(f[0]);
        }
    }
    private void advance() {
        now+=125; link.tick();
        if (body!=null) link.accept(id,reply());
    }
    private void drain() {
        for (int i=0;i<100 && (body!=null || link.busy || link.syncing);i++) advance();
        assert body==null && !link.busy && !link.syncing;
    }
    private void check() {
        link.refresh();
        var stale=reply();
        long old=id;
        link.quote("枪械","kit:tacz/ak47");
        link.accept(old,stale);
        assert link.busy && link.balance==-1;
        drain();
        assert link.dialog.type().equals("view") && link.dialog.title().startsWith("起装");
        link.dismiss(); drain();
        assert link.dialog==null && confirms==0;
        assert link.balance==4000 && link.purple==4 && link.gold==3 && link.red==2 && link.permits==1;
        assert link.iron==88 && link.diamond==10 && link.resaleValue==resaleValue && link.route.equals("随地回收 · 冷却 0 秒 · 待入包 2 件");
        assert link.seen.size()==35 && link.levels.size()==7 && link.levels.get("PISTOL")==3 && link.levels.get("RIFLE")==0;
        assert link.sell.size()==sell.size();
        assert !link.seen.contains(data.loot().items().getFirst().id());
        assert link.sell.containsKey(data.loot().items().getFirst().id());
        sell.forEach((k,v)->{ assert link.sell.get(k.id()).equals(v); });
        for (var r:rows) {
            if (r.tab().equals("图鉴")) continue;
            String key=r.tab().equals("会员")?r.key()+":"+r.quantity():r.key();
            link.quote(r.tab(),key); drain();
            boolean denied=r.info().startsWith("暂停供应") || key.equals("PISTOL:3") || r.tab().equals("扩展");
            assert link.dialog.type().equals(denied?"info":"view") : key+" "+link.dialog;
            link.dismiss();
        }
        assert confirms==0;
        for (int test=0;test<4;test++) {
            link.quote("枪械","tacz:ak47");
            advance(); now+=125; link.tick();
            var p=reply();
            var invalid=new Page("view",test==0?"其他枪械":p.title(),
                    test==1?p.text().replace("tacz:ak47","tacz:m4a1"):test==2?p.text().replaceFirst("变动 -[0-9]+","变动 -1"):p.text(),
                    List.of(),test==3?"错误确认号":p.token(),0);
            link.accept(id,invalid); link.confirm();
            assert !link.busy && link.dialog.type().equals("error") && confirms==0;
            link.dismiss();
        }
        link.quote("供货",Market.PERMIT); drain();
        now+=30001; link.confirm(); drain();
        assert confirms==0 && link.dialog.type().equals("error");
        link.dismiss(); link.quote("供货",Market.PERMIT); drain();
        link.confirm(); link.confirm(); link.dismiss(); drain();
        assert confirms==1 && link.log.size()==1 && link.dialog.type().equals("result");
        link.dismiss(); link.quote("回收","all"); drain(); link.confirm();
        now+=125; link.tick();
        assert body.startsWith("confirm|");
        body=null; now+=6100; link.tick(); link.confirm();
        assert !link.busy && link.dialog.type().equals("error") && body==null;
        link.accept(id,Page.note("result","成交 #0 · 迟到"));
        assert link.dialog.type().equals("error") && link.log.size()==1;
    }
    private static Page hello(SupplyPrices prices) {
        return new Page("hello",Long.toString(prices.version()),prices.wire(),List.of(),"",0);
    }
    private static Page page(long value,List<String> labels) {
        return new Page("page","4000 G · 紫 1 金 2 红 3 证 1 可收 "+value+" G",
            "随地回收 · 冷却 0 秒 · 待入包 0 件 · 铁 0 钻 0",labels,"",1);
    }
    private void stockChanges() {
        String key="greytrade:find/recorder";
        var title="回收 1 件 · "+rows.stream().filter(r->r.tab().equals("图鉴") && r.key().equals(key)).findFirst().orElseThrow().label();
        String single=title+" ×3",all="整单回收 · 3 件";
        var full=page(960,List.of(all,single));
        var reduced=page(640,List.of("整单回收 · 2 件",title+" ×2"));
        String summary="变动 320 G · 紫 0 金 1 红 0 证 0\n扣除 {"+key+"=1}\n"+key+"\n持有 3";
        String token=UUID.randomUUID().toString();
        var quote=new Page("view",single,summary,List.of(),token,0);
        for (int test=0;test<7;test++) {
            var calls=new ArrayList<String>();
            var client=new ShopLink((tag,body)->{id=tag;calls.add(body);},new ShopLink.Pacer(()->now));
            client.inventory(Map.of(key,3L));
            client.sell.put(key,3L);
            boolean whole=test==4 || test==5;
            client.quote("回收",whole?"all":key);
            assert calls.getFirst().startsWith("page|回收|");
            client.accept(id,test==0?reduced:full);
            if (test!=0) {
                now+=125;client.tick();
                assert calls.getLast().startsWith("view|");
                String bulk="变动 960 G · 紫 0 金 3 红 0 证 0\n扣除 {"+key+"=3}\nall\n回收主背包和快捷栏中的搜获物";
                client.accept(id,switch(test) {
                    case 1 -> new Page("view",single,summary.replace("持有 3","持有 2"),List.of(),token,0);
                    case 2 -> new Page("view",single,summary.replace("320 G","319 G"),List.of(),token,0);
                    case 4 -> new Page("view",all,bulk.replace(key,"greytrade:find/coin"),List.of(),token,0);
                    case 5 -> new Page("view",all,bulk,List.of(),token,0);
                    default -> quote;
                });
            }
            if (test==3) client.inventory(Map.of(key,2L));
            if (test<5) {
                assert client.dialog.type().equals(test==2?"error":"info");
                client.confirm();
                now+=125;client.tick();
                assert calls.stream().noneMatch(s->s.startsWith("confirm|"));
                if (test==2) continue;
                assert calls.getLast().equals("page|回收|0|8|0|");
                client.accept(id,reduced);
                assert client.sell.equals(Map.of(key,2L)) && client.resaleValue==640;
            } else {
                assert client.dialog.type().equals("view");
                assert client.summary(client.dialog).contains("航空黑匣子 ×"+(whole?3:1));
                now+=125;client.confirm();client.confirm();
                assert calls.getLast().equals("confirm|"+token);
                client.inventory(whole?Map.of():Map.of(key,2L));
                client.accept(id,Page.note("result","成交 #0 · 背包搜获物"));
                now+=125;client.tick();
                assert calls.getLast().equals("page|回收|0|8|0|");
                client.accept(id,whole?page(0,List.of("整单回收 · 0 件")):reduced);
                assert client.sell.equals(whole?Map.of():Map.of(key,2L));
                assert !client.syncing && calls.size()==4 && client.log.size()==1;
            }
        }
        for (var invalid:List.of(page(959,full.labels()),page(960,List.of(all,title+" ×4")),
                page(960,List.of(all,title+" ×2",title+" ×1")))) {
            var client=new ShopLink((tag,body)->id=tag,new ShopLink.Pacer(()->now));
            client.refresh();
            client.accept(id,invalid);
            assert client.dialog.type().equals("error") && client.sell.isEmpty();
        }
    }
    private void supply() throws Exception {
        var base=SupplyPrices.defaults(data);
        var a=ShopCatalog.sync(hello(base));
        assert a.product(TradeRules.IRON).price()==8 && a.product(TradeRules.IRON).qty()==8;
        assert a.product("create_armorer:rbapb").qty()==10 && a.product("create_armorer:rbapb").price()==8;
        var changed=SupplyPrices.parse(base.wire()
            .replace("minecraft:iron_ingot\t8\t8\t","minecraft:iron_ingot\t8\t16\t")
            .replace("tacz:762x39\t30\t28\t","tacz:762x39\t10\t11\t")
            .replace("tacz:sight_coyote\t1\t20\t","tacz:sight_coyote\t1\t50\t")
            .replace("greytrade:northern_permit\t1\t300\t","greytrade:northern_permit\t1\t15\t"),data);
        var b=ShopCatalog.sync(hello(changed));
        assert b.product("tacz:sight_coyote").price()==50 && b.product(Market.PERMIT).price()==15;
        String gun="tacz:ak47",kit="kit:tacz/ak47";
        assert b.product(gun).price()==320 && b.product(gun).pack()==331 && b.product(gun).rounds()==10;
        assert a.product(gun).price()==296 && a.product(gun).pack()==324 && a.product(gun).rounds()==30;
        assert ShopCatalog.get(gun).pack()==348;
        try {
            ShopCatalog.sync(new Page("hello",hello(base).title(),changed.wire(),List.of(),"",0));
            throw new AssertionError("不同版本的价格表通过校验");
        } catch (java.io.IOException expected) {}
        int guns=0;
        for(var item:b.shelf) {
            if(!item.tab().equals("枪械")) continue;
            guns++;
            var full=new HashMap<String,Long>();
            changed.recipe(item.id()).forEach((id,n)->full.put(id,(long)n));
            String pack="kit:"+item.id().replace(':','/');
            assert b.estimate(item.id(),MATERIAL,full).enough() && b.estimate(item.id(),MATERIAL,full).credits()==0;
            assert b.estimate(item.id(),MIXED,full).take().equals(full);
            assert !b.estimate(item.id(),MATERIAL,Map.of()).enough();
            assert b.estimate(pack,MATERIAL,full).credits()==b.product(item.ammo()).price();
            assert b.estimate(pack,MIXED,Map.of()).credits()==item.pack();
            assert b.estimate(pack,G,full).take().isEmpty() && b.estimate(pack,G,full).credits()==item.pack();
        }
        assert guns==78;
        var server=list(changed.data(),descriptions(),new WorldLedger.State(account,FindRules.Pouch.empty(account.owner()),0));
        var row=server.stream().filter(r->kit.equals(r.key())).findFirst().orElseThrow();
        var calls=new ArrayList<String>();
        var client=new ShopLink((tag,message)->{ id=tag; calls.add(message); },new ShopLink.Pacer(()->now),b);
        client.inventory(Map.of(TradeRules.IRON,30L,"minecraft:gold_ingot",2L));
        var due=b.estimate(kit,MIXED,client.inventory);
        assert due.credits()==251 && due.take().equals(Map.of(TradeRules.IRON,24L,"minecraft:gold_ingot",2L));
        var view=new ShopView(client,1);
        client.levels.put("RIFLE",2);
        view.s.kit=true; client.balance=251;
        assert view.selected.id().equals(gun) && view.price(view.selected)==331 && view.possible(view.selected);
        view.s.payment=G;
        assert !view.possible(view.selected);
        client.quote("枪械",kit,MATERIAL);
        assert client.dialog.type().equals("error") && calls.isEmpty();
        client.dismiss();
        for(int attempt=0;attempt<5;attempt++){
            now+=125;
            client.quote("枪械",kit,MIXED);
            assert calls.getLast().startsWith("page|枪械|");
            client.accept(id,new Page("page","500 G · 紫 0 金 0 红 0 证 0 可收 0 G","随地回收 · 冷却 0 秒 · 待入包 0 件 · 铁 30 钻 0",List.of(row.label()),"",1));
            now+=125; client.tick();
            assert calls.getLast().equals("view|0|mixed");
            String text="变动 -251 G · 紫 0 金 0 红 0 证 0\n结余 249 G · 紫 0 金 0 红 0 证 0\n交付 {tacz:ak47=1, tacz:762x39=10}"+
                "\n扣除 {minecraft:iron_ingot=24, minecraft:gold_ingot=2}\n配送 空投箱\n"+kit+"\n"+row.info();
            text=switch(attempt) {
                case 0 -> text.replace("=24,","=23,");
                case 1 -> text.replace("-251","-250");
                case 2 -> text.replace("=10}","=30}");
                case 3 -> text.replace("配送 空投箱","配送 背包");
                default -> text;
            };
            client.accept(id,new Page("view",row.label(),text,List.of(),UUID.randomUUID().toString(),0));
            if(attempt==4){
                assert client.dialog.type().equals("view");
                String bill=client.summary(client.dialog);
                assert bill.contains("铁锭 ×24") && bill.contains("配送 空投箱") && bill.contains("材料补 G") && bill.contains("起装");
            }else assert client.dialog.type().equals("error");
            client.dismiss();
        }
        now+=125;client.showCrate();
        assert calls.getLast().equals("crate");
        client.accept(id,new Page("crate","待投放","tacz:ak47=1\ntacz:762x39=10",List.of("按当前位置投放"),"15",0));
        assert client.dialog.type().equals("crate") && client.crate.equals(Map.of("tacz:ak47",1L,"tacz:762x39",10L));
        client.dismiss();now+=125;client.showCrate();
        client.accept(id,new Page("crate","待投放","",List.of(),"16",0));
        assert client.crate.isEmpty() && calls.stream().noneMatch(s->s.startsWith("confirm|"));
    }
    private void deliveries() {
        String token=UUID.randomUUID()+"."+UUID.randomUUID()+"_storage-"+Long.MAX_VALUE;
        String cargo="tacz:ak47=1\ntacz:762x39=10";
        var waiting=new Page("crate","待投放",cargo,List.of("在当前位置呼叫投放"),"21",0);
        var flying=new Page("crate","投放中",cargo,List.of("209 73 79 · 约 45 秒到呼叫高度","下一批 0 种"),token+".22",0);
        var arrived=new Page("crate","已落地",cargo,List.of("209 73 79 · 300 秒","任何人可领取"),token+".23",0);
        var opened=new Page("public_crate",arrived.title(),cargo,arrived.labels(),arrived.token(),0);
        var partial=new Page("crate","已落地","tacz:762x39=10",List.of("已领取部分物品"),token+".24",0);
        var empty=Page.note("info","本箱已领空，货箱已移除。");
        var calls=new ArrayList<String>();
        var client=new ShopLink((tag,body)->{id=tag;calls.add(body);},new ShopLink.Pacer(()->now));
        client.showCrate();
        assert calls.equals(List.of("crate"));
        client.accept(id,waiting);
        now+=125;client.collect();client.dispatch();client.dispatch();client.dismiss();
        assert calls.equals(List.of("crate","dispatch|21|chute")) && client.busy;
        long sent=id;
        client.accept(id,flying);
        now+=999;client.tick();client.dispatch();client.collect();
        assert client.dialog==flying && calls.size()==2;
        now++;client.tick();client.showCrate();
        assert calls.size()==3 && calls.getLast().equals("crate") && client.checkingCrate() && !client.busy;
        client.accept(sent,waiting);
        assert client.dialog==flying && client.checkingCrate();
        client.accept(id,arrived);
        now+=1000;client.tick();client.dispatch();client.collect();
        assert calls.size()==4 && calls.getLast().equals("inspect|"+arrived.token());
        client.accept(id,arrived);
        now+=125;client.collect();client.collect();
        assert calls.size()==5 && calls.getLast().equals("collect|"+arrived.token());
        client.accept(id,partial);
        now+=200;client.collect();
        assert calls.size()==5 && client.crate.equals(Map.of("tacz:762x39",10L));
        now+=600;client.collect();
        assert calls.size()==6 && calls.getLast().equals("collect|"+partial.token());
        client.accept(id,empty);
        now+=1200;client.tick();client.dispatch();
        assert calls.size()==6 && client.crate.isEmpty() && client.dialog==empty;
        client.dismiss();client.showCrate();client.accept(id,flying);
        now+=1000;client.tick();
        long old=id;
        client.dismiss();
        now+=1200;client.tick();
        assert client.dialog==null && calls.size()==8;
        client.showCrate();client.accept(old,arrived);
        assert client.dialog==null && client.busy;
        client.accept(id,waiting);
        now+=125;client.dispatch();
        now+=6100;client.tick();client.accept(id,flying);
        now+=1200;client.tick();client.dispatch();
        assert calls.size()==10 && client.dialog.type().equals("error") && client.crate.isEmpty();
        client.dismiss();client.showCrate();
        client.accept(id,new Page("crate","待投放",cargo,List.of(),"0|chute",0));
        client.dispatch();
        assert client.dialog.type().equals("error") && calls.size()==11;

        // 右键公开箱不查询自己的待投放清单，也不能使用过期凭据领取。
        calls.clear();
        var guest=new ShopLink((tag,body)->{id=tag;calls.add(body);},new ShopLink.Pacer(()->now));
        guest.openPublic(opened);guest.refresh();guest.dispatch();guest.accept(0,Page.note("award","搜获物已入包"));
        assert guest.publicOnly() && guest.inCrate() && guest.crate.size()==2 && calls.isEmpty();
        now+=1000;guest.tick();
        long previous=id;
        assert calls.equals(List.of("inspect|"+arrived.token()));
        guest.accept(id,partial);
        guest.openPublic(opened);
        assert guest.crate.equals(Map.of("tacz:762x39",10L));
        now+=125;guest.showCrate();
        assert calls.getLast().equals("inspect|"+partial.token());
        guest.accept(previous,arrived);
        assert guest.dialog==partial && guest.checkingCrate();
        guest.accept(id,partial);
        now+=125;guest.collect();
        assert calls.getLast().equals("collect|"+partial.token());
        long collect=id;
        guest.accept(id,empty);guest.accept(collect,arrived);
        now+=1200;guest.tick();guest.collect();guest.showCrate();
        assert calls.size()==3 && guest.crate.isEmpty() && guest.dialog==empty;
        for(int result=0;result<4;result++){
            var watching=new ShopLink((tag,body)->{id=tag;calls.add(body);},new ShopLink.Pacer(()->now));
            watching.openPublic(opened);
            now+=1000;watching.tick();
            int size=calls.size();
            switch(result){
                case 0 -> watching.accept(id,Page.note("error","空投箱已过期。"));
                case 1 -> watching.accept(id,waiting);
                case 2 -> {now+=6100;watching.tick();watching.accept(id,arrived);}
                case 3 -> watching.accept(id,empty);
            }
            now+=1100;watching.tick();watching.collect();watching.dispatch();
            assert calls.size()==size && watching.crate.isEmpty();
            assert watching.dialog.type().equals(result==3?"info":"error");
        }
        for(String invalid:List.of("", "a".repeat(150),"a|b","a\nb")){
            var broken=new ShopLink((tag,body)->{throw new AssertionError(body);});
            broken.openPublic(new Page("public_crate","已落地",cargo,List.of(),invalid,0));
            broken.collect();broken.tick();
            assert broken.dialog.type().equals("error");
        }
    }
    public static void main(String[] args) throws Exception {
        new ShopLinkTest().check();
        new ShopLinkTest().stockChanges();
        new ShopLinkTest().supply();
        new ShopLinkTest().deliveries();
        System.out.println("三店货单、会员、同步调价、枪械支付、公共空投箱、分批领取及迟到回执检查通过");
    }
}
