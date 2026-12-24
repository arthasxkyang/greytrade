package greytrade;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static greytrade.FindRules.*;
import static greytrade.WorldLedger.*;
import static greytrade.Market.*;
import static greytrade.MarketTest.*;
import static greytrade.LedgerTest.reject;
import static greytrade.TradeRules.IRON;

public final class SupplyMarketTest {
    private static final String GUN="tacz:taurus943", KIT="kit:tacz/taurus943", AMMO="tacz:22wmr";
    private static final String AP="create_armorer:rbapb", PART="tacz:sight_coyote";

    private static void denied(TradeRules.Reason reason, LedgerTest.Attempt action) throws Exception {
        try { action.run(); }
        catch (TradeRules.Denied e) { assert e.reason==reason : e; return; }
        throw new AssertionError("应拒绝 "+reason);
    }

    private static void allGuns(SupplyPrices prices) throws Exception {
        var shop=Market.catalog(prices);
        var all=new EnumMap<TradeRules.Weapon,Integer>(TradeRules.Weapon.class);
        for(var weapon:TradeRules.Weapon.values()) all.put(weapon,1);
        long money=1000000, version=prices.version();
        var state=new State(new TradeRules.Account(PLAYER,0,money,0,all,Memory.ZERO),Pouch.empty(PLAYER),1);
        int guns=0;
        for(var e:NORTH.entrySet()) {
            if(e.getValue().level()==null) continue;
            guns++;
            var id=e.getKey();
            var recipe=prices.recipe(id);
            var full=new TreeMap<String,Long>();
            recipe.forEach((key,n)->full.put(key,n.longValue()));
            String stock=slots(full.entrySet().stream().map(Object::toString).toArray(String[]::new));
            var purchased=reserve(state,shop,new Trade(new Intent(version,id,1,"material"),stock,slots()),prices);
            assert purchased.account().credits()==money && purchased.cargo().equals(Map.of(id,1L));
            var pure=quote(state,shop,new Intent(version,id,1),stock,prices);
            assert pure.take().isEmpty() && pure.next().credits()==money-e.getValue().price();
            var kit=new Intent(version,"kit:"+id.replace(':','/'),1,"mixed");
            var ammo=prices.data().quotes().get(e.getValue().ammo());
            for(var key:full.keySet()) {
                var partial=new TreeMap<>(full);
                partial.remove(key);
                String some=slots(partial.entrySet().stream().map(Object::toString).toArray(String[]::new));
                var mixed=quote(state,shop,kit,some,prices);
                assert mixed.take().equals(partial);
                assert mixed.give().equals(Map.of(id,1L,e.getValue().ammo(),(long)ammo.count()));
                assert mixed.next().credits()==money-ammo.price()-full.get(key)*prices.unit(key);
                denied(TradeRules.Reason.MISSING_ITEMS,
                        ()->quote(state,shop,new Intent(version,id,1,"material"),some,prices));
            }
            var base=quote(state,shop,new Intent(version,kit.key(),1,"material"),stock,prices);
            assert base.take().equals(full) && base.next().credits()==money-ammo.price();
        }
        assert guns==78;
        reject(()->quote(state,shop,new Intent(version,AP,1,"material"),slots(),prices));
        reject(()->quote(state,shop,new Intent(version,PART,1,"mixed"),slots(),prices));
        reject(()->quote(state,shop,new Intent(version,GUN,2,"material"),slots(),prices));
        denied(TradeRules.Reason.STALE_PRICE,()->quote(state,shop,new Intent(4,GUN,1),slots(),prices));
        System.out.println("78 把枪逐一核对原价、纯材料、逐项缺料混付与起装弹药，非枪械拒绝材料支付");
    }

    static WorldLedger legacy(Path world, Catalog catalog) throws Exception {
        var old=new WorldLedger(world,catalog);
        var item=catalog.items().stream().filter(f->f.id().endsWith("/dossier")).findFirst().orElseThrow();
        int index=catalog.items().indexOf(item);
        var rule=catalog.rules().entrySet().stream().filter(e->e.getValue().weight(index)>0).findFirst().orElseThrow();
        int roll=0;
        for(int i=0;i<index;i++) roll+=rule.getValue().weight(i);
        var source=new Box(DIMENSION,Set.of(UUID.randomUUID()),Set.of(1L),rule.getKey(),roll);
        var held=old.submit(request(0,new Reserve(source,true)));
        old.submit(request(1,new Confirm(held.order().request())));
        old.submit(request(2,new Finish(Outcome.DIED)));
        old.submit(request(3,new Sell(Optional.empty())));
        var bought=old.submit(request(4,new Trade(new Intent(4,GUN,1),slots(),slots(stack(GUN,1)))));
        old.submit(request(5,new Resolve(bought.order().request(),Result.COMMIT)));
        assert old.crate(PLAYER).isEmpty();
        return old;
    }

