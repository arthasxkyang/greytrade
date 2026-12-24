package greytrade;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static greytrade.WorldLedger.*;
import static greytrade.Market.*;
import static greytrade.MarketTest.*;
import static greytrade.LedgerTest.reject;

public final class SupplyDeliveryTest {
    private static final String GUN="tacz:taurus943", AMMO="tacz:22wmr", PART="tacz:sight_coyote";
    private static final String LEVEL="minecraft:overworld";
    private static final UUID FLIGHT=UUID.randomUUID();
    private static Receipt launch(WorldLedger book,UUID ref,long rev,String style) throws Exception {
        return book.dispatch(PLAYER,ref,rev,LEVEL,13,65,-19,3000L,240,style);
    }
    private static void buy(WorldLedger book,long rev,String item,int quantity) throws Exception {
        book.submit(request(rev,new Trade(new Intent(book.prices.version(),item,quantity),"-","-")));
    }
    private static Order claim(long rev,String before,String after) {
        return request(rev,new Pickup(PLAYER,FLIGHT,3240,before,after));
    }
    private static Order resolve(long rev,Order held,Result result) {
        return request(rev,new Resolve(held.request(),result));
    }
    private static void unchanged(TradeRules.Account before,WorldLedger book) {
        var a=book.state(PLAYER).account();
        assert a.credits()==before.credits() && a.memory().equals(before.memory())
                && a.permits()==before.permits() && a.tiers().equals(before.tiers());
    }

    private static WorldLedger stocked(Path world,BundledCatalog base,SupplyPrices prices) throws Exception {
        SupplyMarketTest.legacy(world,base.loot());
        var book=new WorldLedger(world,base.loot(),prices);
        buy(book,6,AMMO,3);
        launch(book,FLIGHT,7,"chute");
        buy(book,8,AMMO,1);
        return book;
    }

    private static Order take(WorldLedger book,UUID actor,long now) {
        return new Order(actor,UUID.randomUUID(),book.state(actor).account().revision(),
                new Pickup(PLAYER,FLIGHT,now,slots(stack(AMMO,60)),slots(stack(AMMO,64))));
    }
    private static Order finish(WorldLedger book,Order pickup,Result result) {
        var actor=pickup.player();
        return new Order(actor,UUID.randomUUID(),book.state(actor).account().revision(),new Resolve(pickup.request(),result));
    }

    private static void publicFlight(BundledCatalog base,SupplyPrices prices) throws Exception {
        var world=Files.createDirectory(Path.of("public-flight"));
        var book=stocked(world,base,prices);
        var actor=UUID.randomUUID();
        // 领取者的独立箱子甚至可以使用同一个请求号，仍以购买者身份区分。
        var source=base.loot().rules().keySet().iterator().next();
        var box=new Box(LEVEL,Set.of(UUID.randomUUID()),Set.of(400L),source,0);
        var held=book.submit(new Order(actor,UUID.randomUUID(),0,new Reserve(box,true)));
        book.submit(new Order(actor,UUID.randomUUID(),1,new Confirm(held.order().request())));
        book.submit(new Order(actor,UUID.randomUUID(),2,new Deliver()));
        book.submit(new Order(actor,UUID.randomUUID(),3,new Trade(new Intent(prices.version(),AMMO,1),"-","-")));
        book.dispatch(actor,FLIGHT,4,LEVEL,50,65,37,3000L,240,"chute");
        var visible=book.flights();
        var flight=visible.get(PLAYER);
        var buyer=book.state(PLAYER);
        assert !flight.landed(3239) && flight.landed(3240) && flight.expiresAt()==9240;
        assert !flight.expired(9239) && flight.expired(9240);
        try { visible.clear(); throw new AssertionError("可修改投放列表"); }
        catch (UnsupportedOperationException expected) { assert visible.size()==2; }
        reject(()->book.submit(take(book,actor,3239)));
        reject(()->book.submit(take(book,actor,9240)));
        reject(()->book.submit(request(9,new Collect(FLIGHT,slots(),slots(stack(AMMO,1))))));
        var partial=take(book,actor,3240);
        book.submit(partial);
        assert book.flightLocked(PLAYER) && !book.flightLocked(actor);
        reject(()->book.submit(take(book,PLAYER,3241)));
        reject(()->book.submit(take(book,UUID.randomUUID(),3242)));
        var reloaded=new WorldLedger(world,base.loot(),prices);
        var commit=finish(reloaded,partial,Result.COMMIT);
        reloaded.submit(commit);
        reloaded.submit(commit);
        reloaded.submit(partial);
        assert reloaded.state(PLAYER).equals(buyer);
        assert reloaded.flight(actor).equals(visible.get(actor)) && reloaded.crate(actor).isEmpty();
        assert reloaded.flight(PLAYER).items().equals(Map.of(AMMO,92L)) && !reloaded.flightLocked(PLAYER);
        assert flight.items().equals(Map.of(AMMO,96L));
        assert !reloaded.expire(PLAYER,UUID.randomUUID(),9240) && !reloaded.expire(PLAYER,FLIGHT,9239);
        assert reloaded.expire(PLAYER,FLIGHT,9240) && !reloaded.expire(PLAYER,FLIGHT,9241);
        var end=new WorldLedger(world,base.loot(),prices);
        assert end.flight(PLAYER)==null && end.crate(PLAYER).equals(Map.of(AMMO,124L));
        assert end.flight(actor).equals(visible.get(actor)) && end.state(actor).account().revision()==7;
        assert end.state(PLAYER).account().revision()==10;
        unchanged(buyer.account(),end);
    }

