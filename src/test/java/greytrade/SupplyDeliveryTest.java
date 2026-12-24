package greytrade;

import java.nio.file.*;
import java.util.*;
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
        return request(rev,new Collect(FLIGHT,before,after));
    }
    private static Order resolve(long rev,Order held,Result result) {
        return request(rev,new Resolve(held.request(),result));
    }
    private static void unchanged(TradeRules.Account before,WorldLedger book) {
        var a=book.state(PLAYER).account();
        assert a.credits()==before.credits() && a.memory().equals(before.memory())
                && a.permits()==before.permits() && a.tiers().equals(before.tiers());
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
        reject(()->reloaded.submit(request(11,new Collect(UUID.randomUUID(),slots(),slots(stack(GUN,1))))));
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
        var second=request(18,new Collect(next,slots(),slots(stack(AMMO,32))));
        resumed.submit(second);
        resumed.submit(resolve(19,second,Result.COMMIT));
        unchanged(balance,resumed);
        buy(resumed,20,AMMO,1);
        var last=UUID.randomUUID();
        launch(resumed,last,21,"beacon");
        assert resumed.flight(PLAYER).items().equals(Map.of(AMMO,16L));
        var problem=request(22,new Collect(last,slots(),slots(stack(AMMO,16))));
        resumed.submit(problem);
        resumed.submit(resolve(23,problem,Result.CONFLICT));
        var frozen=new WorldLedger(world,base.loot(),prices);
        assert frozen.flight(PLAYER).equals(resumed.flight(PLAYER));
        assert frozen.outstanding(PLAYER).order().equals(problem);
        reject(()->frozen.submit(resolve(24,problem,Result.COMMIT)));
        reject(()->frozen.submit(request(24,problem.action())));
        reject(()->launch(frozen,UUID.randomUUID(),24,"plane"));
        assert frozen.crate(PLAYER).isEmpty();
        System.out.println("三种投放、分箱、部分领取、堆叠、重复请求、玩家隔离、调价重启、撤销和冲突冻结通过");
    }
}
