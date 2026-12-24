package greytrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;

import static greytrade.TradeRules.IRON;

public final class SupplyPricesTest {
    private SupplyPricesTest() {}

    private static final String AKM = "tacz:ak47";
    private static final String AMMO = "create_armorer:rbapb";
    private static final String PERMIT = "greytrade:northern_permit";
    private static final String PART = "tacz:stock_militech_b5";
    private static final String IRON_ROW = "GOODS\t" + IRON + "\t8\t8\t\t铁锭";
    private static final String AMMO_ROW = "AMMO\t" + AMMO + "\t10\t8";

    private static String replace(String text, String old, String replacement) {
        if (text.indexOf(old) < 0 || text.indexOf(old) != text.lastIndexOf(old))
            throw new AssertionError("需要唯一的价表样本 " + old);
        return text.replace(old, replacement);
    }

    private static void reject(BundledCatalog base, String text, String old, String replacement) {
        try {
            SupplyPrices.parse(replace(text, old, replacement), base);
            throw new AssertionError("未拒绝 " + old + " → " + replacement);
        } catch (IllegalArgumentException expected) {
            assert !expected.getMessage().isEmpty();
        }
    }

    private static void checkDefaults(BundledCatalog base, SupplyPrices prices) {
        var data = prices.data();
        assert data.membership().equals(base.membership()) && data.loot().equals(base.loot());
        assert data.attachments().equals(base.attachments()) && data.samples().equals(base.samples());
        assert prices.permit() == 300 && prices.unit(IRON) == 1;
        assert prices.recipe(AKM).equals(Map.of(IRON, 24, "createbigcannons:steel_ingot", 16,
                "create:brass_ingot", 8, "create:precision_mechanism", 4, "minecraft:gold_ingot", 3));
        assert prices.recipe(AMMO).isEmpty();
        var combinations = new HashSet<Map<String,Integer>>();
        for (var e : base.quotes().entrySet()) {
            String id = e.getKey();
            var old = e.getValue();
            var q = data.quotes().get(id);
            assert old.kind() == q.kind() && q.ammo().equals(old.ammo());
            switch (old.kind()) {
                case GOODS -> {
                    assert q.count() == old.count();
                    assert q.price() * (id.equals(PERMIT) ? 1 : 4) == old.price();
                }
                case GUN -> {
                    var recipe = prices.recipe(id);
                    assert recipe.size() >= 3 && recipe.size() <= 5;
                    assert combinations.add(recipe);
                    long total = 0;
                    for (var m : recipe.entrySet()) {
                        var item = data.quotes().get(m.getKey());
                        assert item.kind() == BundledCatalog.Kind.GOODS && !m.getKey().equals(PERMIT);
                        assert item.price() == prices.unit(m.getKey()) * item.count();
                        total += prices.unit(m.getKey()) * m.getValue();
                    }
                    assert total == old.price() && q.equals(old) : id;
                }
                case AMMO -> {
                    assert q.price() * old.count() < old.price() * q.count();
                    assert q.count() == (id.equals(AMMO) ? 10 : old.count());
                    assert q.price() == (id.equals(AMMO) ? 8 : Math.round(old.price() * 8.0 / 15));
                }
                case EXTRA -> { assert q.equals(old); }
            }
        }
        assert combinations.size() == 78;
    }

