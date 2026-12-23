package greytrade;

import java.nio.file.*;
import java.util.*;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;

public final class LedgerTest {
    interface Attempt { void run() throws Exception; }
    static void reject(Attempt attempt) throws Exception {
        try { attempt.run(); }
        catch (IllegalArgumentException | java.io.IOException expected) { return; }
        throw new AssertionError("应拒绝异常操作");
    }

    static UUID id(int n) { return new UUID(0, n); }
    static Order order(int n, Action action) { return new Order(id(1), id(n + 10), n, action); }

    private static void colors(Catalog catalog, Outcome outcome) throws Exception {
        Path path = Files.createDirectory(Path.of("colors-"+outcome));
        var ledger = new WorldLedger(path,catalog);
        int rev = 0;
        for (String key : List.of("spindle","recorder","dossier")) {
            var item = catalog.items().stream().filter(f -> f.id().endsWith("/"+key)).findFirst().orElseThrow();
            int index = catalog.items().indexOf(item);
            var rule = catalog.rules().entrySet().stream().filter(e -> e.getValue().weight(index)>0)
                    .findFirst().orElseThrow();
            int roll = 0;
            for (int i=0;i<index;i++) roll += rule.getValue().weight(i);
            var box = new Box(DIMENSION,Set.of(id(100+rev)),Set.of((long)rev),rule.getKey(),roll);
            var held = ledger.submit(order(rev++,new Reserve(box,true)));
            assert item.equals(held.award());
            if (rev<5) ledger.submit(order(rev++,new Confirm(held.order().request())));
        }
        var finish = order(rev++,new Finish(outcome));
        var ended = ledger.submit(finish);
        assert ended.after().credits()==0 && ended.after().memory().equals(Memory.ZERO);
        ledger = new WorldLedger(path,catalog);
        ledger.recoverOpenings();
        assert ledger.submit(finish).equals(ended);
        assert ledger.state(id(1)).pouch().pending().isEmpty();
        var sell = order(7,new Sell(Optional.empty()));
        var receipt = ledger.submit(sell);
        assert receipt.after().credits()==1136 && receipt.after().memory().equals(new Memory(1,1,1));
        var restored = new WorldLedger(path,catalog);
        assert restored.submit(sell).equals(receipt) && restored.state(id(1)).pouch().discovered().size()==3;
        assert restored.state(id(1)).account().revision()==8;
        if (outcome==Outcome.EXTRACTED) {
            int version = 8;
            for (String key : List.of("tacz:laser_compact","tacz:extended_mag_3","tacz:stock_militech_b5")) {
                var trade = new Market.Trade(new Market.Intent(4,key,1),MarketTest.slots(),MarketTest.slots(MarketTest.stack(key,1)));
                var pending = restored.submit(order(version++,trade));
                restored = new WorldLedger(path,catalog);
                var cancel = order(version++,new Market.Resolve(pending.order().request(),Market.Result.CANCEL));
                restored.submit(cancel);
                restored = new WorldLedger(path,catalog);
                var refunded = restored.submit(cancel).after();
                assert refunded.credits()==1136 && refunded.memory().equals(new Memory(1,1,1));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var catalog = BundledCatalog.load().loot();
        for (var outcome : Outcome.values()) colors(catalog,outcome);
        System.out.println("三色货单跨重启迟到确认、两种结算与回执复查通过，1136 G，紫金红各 1");
        var source = catalog.rules().keySet().iterator().next();
        var box = new Box(DIMENSION, Set.of(id(3), id(4)), Set.of(1L, 2L), source, 999999);
        var world = Files.createDirectory(Path.of("smoke"));
        var ledger = new WorldLedger(world, catalog);
        var another = new WorldLedger(Files.createDirectory(Path.of("other")), catalog);
        var start = order(0, new Reserve(box));
        var held = ledger.submit(start);
        assert another.available(id(1), box) && another.state(id(1)).account().revision() == 0;
        assert ledger.submit(start).equals(held);
        reject(() -> ledger.submit(new Order(id(1), start.request(), 0, new Confirm(id(10)))));
        reject(() -> ledger.submit(new Order(id(1), id(20), 0, new Confirm(id(10)))));
        reject(() -> ledger.submit(order(1, new Confirm(id(99)))));
        assert ledger.state(id(1)).pouch().discovered().isEmpty();
        assert ledger.available(id(2), box);
        ledger.submit(new Order(id(2), id(10), 0, new Reserve(box)));
        var reopened = new WorldLedger(world, catalog);
        assert reopened.pending().size() == 2;
        assert reopened.submit(start).equals(held);
        for (long n : box.positions()) {
            assert !reopened.available(id(1), new Box(DIMENSION, Set.of(id(9)), Set.of(n), source, 1));
            assert !reopened.available(id(1), new Box(DIMENSION, Set.of(id((int)n+2)), Set.of(9L), source, 2));
        }
        reopened.submit(order(1, new Confirm(id(10))));
        reject(() -> reopened.submit(order(2, new Confirm(id(10)))));
        var item = held.award();
        assert item.version().equals("0.4") && reopened.state(id(1)).pouch().pending().get(item) == 1;
        assert reopened.submit(order(2, new Finish(Outcome.DIED))).after().credits() == 0;
        var sale = order(3, new Sell(Optional.of(item)));
        var paid = reopened.submit(sale);
        var last = new WorldLedger(world, catalog);
        assert last.submit(sale).equals(paid) && paid.after().credits() == item.credits();
        assert last.state(id(1)).pouch().discovered().contains(item.id());
        assert last.state(id(1)).trip() == 2 && last.state(id(2)).account().credits() == 0;
        reject(() -> last.submit(order(4, new Sell(Optional.empty()))));
        another.submit(start);
        another.submit(order(1, new Confirm(id(10))));
        another.submit(order(2, new Finish(Outcome.EXTRACTED)));
        assert another.submit(order(3, new Sell(Optional.empty()))).after().equals(paid.after());

        Path file = Path.of("other/greytrade/orders.tsv");
        Files.writeString(file, "bad");
        reject(() -> new WorldLedger(Path.of("other"), catalog));
        Files.copy(file.resolveSibling("backup.tsv"), file, StandardCopyOption.REPLACE_EXISTING);
        var restored = new WorldLedger(Path.of("other"), catalog);
        assert restored.state(id(1)).equals(last.state(id(1)));
        Files.createFile(file.resolveSibling("backup.tsv.tmp"));
        reject(() -> restored.submit(new Order(id(2), id(10), 0, new Reserve(box))));
        assert restored.state(id(2)).account().revision() == 0;
        reject(() -> new WorldLedger(Path.of("other"), catalog));
        System.out.println("账本隔离、位置与身份别名、预记、重放、核销及写入中断检查通过");
    }
}