    private static void expiredClaim(BundledCatalog base,SupplyPrices prices,Result result) throws Exception {
        var world=Files.createDirectory(Path.of("public-expire-"+result));
        var book=stocked(world,base,prices);
        var actor=UUID.randomUUID();
        var pending=take(book,actor,9239);
        book.submit(pending);
        assert book.expire(PLAYER,FLIGHT,9240);
        assert book.crate(PLAYER).equals(Map.of(AMMO,124L)) && !book.flightLocked(PLAYER);
        var next=UUID.randomUUID();
        book.dispatch(PLAYER,next,10,LEVEL,13,65,-19,9250,160,"chute");
        var second=book.flight(PLAYER);
        var nextActor=UUID.randomUUID();
        book.submit(new Order(nextActor,UUID.randomUUID(),0,new Pickup(PLAYER,next,9410,slots(),slots(stack(AMMO,1)))));
        var reload=new WorldLedger(world,base.loot(),prices);
        assert reload.flightLocked(PLAYER) && reload.outstanding(actor).order().equals(pending);
        var recovery=finish(reload,pending,result);
        reload.submit(recovery);
        reload.submit(recovery);
        reload.submit(pending);
        var end=new WorldLedger(world,base.loot(),prices);
        assert end.flight(PLAYER).equals(second) && end.flightLocked(PLAYER);
        assert end.crate(PLAYER).equals(result==Result.CANCEL ? Map.of(AMMO,4L) : Map.of());
        assert end.crate(actor).isEmpty() && end.state(actor).account().credits()==0;
        assert (end.outstanding(actor)!=null)==(result==Result.CONFLICT);
        reject(()->end.submit(finish(end,pending,Result.CANCEL)));
        assert end.expire(PLAYER,next,second.expiresAt());
        assert end.crate(PLAYER).equals(Map.of(AMMO,result==Result.CANCEL ? 127L : 123L));
    }

    private static void concurrent(BundledCatalog base,SupplyPrices prices) throws Exception {
        var world=Files.createDirectory(Path.of("public-race"));
        var book=stocked(world,base,prices);
        try (var pool=Executors.newFixedThreadPool(5)) {
            var attempts=new ArrayList<Future<Boolean>>();
            for (int i=0;i<12;i++) attempts.add(pool.submit(()->{
                try { book.submit(take(book,UUID.randomUUID(),3240)); return true; }
                catch (IllegalArgumentException expected) { return false; }
            }));
            int wins=0;
            for (var attempt:attempts) if (attempt.get()) wins++;
            assert wins==1;
        }
        assert book.flightLocked(PLAYER);
        assert book.expire(PLAYER,FLIGHT,9240);
        assert book.crate(PLAYER).equals(Map.of(AMMO,124L));
    }

