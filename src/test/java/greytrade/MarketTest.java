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
