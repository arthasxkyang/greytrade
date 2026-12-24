package greytrade;

import java.util.*;
import static greytrade.Counter.*;

/** 按 v8 分页和连接内行号模拟延迟回复，不需要游戏或网络。 */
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
    private final Map<FindRules.Find,Long> sell=new HashMap<>(),trip=new HashMap<>();
    private final long pending;
    private int confirms, deliveries;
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
            if (n>=22) trip.put(item,(long)n+1);
        }
        pending=trip.entrySet().stream().mapToLong(e->e.getKey().credits()*e.getValue()).sum();
        var pouch=new FindRules.Pouch(owner,1,trip,sell,discovered);
        rows=list(data,descriptions(),new WorldLedger.State(account,pouch,0));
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
                return new Page("page","4000 G · 紫 4 金 3 红 2 证 1 待撤 "+pending+" G",
                        "主世界 出生点 (209, 73, 79) 距 1 格 · 停留 5 秒 · 冷却 0 秒 · 铁 88 钻 10",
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
                if ("回收".equals(r.tab())) {
                    for (var e:sell.entrySet()) {
                        boolean all=r.key().equals("all");
                        if (!all && !e.getKey().id().equals(r.key())) continue;
                        long units=all?e.getValue():1;
                        delta+=e.getKey().credits()*units;
                        int color=colors.indexOf(e.getKey().color());
                        if (color>=0) changes[color]+=units;
                    }
                }
                issued=UUID.randomUUID().toString();
                String change="变动 "+delta+" G · 紫 "+changes[0]+" 金 "+changes[1]+" 红 "+changes[2]+" 证 "+pass;
                return new Page("view",r.label(),change+"\n结余 0 G · 紫 0 金 0 红 0 证 0\n"+text,List.of(),issued,0);
            }
            case "confirm" -> {
                assert issued.equals(f[1]);
                confirms++;
                return Page.note("result","成交 #0 · 核对");
            }
            case "deliver" -> {
                deliveries++;
                return Page.note("result","已受理交货，请查看行程提示");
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
        assert link.dialog==null && confirms==0 && deliveries==0;
        assert link.balance==4000 && link.purple==4 && link.gold==3 && link.red==2 && link.permits==1;
        assert link.iron==88 && link.diamond==10 && link.pendingValue==pending && link.route.contains("出生点");
        assert link.seen.size()==35 && link.levels.size()==7 && link.levels.get("PISTOL")==3 && link.levels.get("RIFLE")==0;
        assert link.sell.size()==sell.size() && link.trip.size()==trip.size();
        sell.forEach((k,v)->{ assert link.sell.get(k.id()).equals(v); });
        trip.forEach((k,v)->{ assert link.trip.get(k.id()).equals(v); });
        for (var r:rows) {
            if (List.of("待撤","图鉴").contains(r.tab())) continue;
            String key=r.tab().equals("会员")?r.key()+":"+r.quantity():r.key();
            link.quote(r.tab(),key); drain();
            boolean denied=r.info().startsWith("暂停供应") || key.equals("PISTOL:3") || r.tab().equals("扩展");
            assert link.dialog.type().equals(denied?"info":"view") : key+" "+link.dialog;
            link.dismiss();
        }
        assert confirms==0 && deliveries==0;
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
        link.dismiss(); link.deliver(); link.deliver(); drain();
        assert deliveries==1;
        now+=6100; link.tick(); drain();
        assert deliveries==1 && confirms==1;
        link.dismiss(); link.quote("回收","all"); drain(); link.confirm();
        now+=125; link.tick();
        assert body.startsWith("confirm|");
        body=null; now+=6100; link.tick(); link.confirm();
        assert !link.busy && link.dialog.type().equals("error") && body==null;
        link.accept(id,Page.note("result","成交 #0 · 迟到"));
        assert link.dialog.type().equals("error") && link.log.size()==1;
    }
    public static void main(String[] args) throws Exception {
        new ShopLinkTest().check();
        System.out.println("三店 v8 货单、会员、报价、确认、节流和迟到回执检查通过");
    }
}