    public static void main(String[] args) throws Exception {
        var base=BundledCatalog.load();
        var world=Files.createDirectory(Path.of("supply-market"));
        long start=legacy(world,base.loot()).state(PLAYER).account().credits();
        var prices=SupplyPrices.open(world,base);
        allGuns(prices);
        long v=prices.version();
        var book=new WorldLedger(world,base.loot(),prices);
        assert book.crate(PLAYER).isEmpty();
        reject(()->book.submit(request(6,new Trade(new Intent(4,GUN,1),slots(),slots(stack(GUN,1))))));
        var goods=book.submit(request(6,new Trade(new Intent(v,IRON,1),slots(),slots(IRON+"=8"))));
        book.submit(request(7,new Resolve(goods.order().request(),Result.COMMIT)));
        assert goods.after().credits()==start-8 && book.crate(PLAYER).isEmpty();

        var ap=request(8,new Trade(new Intent(v,AP,1),"-","-"));
        assert book.submit(ap).after().credits()==start-16;
        assert book.submit(ap).after().credits()==start-16;
        assert book.outstanding(PLAYER)==null && book.crate(PLAYER).equals(Map.of(AP,10L));
        var part=book.submit(request(9,new Trade(new Intent(v,PART,1),"-","-")));
        assert part.after().credits()==start-36 && book.crate(PLAYER).equals(Map.of(AP,10L,PART,1L));
        String tagged="#"+"a".repeat(64);
        var mixed=new Intent(v,KIT,1,"mixed");
        String before=slots(IRON+"=6",IRON+"=4",tagged), after=slots("-",IRON+"=2",tagged);
        reject(()->book.submit(request(10,new Trade(mixed,before,slots("-",IRON+"=2")))));
        reject(()->book.submit(request(10,new Trade(mixed,before,slots("-",IRON+"=2",tagged,stack(GUN,1))))));
        var held=book.submit(request(10,new Trade(mixed,before,after)));
        assert held.after().credits()==part.after().credits()-28-6 && !book.crate(PLAYER).containsKey(GUN);
        var cancel=request(11,new Resolve(held.order().request(),Result.CANCEL));
        assert book.submit(cancel).after().credits()==part.after().credits();
        var retry=book.submit(request(12,new Trade(mixed,before,after)));
        var revised=SupplyPrices.parse(prices.wire()
                .replace(IRON+"\t8\t8\t",IRON+"\t8\t16\t")
                .replace(AMMO+"\t32\t6\t",AMMO+"\t20\t9\t")
                .replace(PERMIT+"\t1\t300\t",PERMIT+"\t1\t200\t"),base);
        assert revised.version()!=v;
        var next=new WorldLedger(world,base.loot(),revised);
        assert next.outstanding(PLAYER).equals(retry) && !next.crate(PLAYER).containsKey(GUN);
        var commit=request(13,new Resolve(retry.order().request(),Result.COMMIT));
        next.submit(commit);
        next.submit(commit);
        assert next.crate(PLAYER).equals(Map.of(AP,10L,PART,1L,GUN,1L,AMMO,32L));
        assert next.submit(ap).after().credits()==start-16;
        reject(()->next.submit(request(14,new Trade(new Intent(v,AP,1),"-","-"))));
        long w=revised.version();
        var paid=next.submit(request(14,new Trade(new Intent(w,KIT,1),"-","-")));
        assert paid.after().credits()==retry.after().credits()-44-9;
        var permit=next.submit(request(15,new Trade(new Intent(w,PERMIT,1),"-","-")));
        assert permit.after().credits()==paid.after().credits()-200;
        var empty=next.submit(request(16,new Trade(new Intent(w,GUN,1,"mixed"),slots(tagged),slots(tagged))));
        assert empty.after().credits()==permit.after().credits()-44 && next.outstanding(PLAYER)==null;

        var last=next.submit(request(17,new Trade(new Intent(w,GUN,1,"mixed"),before,after)));
        next.submit(request(18,new Resolve(last.order().request(),Result.CONFLICT)));
        var restored=new WorldLedger(world,base.loot(),prices);
        assert restored.outstanding(PLAYER).equals(last);
        assert restored.crate(PLAYER).equals(Map.of(AP,10L,PART,1L,GUN,3L,AMMO,52L));
        assert restored.crate(UUID.randomUUID()).isEmpty();
        reject(()->restored.submit(request(19,new Resolve(last.order().request(),Result.COMMIT))));
        reject(()->new WorldLedger(world,base.loot()));
        var log=Files.readString(world.resolve("greytrade/orders.tsv"));
        assert log.lines().filter(line->line.contains("\tsupply\t")&&!line.split("\t")[10].equals("-")).count()==2;
        var damaged=log.replaceFirst("\tsupply\t"+v+"\t","\tsupply\t"+w+"\t");
        for(var name:List.of("orders","backup")) Files.writeString(world.resolve("greytrade/"+name+".tsv"),damaged);
        Files.writeString(world.resolve("greytrade.head"),Journal.digest(damaged.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        reject(()->new WorldLedger(world,base.loot(),prices));
        System.out.println("历史实物单、两版价格、空投清单重放、重复提交、撤销、冲突、旧价与异常快照校验通过");
    }
}
