package greytrade;

import java.io.IOException;
import java.util.ArrayList;

public final class BundledCatalogTest {
    private BundledCatalogTest() {}

    static void reject(String name, String before, String after) throws IOException {
        try {
            BundledCatalog.load(file -> {
                var lines = new ArrayList<>(BundledCatalog.rows(file));
                if (file.equals(name)) lines.replaceAll(line -> line.replace(before, after));
                return lines;
            });
            throw new AssertionError(name + " 未拒绝 " + before);
        } catch (IllegalArgumentException expected) {
            // 无效输入不得进入可用目录。
        }
    }

    public static void main(String[] args) throws IOException {
        var data = BundledCatalog.load();
        assert TradeRules.VERSION.equals("0.4") && FindRules.LOOT_VERSION.equals("0.2");
        assert data.loot().items().stream().allMatch(item -> item.version().equals(TradeRules.VERSION));
        assert data.loot().rules().size() == 869 && data.loot().items().size() == 36;
        var owner = new java.util.UUID(1, 2);
        var pouch = FindRules.Pouch.empty(owner);
        int pirates = 0;
        for (var line : BundledCatalog.rows("loot_aliases.tsv").stream().skip(1).toList()) {
            String[] pair = line.split("\t");
            var first = data.loot().select(pair[0], java.util.List.of()).orElseThrow();
            assert first == data.loot().select(pair[1], java.util.List.of()).orElseThrow();
            var key = new FindRules.Key(FindRules.DIMENSION, java.util.UUID.nameUUIDFromBytes(
                    pair[0].getBytes(java.nio.charset.StandardCharsets.UTF_8)), owner);
            var blank = new FindRules.Claim(key, false);
            var opened = data.loot().open(pouch, blank, true, pair[0], java.util.List.of(), 999999);
            assert opened.received().orElseThrow() == first.draw(999999);
            assert data.loot().open(opened.next(), opened.claim(), true, pair[0], java.util.List.of(), 0)
                    .received().isEmpty();
            assert data.loot().open(pouch, blank, false, pair[0], java.util.List.of(), 0).received().isEmpty();
            if (pair[0].startsWith("integrated_villages:chests/pirate_village/")) pirates++;
        }
        assert pirates == 13;
        reject("loot_aliases.tsv", "\tminecraft:chests/simple_dungeon", "\ttest:unknown");
        reject("loot_aliases.tsv", "minecraft:chests/spawn_bonus_chest", "minecraft:chests/simple_dungeon");
        assert data.membership().size() == 21 && data.quotes().size() == 159;
        assert data.attachments().size() == 126;
        assert data.samples().size()==102;
        reject("north.tsv","tacz:22wmr\t64","tacz:22wmr\t31");
        reject("north.tsv","tacz:m4a1\t1","tacz:m4a1\t2");
        reject("north.tsv","tacz:m4a1","tacz:taurus943");
        reject("north.tsv",data.samples().get("tacz:9mm").digest(),"invalid");
        assert data.quotes().get("tacz:m4a1").ammo().equals("tacz:556x45");
        assert data.attachments().get("tacz:stock_militech_b5").credits() == 240;
        reject("quotes.tsv", "greytrade:northern_permit\t300", "greytrade:northern_permit\t1");
        reject("quotes.tsv", "AMMO\ttacz:22wmr\t", "AMMO\ttacz:wrong\t");
        reject("quotes.tsv", "minecraft:iron_ingot", "tacz:m4a1");
        reject("quotes.tsv", "tacz:m4a1", "tacz:stock_militech_b5");
        reject("finds.tsv", "greytrade:find/board", "greytrade:find/bearing");
        reject("membership.tsv", "pistol\t3\t0", "pistol\t3\t1");
        reject("attachments.tsv", "tacz:stock_militech_b5\t0", "tacz:stock_militech_b5\t4");
        try {
            BundledCatalog.rows("missing.tsv");
            throw new AssertionError("未拦截缺失资源");
        } catch (IOException expected) {
            assert expected.getMessage().contains("missing.tsv");
        }
        System.out.println("JAR 内置目录加载、缺失、重复、跨表冲突、价格、档位与弹药引用检查通过");
    }
}
