package greytrade;

import java.util.*;
import static greytrade.Counter.*;

public class InterfaceTest {
    private static void checkCatalog(BundledCatalog data, List<Row> rows) throws Exception {
        var entries = ShopCatalog.all();
        assert entries.size() == 342 && entries.stream().filter(i -> !i.available()).count() == 23;
        assert ShopCatalog.get("missing:item") == null;
        var names = descriptions();
        var ids = new HashSet<String>();
        for (var row : rows) {
            if (row.key().equals("all")) continue;
            if (row.key().startsWith("kit:")) {
                var gun = ShopCatalog.get(row.key().substring(4).replace('/', ':'));
                var ammo = ShopCatalog.get(gun.ammo());
                assert gun.pack() == row.price() && gun.pack() == gun.price() + ammo.price();
                assert gun.rounds() == ammo.qty() && ammo.fits().contains(gun.id());
                assert gun.pierce().endsWith("%") && !gun.damage().isBlank() && !gun.modes().isBlank();
                continue;
            }
            var key = row.tab().equals("会员") ? row.key() + ":" + row.quantity() : row.key();
            var item = ShopCatalog.get(key);
            assert item != null && ids.add(key) && item.tab().equals(row.tab()) : key;
            if (row.tab().equals("会员")) {
                var level = new TradeRules.Level(TradeRules.Weapon.valueOf(row.key()), row.quantity());
                var cost = data.membership().get(level);
                assert item.iron() == cost.iron() && item.diamond() == cost.diamond() && item.permits() == cost.permits();
                assert item.unlock() == data.quotes().values().stream()
                        .filter(q -> q.kind() == BundledCatalog.Kind.GUN && level.equals(q.level())).count();
                continue;
            }
            assert names.get(key)[1].equals(item.name());
            if (row.tab().equals("图鉴")) {
                var find = data.loot().items().stream().filter(f -> f.id().equals(key)).findFirst().orElseThrow();
                assert item.price() == find.credits() && item.tier().equals(find.color());
                assert !item.source().isBlank() && !item.note().isBlank();
                continue;
            }
            assert item.price() == row.price() && item.memory().equals(row.color()) : key;
            for (var fit : item.fits()) {
                var gun = ShopCatalog.get(fit);
                assert gun.tab().equals("枪械");
                if (row.tab().equals("弹药")) assert gun.ammo().equals(key);
            }
            if (row.tab().equals("配件")) {
                var part = Market.TECH.get(key);
                assert item.slot().equals(part.slot().label);
                assert item.available() == (part.status() == Market.Status.OPEN);
                assert !item.available() || !item.fits().isEmpty();
            } else {
                assert item.qty() == data.quotes().get(key).count();
                assert item.available() != row.tab().equals("扩展");
            }
        }
        assert ids.size() == entries.size();
        assert ShopCatalog.get("tacz:m870").damage().equals("36");
        assert ShopCatalog.get("tacz:m870").modes().contains("9 枚弹丸");
        assert ShopCatalog.get("tacz:minigun").capacity().equals("背包");
    }

    public static void main(String[] args) throws Exception {
        var data=BundledCatalog.load();
        var id=UUID.randomUUID();
        var a=TradeRules.Account.initial(id);
        var rows=list(data,descriptions(),new WorldLedger.State(a,FindRules.Pouch.empty(id),0));
        assert rows.size()==421 : rows.size();
        checkCatalog(data, rows);
        assert rows.stream().filter(r->r.matches("配件","",a,false)).count()==126;
        assert rows.stream().filter(r->r.matches("枪械","起装 手枪",a,false)).count()>0;
        assert rows.stream().noneMatch(r->r.matches("配件","",a,true));
        var c=new Counter();
        var o=new Offer(rows.getFirst(),3,4,"","test");
        assert c.consume(c.issue(o,0),1,3,4)==null;
        c.ready=true;
        var token=c.issue(o,0);
        assert c.consume(token+"|1|0",1,3,4)==null;
        assert c.consume(token,2,3,4)==o;
        assert c.consume(token,3,3,4)==null;
        assert c.consume(c.issue(o,0),1,4,4)==null;
        assert c.consume(c.issue(o,0),1,3,5)==null;
        assert c.consume(c.issue(o,0),30001,3,4)==null;
        for (int i=0;i<10;i++) assert c.allow(50);
        assert !c.allow(60) && c.allow(1050);
        for (int scale : List.of(2,3,4)) {
            int h=960/scale;
            assert 90+capacity(h)*21<=h-33;
        }
        for (int target : List.of(9,10,6)) {
            var used=new HashSet<>(Set.of(4,5,8));
            assert location(used,target)==target;
            used.add(target);
            assert !used.contains(location(used,target));
        }
        System.out.println("S08 目录、查询、限流、确认号、布局计算通过");
    }
}
