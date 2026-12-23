package greytrade;

import java.nio.file.*;
import java.util.*;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;
import static greytrade.Market.*;

public final class MarketTest {
    static final UUID PLAYER = new UUID(9876,3);
    static Order request(long rev, Action action) {
        return new Order(PLAYER,UUID.randomUUID(),rev,action);
    }
    static String slots(String... entries) {
        var list = new ArrayList<>(List.of(entries));
        while (list.size()<36) list.add("-");
        return String.join(",",list);
    }
    static String stack(String id, int count) {
        return "@"+id+"~"+SAMPLES.get(id).digest()+"="+count;
    }
    public static void main(String[] args) throws Exception {
        var data = BundledCatalog.load();
        var catalog = data.loot();
        Path world = Files.createDirectory(Path.of("market"));
        var ledger = new WorldLedger(world,catalog);
        var item = catalog.items().stream().filter(f->f.id().endsWith("/dossier")).findFirst().orElseThrow();
        int index = catalog.items().indexOf(item);
        var rule = catalog.rules().entrySet().stream().filter(e->e.getValue().weight(index)>0).findFirst().orElseThrow();
        int roll = 0;
        for (int i=0;i<index;i++) roll+=rule.getValue().weight(i);
        var box = new Box(DIMENSION,Set.of(UUID.randomUUID()),Set.of(1L),rule.getKey(),roll);
        UUID other = new UUID(9876,4);
        for (int i=0;i<16;i++) {
            var source = new Box(DIMENSION,Set.of(UUID.randomUUID()),Set.of((long)i),rule.getKey(),roll);
            var ref = UUID.randomUUID();
            ledger.submit(new Order(other,ref,2*i,new Reserve(source,true)));
            ledger.submit(new Order(other,UUID.randomUUID(),2*i+1,new Confirm(ref)));
        }
        ledger.submit(new Order(other,UUID.randomUUID(),32,new Finish(Outcome.EXTRACTED)));
        ledger.submit(new Order(other,UUID.randomUUID(),33,new Sell(Optional.empty())));
        var reserve = ledger.submit(request(0,new Reserve(box,true)));
        ledger.submit(request(1,new Confirm(reserve.order().request())));
        ledger.submit(request(2,new Finish(Outcome.DIED)));
        var a = ledger.submit(request(3,new Sell(Optional.empty()))).after();
        assert a.credits()>=332;
        var rich = new TradeRules.Account(PLAYER,0,Long.MAX_VALUE,20,a.tiers(),a.memory());
        var state = new State(rich,Pouch.empty(PLAYER),1);
        assert ledger.shop.offers().size()==47;
        for (var entry : ledger.shop.offers().entrySet()) {
            String id = entry.getKey();
            var offer = entry.getValue();
            var next = Market.reserve(state,ledger.shop,new Trade(new Intent(4,id,1),slots(),slots(id+"="+offer.units())));
            assert next.credits()==Long.MAX_VALUE-offer.credits();
        }
        int open = 0;
        for (var entry : data.attachments().entrySet()) {
            String id = entry.getKey();
            var part = entry.getValue();
            var cost = part.cost(2);
            var buyer = new TradeRules.Account(PLAYER,0,2*part.credits(),0,a.tiers(),cost);
            var funded = new State(buyer,state.pouch(),1);
            var intent = new Intent(4,id,2);
            var order = new Trade(intent,slots(),slots(stack(id,1),stack(id,1)));
            var paid = Market.reserve(funded,ledger.shop,order);
            assert paid.memory().equals(Memory.ZERO) && paid.credits()==0;
            var held = new Receipt(request(0,order),buyer,paid,1,null);
            assert Market.resolve(paid,held,Result.CANCEL).memory().equals(cost);
            assert Market.resolve(paid,held,Result.CANCEL).credits()==buyer.credits();
            assert Market.resolve(paid,held,Result.COMMIT).memory().equals(Memory.ZERO);
            assert Market.resolve(paid,held,Result.CONFLICT).memory().equals(Memory.ZERO);
            LedgerTest.reject(()->Market.reserve(funded,ledger.shop,new Trade(intent,slots(),slots(stack(id,2)))));
            LedgerTest.reject(()->Market.reserve(funded,ledger.shop,new Trade(intent,slots(),slots(id+"=1",id+"=1"))));
            if (TECH.get(id).status()==Status.OPEN) open++;
        }
        assert open==112;
        System.out.println("泰克 126 项双件扣款、三色撤销、冲突保留与组件校验通过，112 项开放");
        var all = new EnumMap<>(rich.tiers());
        for (var type : TradeRules.Weapon.values()) all.put(type,1);
        var veteran = new State(new TradeRules.Account(PLAYER,0,Long.MAX_VALUE,20,all,a.memory()),state.pouch(),1);
        int extras = 0;
        for (var entry : data.quotes().entrySet()) if (entry.getValue().kind()==BundledCatalog.Kind.EXTRA) {
            try { quote(veteran,ledger.shop,new Intent(4,entry.getKey(),1),slots()); throw new AssertionError(entry.getKey()); }
            catch (TradeRules.Denied ex) { assert ex.reason==TradeRules.Reason.UNKNOWN_ITEM; }
            extras++;
        }
        assert extras==9;
        int guns = 0;
        for (var e : NORTH.entrySet()) {
            var q = e.getValue();
            if (q.level()==null) continue;
            guns++;
            String gun = e.getKey(), ammo = q.ammo(), kit = "kit:"+gun.replace(':','/');
            var tiers = new EnumMap<>(rich.tiers());
            tiers.put(q.level().type(),q.level().tier());
            var buyer = new State(new TradeRules.Account(PLAYER,0,10000,0,tiers,a.memory()),state.pouch(),1);
            var batch = NORTH.get(ammo);
            String g = stack(gun,1), b = stack(ammo,batch.count());
            LedgerTest.reject(()->quote(buyer,ledger.shop,new Intent(4,gun,2),slots()));
            LedgerTest.reject(()->quote(buyer,ledger.shop,new Intent(4,kit,2),slots()));
            var one = new Intent(4,kit,1);
            assert Market.reserve(buyer,ledger.shop,new Trade(one,slots(),slots(g,b))).credits()==10000-q.price()-batch.price();
            assert Market.reserve(buyer,ledger.shop,new Trade(new Intent(4,gun,1),slots(),slots(g))).credits()==10000-q.price();
            assert Market.reserve(buyer,ledger.shop,new Trade(new Intent(4,ammo,1),slots(),slots(b))).credits()==10000-batch.price();
            LedgerTest.reject(()->Market.reserve(buyer,ledger.shop,new Trade(one,slots(),slots(g))));
            LedgerTest.reject(()->Market.reserve(buyer,ledger.shop,new Trade(one,slots(),slots(g,ammo+"="+batch.count()))));
            if (!rich.unlocked(q.level())) {
                try { quote(state,ledger.shop,one,slots()); throw new AssertionError(gun); }
                catch (TradeRules.Denied ex) { assert ex.reason==TradeRules.Reason.LOCKED; }
            }
        }
        LedgerTest.reject(()->Market.reserve(state,ledger.shop,new Trade(new Intent(4,"tacz:22wmr",3),
                slots(),slots(stack("tacz:22wmr",96)))));
        String ammoId = "tacz:22wmr";
        String full = stack(ammoId,64), half = stack(ammoId,32);
        var three = new Intent(4,ammoId,3);
        assert Market.reserve(state,ledger.shop,new Trade(three,slots(),slots(full,half))).credits()==Long.MAX_VALUE-36;
        LedgerTest.reject(()->Market.reserve(state,ledger.shop,new Trade(three,slots(),
                slots(full,half.replace(SAMPLES.get(ammoId).digest(),SAMPLES.get("tacz:9mm").digest())))));
        LedgerTest.reject(()->Market.reserve(state,ledger.shop,new Trade(three,slots(),
                slots(full,"@tacz:22wmr~"+"a".repeat(64)+"=32"))));
        LedgerTest.reject(()->quote(state,ledger.shop,new Intent(4,"kit:tacz/22wmr",1),slots()));
        int gates = 0;
        for (var e : NORTH.entrySet()) {
            if (e.getValue().level()!=null) continue;
            String id = e.getKey();
            for (var weapon : TradeRules.Weapon.values()) {
                int threshold = data.quotes().values().stream().filter(q->q.ammo().equals(id)
                        && q.level().type()==weapon).mapToInt(q->q.level().tier()).max().orElse(0);
                boolean starter = data.quotes().values().stream().anyMatch(q->q.ammo().equals(id)
                        && q.level().equals(new TradeRules.Level(TradeRules.Weapon.PISTOL,3)));
                for (int tier=1;tier<=3;tier++) {
                    var tiers = new EnumMap<>(rich.tiers());
                    tiers.put(weapon,tier);
                    var buyer = new State(new TradeRules.Account(PLAYER,0,10000,0,tiers,a.memory()),state.pouch(),1);
                    boolean allowed = starter || tier<=threshold;
                    try {
                        var sale = quote(buyer,ledger.shop,new Intent(4,id,2),slots());
                        assert allowed && sale.give().get(id)==2L*e.getValue().count();
                        assert sale.next().credits()==10000-2*e.getValue().price();
                    } catch (IllegalArgumentException ex) {
                        assert !allowed && "尚未解锁适配枪种".equals(ex.getMessage());
                    }
                    gates++;
                }
            }
        }
        assert gates==504;
        assert guns==78 && NORTH.size()==102;
        LedgerTest.reject(()->quote(state,ledger.shop,new Intent(4,"create_armorer:40mmhe",1),slots()));
        System.out.println("北方 78 枪、24 弹、504 组会员条件、9 件禁售、单枪限购、逐枪起装与组件校验通过");
        int limit = 64<<20;
        assert Journal.fits(limit-600,88,1) && !Journal.fits(limit-600,89,1);
        var nearlyFull = new TradeRules.Account(PLAYER,Long.MAX_VALUE-1,100,0,a.tiers(),a.memory());
        LedgerTest.reject(()->Market.reserve(new State(nearlyFull,state.pouch(),1),ledger.shop,
                new Trade(new Intent(4,"minecraft:iron_ingot",1),slots(),slots("minecraft:iron_ingot=8"))));
        var permit = request(4,new Trade(new Intent(4,PERMIT,1),"-","-"));
        var book = new WorldLedger(Files.createDirectory(Path.of("market-test")),catalog);
        for (var order : List.of(reserve.order(),request(1,new Confirm(reserve.order().request())),
                request(2,new Finish(Outcome.DIED)),request(3,new Sell(Optional.empty())))) book.submit(order);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var calls = new ArrayList<java.util.concurrent.Future<Receipt>>();
            for (int i=0;i<16;i++) calls.add(pool.submit(()->book.submit(permit)));
            for (var call : calls) assert call.get().after().permits()==1;
        }
        var upgrade = new Trade(new Intent(4,"PISTOL",2),
                slots("minecraft:iron_ingot=64","minecraft:iron_ingot=32","minecraft:diamond=3"),slots());
        LedgerTest.reject(()->book.submit(request(5,new Trade(upgrade.intent(),upgrade.before(),slots("minecraft:diamond=1")))));
        var held = book.submit(request(5,upgrade));
        assert held.after().permits()==0 && held.after().tiers().equals(a.tiers());
        var reload = new WorldLedger(Path.of("market-test"),catalog);
        var cancel = request(6,new Resolve(held.order().request(),Result.CANCEL));
        assert reload.submit(cancel).after().permits()==1;
        assert reload.submit(cancel).after().permits()==1;
        var committed = reload.submit(request(7,upgrade));
        reload.submit(request(8,new Resolve(committed.order().request(),Result.COMMIT)));
        var upgraded = new WorldLedger(Path.of("market-test"),catalog).state(PLAYER).account();
        assert upgraded.permits()==0 && upgraded.tier(TradeRules.Weapon.PISTOL)==2;
        reload.submit(request(9,permit.action()));
        var second = new Trade(new Intent(4,"SHOTGUN",3),upgrade.before(),slots());
        var retry = reload.submit(request(10,second));
        reload.submit(request(11,new Resolve(retry.order().request(),Result.CONFLICT)));
        var frozen = new WorldLedger(Path.of("market-test"),catalog);
        LedgerTest.reject(()->frozen.submit(request(12,new Resolve(retry.order().request(),Result.COMMIT))));
        LedgerTest.reject(()->frozen.submit(request(12,second)));
        assert frozen.outstanding(PLAYER).equals(retry);
        System.out.println("格雷 47 种实物逐项校价、许可并发、会员撤销和冲突冻结通过");
    }
}
