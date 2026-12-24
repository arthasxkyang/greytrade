package greytrade;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;
import static greytrade.LedgerTest.reject;

public final class DeliverTest {
    private static final UUID OWNER = new UUID(5,11), OTHER = new UUID(5,12);

    private static Order make(WorldLedger book, UUID player, Action action) {
        return new Order(player,UUID.randomUUID(),book.state(player).account().revision(),action);
    }

    private static Find find(Catalog catalog,String name) {
        return catalog.items().stream().filter(x->x.id().endsWith("/"+name)).findFirst().orElseThrow();
    }

    private static Receipt reserve(WorldLedger book,Catalog catalog,UUID player,String name,boolean witnessed) throws IOException {
        var item=find(catalog,name);
        int index=catalog.items().indexOf(item);
        var rule=catalog.rules().entrySet().stream().filter(e->e.getValue().weight(index)>0).findFirst().orElseThrow();
        int roll=0;
        for(int i=0;i<index;i++) roll+=rule.getValue().weight(i);
        var box=new Box(DIMENSION,Set.of(UUID.randomUUID()),Set.of(book.state(player).account().revision()),rule.getKey(),roll);
        var held=book.submit(make(book,player,new Reserve(box,witnessed)));
        assert held.award().equals(item);
        return held;
    }

    private static void open(WorldLedger book,Catalog catalog,String name) throws IOException {
        var held=reserve(book,catalog,OWNER,name,true);
        book.submit(make(book,OWNER,new Confirm(held.order().request())));
    }

    private static void oldStock(Catalog catalog) throws Exception {
        var path=Files.createDirectory(Path.of("deliver-old"));
        var old=new WorldLedger(path,catalog);
        for(var outcome:Outcome.values()) {
            open(old,catalog,"spindle");
            old.submit(make(old,OWNER,new Finish(outcome)));
        }
        var orderFile=path.resolve("greytrade/orders.tsv");
        var original=Files.readString(orderFile);
        var book=new WorldLedger(path,catalog);
        assert book.state(OWNER).account().credits()==0;
        reject(()->book.submit(make(book,OWNER,new Deliver())));
        var stale=make(book,OWNER,new Deliver());
        for(String name:List.of("spindle","spindle","recorder","dossier","tin")) open(book,catalog,name);
        reject(()->book.submit(stale));
        var before=book.state(OWNER);
        var order=make(book,OWNER,new Deliver());
        Receipt receipt;
        try (var pool=Executors.newFixedThreadPool(4)) {
            var calls=new ArrayList<Future<Receipt>>();
            for(int i=0;i<12;i++) calls.add(pool.submit(()->book.submit(order)));
            receipt=calls.getFirst().get();
            for(var call:calls) assert call.get().equals(receipt);
        }
        var after=book.state(OWNER);
        assert receipt.before().equals(before.account()) && receipt.after().equals(after.account());
        assert receipt.trip()==before.trip() && after.trip()==before.trip()+1;
        assert after.account().revision()==before.account().revision()+1;
        assert after.pouch().revision()==before.pouch().revision()+1;
        assert after.account().credits()==1240 && after.account().memory().equals(new Memory(2,1,1));
        assert after.pouch().pending().isEmpty() && after.pouch().settled().equals(Map.of(find(catalog,"spindle"),2L));
        assert after.pouch().discovered().equals(before.pouch().discovered());
        String lines=Files.readString(orderFile);
        assert lines.startsWith(original);
        var paid=lines.lines().toList().getLast().split("\t");
        assert paid.length==10 && paid[3].equals("deliver") && paid[6].equals("3")
                && paid[7].equals("-") && paid[8].equals("0,0,0,0") && paid[9].equals("1240,2,1,1");
        assert lines.lines().filter(line->line.contains("\tdeliver\t")).count()==1;
        var loaded=new WorldLedger(path,catalog);
        assert loaded.state(OWNER).equals(after) && loaded.submit(order).equals(receipt);
        reject(()->loaded.submit(make(loaded,OWNER,new Deliver())));
        reject(()->loaded.submit(new Order(OWNER,order.request(),order.revision(),new Finish(Outcome.EXTRACTED))));
        reject(()->loaded.submit(make(loaded,OWNER,new Sell(Optional.of(find(catalog,"recorder"))))));
        var cash=loaded.submit(make(loaded,OWNER,new Sell(Optional.empty()))).after();
        assert cash.credits()==1432 && cash.memory().equals(new Memory(4,1,1));
        reject(()->loaded.submit(make(loaded,OWNER,new Sell(Optional.empty()))));
        assert loaded.submit(order).equals(receipt) && loaded.state(OWNER).account().equals(cash);
        var tampered=Files.readString(orderFile).replace("1240,2,1,1","1241,2,1,1");
        for(String file:List.of("orders.tsv","backup.tsv")) Files.writeString(orderFile.resolveSibling(file),tampered);
        Files.writeString(path.resolve("greytrade.head"),Journal.digest(Files.readAllBytes(orderFile)));
        reject(()->new WorldLedger(path,catalog));
    }