    private static void legacyClaim(BundledCatalog base,SupplyPrices prices) throws Exception {
        var world=Files.createDirectory(Path.of("public-legacy"));
        var book=stocked(world,base,prices);
        var pending=take(book,PLAYER,3240);
        book.submit(pending);
        var file=world.resolve("greytrade/orders.tsv");
        var data=Files.readString(file).replace("\tpickup\t"+PLAYER+"\t"+FLIGHT+"\t3240\t","\tcollect\t"+FLIGHT+"\t");
        assert data.contains("\tcollect\t");
        Files.writeString(file,data);
        Files.writeString(file.resolveSibling("backup.tsv"),data);
        Files.writeString(world.resolve("greytrade.head"),Journal.digest(Files.readAllBytes(file)));
        var legacy=new WorldLedger(world,base.loot(),prices);
        assert legacy.flightLocked(PLAYER) && legacy.outstanding(PLAYER).order().action() instanceof Collect;
        legacy.submit(finish(legacy,pending,Result.COMMIT));
        var end=new WorldLedger(world,base.loot(),prices);
        assert !end.flightLocked(PLAYER) && end.flight(PLAYER).items().equals(Map.of(AMMO,92L));
        assert Files.readString(file).startsWith(data);
    }

    public static void main(String[] args) throws Exception {
        var base=BundledCatalog.load();
        var prices=SupplyPrices.defaults(base);
        var world=Files.createDirectory(Path.of("supply-delivery"));
        SupplyMarketTest.legacy(world,base.loot());
        var book=new WorldLedger(world,base.loot(),prices);
        reject(()->launch(book,FLIGHT,6,"chute"));
        buy(book,6,GUN,1);
        buy(book,7,AMMO,3);
        buy(book,8,PART,1);
        var expected=Map.of(GUN,1L,AMMO,96L,PART,1L);
        assert book.crate(PLAYER).equals(expected);
        var paid=book.state(PLAYER).account();
        reject(()->launch(book,FLIGHT,8,"chute"));
        reject(()->launch(book,FLIGHT,9,"unknown"));
        var dispatched=launch(book,FLIGHT,9,"chute");
        assert launch(book,FLIGHT,9,"chute").equals(dispatched);
        reject(()->launch(book,FLIGHT,9,"plane"));
        unchanged(paid,book);
        var flight=new Flight(FLIGHT,LEVEL,13,65,-19,3000L,240,"chute",expected);
        assert flight.equals(book.flight(PLAYER)) && book.crate(PLAYER).isEmpty();
        buy(book,10,AMMO,1);
        var balance=book.state(PLAYER).account();
        assert flight.equals(book.flight(PLAYER)) && book.crate(PLAYER).equals(Map.of(AMMO,32L));

        var reloaded=new WorldLedger(world,base.loot(),prices);
        assert launch(reloaded,FLIGHT,9,"chute").equals(dispatched);
        reject(()->launch(reloaded,UUID.randomUUID(),11,"plane"));
        var other=UUID.randomUUID();
        assert reloaded.flight(other)==null && reloaded.crate(other).isEmpty();
        reject(()->reloaded.submit(new Order(other,UUID.randomUUID(),0,new Collect(FLIGHT,slots(),slots(stack(GUN,1))))));
        reject(()->reloaded.submit(request(11,new Pickup(PLAYER,UUID.randomUUID(),3240,slots(),slots(stack(GUN,1))))));
        reject(()->reloaded.submit(claim(11,slots(),slots())));
        reject(()->reloaded.submit(claim(11,slots(),slots(GUN+"=1"))));
        reject(()->reloaded.submit(claim(11,slots(),slots(stack(GUN,1),stack(GUN,1)))));
        reject(()->reloaded.submit(claim(11,slots(),slots(stack(AMMO,64),stack(AMMO,33)))));
        reject(()->reloaded.submit(claim(11,slots(),slots(stack(AMMO,65)))));
        reject(()->reloaded.submit(claim(11,slots(stack(AMMO,60)),slots(stack(AMMO,40)))));
        reject(()->reloaded.submit(claim(11,slots(stack(GUN,1)),slots(stack(PART,1)))));
        reject(()->reloaded.submit(claim(11,slots(),slots(stack("tacz:9mm",1)))));
        reject(()->reloaded.submit(claim(11,slots(),slots(stack(GUN,1).replace(SAMPLES.get(GUN).digest(),"0".repeat(64))))));
        assert flight.equals(reloaded.flight(PLAYER));
        var before=slots(stack(AMMO,60));
        var after=slots(stack(AMMO,64),stack(GUN,1));
        var partial=claim(11,before,after);
        reloaded.submit(partial);
        assert flight.equals(reloaded.flight(PLAYER));
        reject(()->reloaded.submit(claim(12,before,after)));
        reject(()->buy(reloaded,12,GUN,1));
        var canceled=new WorldLedger(world,base.loot(),prices);
        assert canceled.outstanding(PLAYER).order().equals(partial);
        canceled.submit(resolve(12,partial,Result.CANCEL));
        assert flight.equals(canceled.flight(PLAYER)) && canceled.outstanding(PLAYER)==null;
        var retry=claim(13,before,after);
        canceled.submit(retry);
        unchanged(balance,canceled);

        var adjusted=SupplyPrices.parse(prices.wire().replace(AMMO+"\t32\t6\t",AMMO+"\t16\t7\t"),base);
        assert adjusted.version()!=prices.version();
        var resumed=new WorldLedger(world,base.loot(),adjusted);
        var commit=resolve(14,retry,Result.COMMIT);
        resumed.submit(commit);
        resumed.submit(commit);
        resumed.submit(retry);
        assert resumed.flight(PLAYER).items().equals(Map.of(AMMO,92L,PART,1L));
        reject(()->resumed.submit(claim(15,slots(),slots(stack(GUN,1)))));
        var rest=claim(15,slots(),slots(stack(PART,1),stack(AMMO,64),stack(AMMO,28)));
        resumed.submit(rest);
        resumed.submit(resolve(16,rest,Result.COMMIT));
        assert resumed.flight(PLAYER)==null && resumed.crate(PLAYER).equals(Map.of(AMMO,32L));
        unchanged(balance,resumed);
        var next=UUID.randomUUID();
        launch(resumed,next,17,"plane");
        assert launch(resumed,FLIGHT,9,"chute").equals(dispatched);
        assert resumed.flight(PLAYER).id().equals(next);
        reject(()->resumed.submit(claim(18,slots(),slots(stack(AMMO,1)))));
        var second=request(18,new Pickup(PLAYER,next,3240,slots(),slots(stack(AMMO,32))));
        resumed.submit(second);
        resumed.submit(resolve(19,second,Result.COMMIT));
        unchanged(balance,resumed);
        buy(resumed,20,AMMO,1);
        var last=UUID.randomUUID();
        launch(resumed,last,21,"beacon");
        assert resumed.flight(PLAYER).items().equals(Map.of(AMMO,16L));
        var problem=request(22,new Pickup(PLAYER,last,3240,slots(),slots(stack(AMMO,16))));
        resumed.submit(problem);
        resumed.submit(resolve(23,problem,Result.CONFLICT));
        var frozen=new WorldLedger(world,base.loot(),prices);
        assert frozen.flight(PLAYER).equals(resumed.flight(PLAYER));
        assert frozen.outstanding(PLAYER).order().equals(problem);
        reject(()->frozen.submit(resolve(24,problem,Result.COMMIT)));
        reject(()->frozen.submit(request(24,problem.action())));
        reject(()->launch(frozen,UUID.randomUUID(),24,"plane"));
        assert frozen.crate(PLAYER).isEmpty();
        assert frozen.flightLocked(PLAYER) && frozen.expire(PLAYER,last,9240);
        assert !frozen.flightLocked(PLAYER) && frozen.flight(PLAYER)==null && frozen.crate(PLAYER).isEmpty();
        assert frozen.outstanding(PLAYER).order().equals(problem);
        System.out.println("三种投放、分箱、部分领取、堆叠、重复请求、玩家隔离、调价重启、撤销和冲突冻结通过");
        publicFlight(base,prices);
        for (var result:Result.values()) expiredClaim(base,prices,result);
        concurrent(base,prices);
        legacyClaim(base,prices);
        System.out.println("公开空投跨玩家领取、原箱隔离、并发互斥、过期退回、未决单重登核对及旧领取记录重放通过");
    }
}