    private static void invalidTables(BundledCatalog base, String text) {
        reject(base, text, "kind\tid", "name\tid");
        reject(base, text, IRON_ROW + "\n", "");
        reject(base, text, IRON_ROW, "GOODS\tminecraft:copper_ingot\t12\t12\t\t铜锭");
        reject(base, text, IRON_ROW, "GOODS\tminecraft:dirt\t8\t8\t\t泥土");
        for (String price : new String[]{"0", "-1", "1.5", "1000001", "9"})
            reject(base, text, IRON_ROW, IRON_ROW.replace("\t8\t8\t", "\t8\t" + price + "\t"));
        reject(base, text, IRON_ROW, IRON_ROW.replace("\t8\t8\t", "\t4\t8\t"));
        reject(base, text, IRON_ROW, IRON_ROW.replace("\t\t", "\t" + IRON + "=8\t"));
        reject(base, text, AMMO_ROW, "GOODS\t" + AMMO + "\t10\t8");
        int limit = base.samples().get(AMMO).limit();
        reject(base, text, AMMO_ROW, "AMMO\t" + AMMO + "\t" + (limit + 1) + "\t8");
        reject(base, text, PART + "\t1\t240", PART + "\t2\t240");
        String entry = "GUN\t" + AKM + "\t1\t-\t";
        String materials = text.lines().filter(s -> s.startsWith(entry)).findFirst().orElseThrow().split("\t")[4];
        reject(base, text, entry, "GUN\t" + AKM + "\t1\t296\t");
        for (String wrong : new String[]{"", IRON + "=8,create:brass_ingot=1", materials + ",minecraft:diamond=1",
                "minecraft:gold_ingot=24", "minecraft:paper=24", AMMO + "=24", AKM + "=24", PART + "=24",
                PERMIT + "=24", "minecraft:dirt=24", IRON + "=0", IRON + "=65", IRON + "=-1", IRON + "=1=2"}) {
            String bad = wrong.contains(",") || wrong.isEmpty() ? wrong : materials.replace(IRON + "=24", wrong);
            reject(base, text, entry + materials, entry + bad);
        }
    }

    private static void reload(BundledCatalog base, SupplyPrices defaults) throws IOException {
        Path world = Files.createTempDirectory(Path.of("."), "supply-prices-");
        Path file = world.resolve("greytrade-prices.tsv");
        try {
            var initial = SupplyPrices.open(world, base);
            assert initial.version() == defaults.version() && initial.version() > 4;
            assert Files.readString(file).equals(defaults.wire());
            String text = replace(initial.wire(), IRON_ROW, IRON_ROW.replace("\t8\t8\t", "\t8\t16\t"));
            text = replace(text, AMMO_ROW, "AMMO\t" + AMMO + "\t" + base.samples().get(AMMO).limit() + "\t40");
            text = replace(text, PERMIT + "\t1\t300", PERMIT + "\t1\t250");
            text = replace(text, PART + "\t1\t240", PART + "\t1\t160");
            var lines = new ArrayList<>(text.lines().toList());
            Collections.reverse(lines.subList(1, lines.size()));
            String manual = "\ufeff" + String.join("\r\n", lines);
            Files.writeString(file, manual);
            var server = SupplyPrices.open(world, base);
            assert Files.readString(file).equals(manual);
            assert server.version() != initial.version() && server.wire().equals(text);
            var client = SupplyPrices.parse(server.wire(), base);
            assert client.version() == server.version() && client.wire().equals(server.wire());
            assert client.data().equals(server.data()) && client.permit() == 250;
            assert client.data().attachments().get(PART).credits() == 160;
            assert client.data().quotes().get(AMMO).count() == base.samples().get(AMMO).limit();
            assert client.data().quotes().get(AMMO).price() == 40;
            assert client.unit(IRON) == 2 && initial.unit(IRON) == 1;
            assert client.data().quotes().get(AKM).price() == 320;
            assert initial.data().quotes().get(AKM).price() == 296;
            assert base.quotes().get(IRON).price() == 32;
            for (var e : base.quotes().entrySet()) {
                if (e.getValue().kind() != BundledCatalog.Kind.GUN) continue;
                String id = e.getKey();
                assert client.recipe(id).equals(initial.recipe(id));
                assert client.data().quotes().get(id).price() == e.getValue().price() + initial.recipe(id).getOrDefault(IRON, 0);
            }
            Files.writeString(file, "损坏的价格表");
            try {
                SupplyPrices.open(world, base);
                throw new AssertionError("未拒绝损坏的价格表");
            } catch (IllegalArgumentException expected) {
                assert Files.readString(file).equals("损坏的价格表");
            }
        } finally {
            Files.deleteIfExists(file);
            Files.delete(world);
        }
    }

    public static void main(String[] args) throws IOException {
        var base = BundledCatalog.load();
        var prices = SupplyPrices.defaults(base);
        checkDefaults(base, prices);
        invalidTables(base, prices.wire());
        reload(base, prices);
        System.out.println("供货表 276 项、78 种材料组合、非法配置拒绝、调价与同步往返通过");
    }
}