    private static void late(Catalog catalog) throws Exception {
        var path=Files.createDirectory(Path.of("deliver-late"));
        var initial=new WorldLedger(path,catalog);
        var first=reserve(initial,catalog,OWNER,"recorder",true);
        var manual=reserve(initial,catalog,OWNER,"dossier",false);
        var other=reserve(initial,catalog,OTHER,"dossier",true);
        reject(()->initial.submit(make(initial,OWNER,new Deliver())));
        open(initial,catalog,"spindle");
        var deliver=make(initial,OWNER,new Deliver());
        var now=initial.submit(deliver);
        assert now.after().credits()==96 && now.after().memory().equals(new Memory(1,0,0));
        assert initial.pending().size()==3;
        var death=reserve(initial,catalog,OWNER,"core",true);
        initial.submit(make(initial,OWNER,new Finish(Outcome.DIED)));
        var legacy=reserve(initial,catalog,OWNER,"tin",true);
        initial.submit(make(initial,OWNER,new Finish(Outcome.EXTRACTED)));
        open(initial,catalog,"board");
        var latest=initial.submit(make(initial,OWNER,new Deliver()));
        assert latest.after().credits()==108;
        open(initial,catalog,"bearing");
        var book=new WorldLedger(path,catalog);
        book.recoverOpenings();
        book.recoverOpenings();
        assert book.pending().keySet().equals(Set.of(new Ticket(OWNER,manual.order().request())));
        var current=book.state(OWNER);
        assert current.account().credits()==428 && current.account().memory().equals(new Memory(1,1,0));
        assert current.pouch().pending().equals(Map.of(find(catalog,"bearing"),1L));
        assert current.pouch().settled().equals(Map.of(death.award(),1L,legacy.award(),1L));
        assert current.pouch().discovered().contains(first.award().id());
        assert book.state(OTHER).account().credits()==0 && book.state(OTHER).pouch().pending().equals(Map.of(other.award(),1L));
        reject(()->book.submit(make(book,OWNER,new Confirm(first.order().request()))));
        reject(()->book.submit(make(book,OTHER,new Confirm(manual.order().request()))));
        var confirm=make(book,OWNER,new Confirm(manual.order().request()));
        var paid=book.submit(confirm);
        assert paid.after().credits()==1148 && paid.after().memory().equals(new Memory(1,1,1));
        var restored=new WorldLedger(path,catalog);
        restored.recoverOpenings();
        assert restored.submit(confirm).equals(paid) && restored.submit(deliver).equals(now);
        assert restored.pending().isEmpty() && restored.state(OWNER).account().equals(paid.after());
        assert restored.state(OWNER).pouch().settled().equals(current.pouch().settled());
        assert restored.state(OWNER).pouch().pending().equals(current.pouch().pending());
    }

    private static void atomic(Catalog catalog) throws Exception {
        var path=Files.createDirectory(Path.of("deliver-failure"));
        var book=new WorldLedger(path,catalog);
        open(book,catalog,"dossier");
        var state=book.state(OWNER);
        var order=make(book,OWNER,new Deliver());
        var file=path.resolve("greytrade/orders.tsv");
        var original=Files.readString(file);
        Files.createFile(file.resolveSibling("orders.tsv.tmp"));
        reject(()->book.submit(order));
        assert book.state(OWNER).equals(state) && book.receipt(new Ticket(OWNER,order.request()))==null;
        assert Files.readString(file).equals(original);
        reject(()->book.submit(order));
        var overflow=new Pouch(OWNER,0,Map.of(find(catalog,"dossier"),Long.MAX_VALUE),Map.of(),Set.of("greytrade:find/dossier"));
        reject(()->deliver(overflow,OTHER,0));
        reject(()->deliver(overflow,OWNER,1));
        try { deliver(overflow,OWNER,0); throw new AssertionError("未拦截交货溢出"); }
        catch (ArithmeticException expected) { assert overflow.pending().containsValue(Long.MAX_VALUE); }
    }

    public static void main(String[] args) throws Exception {
        var catalog=BundledCatalog.load().loot();
        oldStock(catalog);
        late(catalog);
        atomic(catalog);
        System.out.println("交货一次入账、同名旧货隔离、阵亡及旧版重放、跨趟补确认、并发重试和写入中断通过");
    }
}
