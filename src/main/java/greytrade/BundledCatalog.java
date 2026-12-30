package greytrade;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import greytrade.TradeRules.Attachment;
import greytrade.TradeRules.Cost;
import greytrade.TradeRules.Level;
import greytrade.TradeRules.Weapon;

/** 从本模组的只读资源加载基准目录。报价本身不代表已获准发货。 */
record BundledCatalog(FindRules.Catalog loot, Map<Level, Cost> membership,
                      Map<String, Attachment> attachments, Map<String, Quote> quotes,
                      Map<String, Sample> samples) {
    record Sample(int limit, String digest) {}
    enum Kind { GOODS, GUN, AMMO, EXTRA }
    record Quote(Kind kind, long price, int count, Level level, String ammo) {}

    @FunctionalInterface
    interface Resource {
        List<String> rows(String name) throws IOException;
    }

    static BundledCatalog load() throws IOException {
        return load(BundledCatalog::rows);
    }

    static List<String> rows(String name) throws IOException {
        var stream = BundledCatalog.class.getResourceAsStream("/greytrade/catalog/" + name);
        if (stream == null) throw new IOException("缺少目录资源 " + name);
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        }
    }

    static BundledCatalog load(Resource files) throws IOException {
        var loot = new FindRules.Catalog(files.rows("finds.tsv"), files.rows("rolls.tsv"), files.rows("loot_aliases.tsv"));
        require(loot.rules().size() == 869, "缺少箱表映射");
        var costs = TradeRules.parseCosts(files.rows("membership.tsv"));
        var parts = TradeRules.parseAttachments(files.rows("attachments.tsv"));
        require(parts.size() == 126, "配件数量");
        var occupied = new HashSet<>(parts.keySet());
        for (var item : loot.items()) require(occupied.add(item.id()), "搜获物与配件 ID 冲突");
        List<String> rows = files.rows("quotes.tsv");
        require(rows.size() == 160 && rows.getFirst().equals("kind\tid\tprice\tcount\ttype\ttier\tammo"), "报价表");
        var quotes = new HashMap<String, Quote>();
        var references = new HashSet<String>();
        var ammo = new HashSet<String>();
        for (var row : rows.subList(1, rows.size())) {
            String[] f = row.split("\t", -1);
            require(f.length == 7 && f[1].matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && occupied.add(f[1]), "商品 ID");
            Kind kind = Kind.valueOf(f[0]);
            long price = Long.parseLong(f[2]);
            int count = Integer.parseInt(f[3]);
            require(price > 0 && count > 0, "价格或数量");
            Level level = null;
            if (kind == Kind.GUN || kind == Kind.EXTRA) {
                level = new Level(Weapon.valueOf(f[4].toUpperCase(Locale.ROOT)), Integer.parseInt(f[5]));
                require(count == 1 && costs.containsKey(level), "枪械档位");
            } else {
                require(f[4].isEmpty() && f[5].isEmpty(), "非枪械档位");
            }
            if (kind == Kind.GUN) references.add(f[6]);
            else require(f[6].isEmpty(), "配套弹药");
            if (kind == Kind.AMMO) ammo.add(f[1]);
            quotes.put(f[1], new Quote(kind, price, count, level, f[6]));
        }
        require(ammo.size() == 24 && ammo.equals(references), "弹药引用");
        var permit = quotes.get("greytrade:northern_permit");
        require(new Quote(Kind.GOODS, TradeRules.PERMIT_PRICE, 1, null, "").equals(permit), "许可报价");
        // 单件样本与上限取自同一版枪包。未加载 TaCZ 时仍可重放历史账本。
        var stock = files.rows("north.tsv");
        require(stock.size()==103 && stock.getFirst().equals("id\tlimit\tsha256"), "枪弹样本");
        var samples = new HashMap<String, Sample>();
        var hashes = new HashSet<String>();
        for (var line : stock.subList(1, stock.size())) {
            var f = line.split("\t",-1);
            require(f.length==3 && f[2].matches("[a-f0-9]{64}") && hashes.add(f[2]), "枪弹组件摘要");
            var q = quotes.get(f[0]);
            int limit = Integer.parseInt(f[1]);
            require(q!=null && (q.kind==Kind.GUN && limit==1 ||
                    q.kind==Kind.AMMO && q.count<=limit && limit<=99), "枪弹堆叠");
            require(samples.put(f[0],new Sample(limit,f[2]))==null, "重复枪弹样本");
        }
        var result = new BundledCatalog(loot, costs, parts, Map.copyOf(quotes), Map.copyOf(samples));
        require(result.count(Kind.GOODS) == 48 && result.count(Kind.GUN) == 78 && result.count(Kind.EXTRA) == 9,
                "目录分类数量");
        return result;
    }

    long count(Kind kind) {
        return quotes.values().stream().filter(q -> q.kind == kind).count();
    }

    private static void require(boolean valid, String field) {
        if (!valid) throw new IllegalArgumentException("归航贸易目录无效：" + field);
    }
}
