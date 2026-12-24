package greytrade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 客户端只读展示目录。价格、权限、库存和成交以服务端回执为准。 */
final class ShopCatalog {
    record Item(String id, String tab, String name, String category, String tier, long price, int qty,
                String memory, String note, String source, String ammo, int rounds, long pack,
                String damage, String rpm, String capacity, String pierce, String modes, String slot,
                List<String> fits, boolean available, int iron, int diamond, int permits, int unlock) {
        Item {
            fits = List.copyOf(fits);
        }

        Item priced(SupplyPrices prices) {
            var data=prices.data();
            var q=data.quotes().get(id);
            var part=data.attachments().get(id);
            if (q==null && part==null) return this;
            var bullets=ammo.isEmpty()?null:data.quotes().get(ammo);
            long amount=part!=null?part.credits():id.equals(Market.PERMIT)?prices.permit():q.price();
            return new Item(id,tab,name,category,tier,amount,q==null?qty:q.count(),memory,note,source,ammo,
                bullets==null?rounds:bullets.count(),bullets==null?pack:Math.addExact(amount,bullets.price()),
                damage,rpm,capacity,pierce,modes,slot,fits,available,iron,diamond,permits,unlock);
        }

        static Item parse(String row) {
            var f = row.split("\t", -1);
            if (f.length != 25 || f[0].isBlank() || !(f[20].equals("0") || f[20].equals("1")))
                throw new IllegalArgumentException("三店展示目录格式错误");
            return new Item(f[0], f[1], f[2], f[3], f[4], Long.parseLong(f[5]), Integer.parseInt(f[6]),
                    f[7], f[8], f[9], f[10], Integer.parseInt(f[11]), Long.parseLong(f[12]),
                    f[13], f[14], f[15], f[16], f[17], f[18],
                    f[19].isEmpty() ? List.of() : List.of(f[19].split(",")), f[20].equals("1"),
                    Integer.parseInt(f[21]), Integer.parseInt(f[22]), Integer.parseInt(f[23]), Integer.parseInt(f[24]));
        }
    }

    private static final List<Item> ITEMS;
    private static final Map<String, Item> BY_ID;

    static {
        var items = new LinkedHashMap<String, Item>();
        try {
            for (String row : BundledCatalog.rows("shop.tsv")) {
                var item = Item.parse(row);
                if (items.put(item.id(), item) != null) throw new IOException("商品重复 " + item.id());
            }
            if (items.size() != 342) throw new IOException("三店展示目录不完整");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        ITEMS = List.copyOf(items.values());
        BY_ID = Map.copyOf(items);
    }

    static List<Item> all() { return ITEMS; }
    static Item get(String id) { return id == null ? null : BY_ID.get(id); }

    enum Payment {
        MATERIAL("material","仅材料"), MIXED("mixed","材料补 G"), G("g","仅 G");
        final String code, label;
        Payment(String code,String label) { this.code=code; this.label=label; }
    }

    record Estimate(long credits, Map<String,Long> take, boolean enough) {}

    // 每次握手单独建立一份目录。原始商品表只提供名称、图标、枪械参数等静态资料。
    final SupplyPrices prices;
    final List<Item> shelf;
    private final Map<String,Item> goods;

    ShopCatalog(SupplyPrices prices) {
        this.prices=prices;
        if (prices==null) { shelf=ITEMS; goods=BY_ID; return; }
        var synced=new LinkedHashMap<String,Item>();
        for (Item item:ITEMS) synced.put(item.id(),item.priced(prices));
        shelf=List.copyOf(synced.values());
        goods=Map.copyOf(synced);
    }

    static ShopCatalog sync(Counter.Page hello) throws IOException {
        if (!"hello".equals(hello.type())) throw new IOException("未收到商店目录");
        var prices=SupplyPrices.parse(hello.text(),BundledCatalog.load());
        if (!Long.toString(prices.version()).equals(hello.title())) throw new IOException("商店报价版本不符");
        return new ShopCatalog(prices);
    }

    Item product(String key) {
        return goods.get(key.startsWith("kit:")?key.substring(4).replaceFirst("/",":"):key);
    }

    Estimate estimate(String key,Payment mode,Map<String,Long> inventory) {
        var gun=product(key);
        if (!gun.tab().equals("枪械")) throw new IllegalArgumentException("请选择枪械");
        boolean kit=key.startsWith("kit:");
        if (mode==Payment.G) return new Estimate(kit?gun.pack():gun.price(),Map.of(),true);
        long credits=kit?Math.subtractExact(gun.pack(),gun.price()):0;
        var take=new TreeMap<String,Long>();
        boolean enough=true;
        for (var e:prices.recipe(gun.id()).entrySet()) {
            var id=e.getKey();
            long n=Math.min(e.getValue(),inventory.getOrDefault(id,0L));
            if (n>0) take.put(id,n);
            long shortfall=e.getValue()-n;
            if (mode==Payment.MIXED) credits=Math.addExact(credits,Math.multiplyExact(shortfall,prices.unit(id)));
            else if (shortfall>0) enough=false;
        }
        return new Estimate(credits,Map.copyOf(take),enough);
    }
}
