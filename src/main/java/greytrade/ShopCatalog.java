package greytrade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 客户端只读展示目录。价格、权限、库存和成交以服务端回执为准。 */
final class ShopCatalog {
    record Item(String id, String tab, String name, String category, String tier, long price, int qty,
                String memory, String note, String source, String ammo, int rounds, long pack,
                String damage, String rpm, String capacity, String pierce, String modes, String slot,
                List<String> fits, boolean available, int iron, int diamond, int permits, int unlock) {
        Item {
            fits = List.copyOf(fits);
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

    private ShopCatalog() {}
}
