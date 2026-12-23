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
        assert data.loot().rules().size() == 125 && data.loot().items().size() == 36;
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
