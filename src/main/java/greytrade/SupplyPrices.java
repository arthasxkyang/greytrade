package greytrade;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import static greytrade.BundledCatalog.*;

/** 服务器配置、登录同步和历史快照共用同一份校验规则。货物身份、档位和组件取自固定目录。 */
final class SupplyPrices {
    private static final String HEADER="kind\tid\tcount\tprice\tmaterials\tname";
    private static final int LIMIT=65536;
    private final BundledCatalog data;
    private final Map<String,Map<String,Integer>> recipes;
    private final String wire;
    private final long version;

    private SupplyPrices(BundledCatalog data,Map<String,Map<String,Integer>> recipes,String wire) {
        this.data=data;
        this.recipes=Map.copyOf(recipes);
        this.wire=wire;
        version=5+Long.parseLong(Journal.digest(wire.getBytes(StandardCharsets.UTF_8)).substring(0,15),16);
    }
    long version() { return version; }
    String wire() { return wire; }
    BundledCatalog data() { return data; }
    long permit() { return data.quotes().get("greytrade:northern_permit").price(); }
    Map<String,Integer> recipe(String gunId) { return recipes.getOrDefault(gunId,Map.of()); }
    long unit(String materialId) { return unit(data.quotes(),materialId); }

    static SupplyPrices defaults(BundledCatalog base) throws IOException {
        return parse(String.join("\n",BundledCatalog.rows("supply.tsv")),base);
    }
    static SupplyPrices open(Path world,BundledCatalog base) throws IOException {
        Path path=world.resolve("greytrade-prices.tsv");
        if (Files.notExists(path)) Files.writeString(path,defaults(base).wire(),StandardOpenOption.CREATE_NEW);
        if (Files.size(path)>LIMIT*3L) throw new IOException("价格表过大");
        return parse(Files.readString(path),base);
    }
    private static void require(boolean valid,String message) {
        if (!valid) throw new IllegalArgumentException("价格表无效，"+message);
    }
    private static int positive(String value,int max,String id) {
        require(value.matches("[1-9][0-9]{0,8}"),id+" 需要正整数");
        int v=Integer.parseInt(value);
        require(v<=max,id+" 超出范围");
        return v;
    }
    private static long unit(Map<String,Quote> quotes,String id) {
        var q=quotes.get(id);
        require(q!=null && q.kind()==Kind.GOODS && !id.equals("greytrade:northern_permit")
                && q.price()%q.count()==0,id+" 必须是格雷可售且单价为整数的实物");
        return q.price()/q.count();
    }
    static SupplyPrices parse(String text,BundledCatalog base) {
        require(text.length()<=LIMIT,"文件过大");
        var lines=(text.startsWith("\ufeff")?text.substring(1):text).lines().toList();
        require(lines.size()==277 && HEADER.equals(lines.getFirst()),"请保留表头和 276 个商品");
        var quotes=new HashMap<>(base.quotes());
        var parts=new HashMap<>(base.attachments());
        var recipes=new TreeMap<String,Map<String,Integer>>();
        var rows=new TreeMap<String,String>();
        for (String line:lines.subList(1,lines.size())) {
            String[] f=line.split("\t",-1);
            require(f.length==6 && f[5].length()<=100 && f[5].chars().noneMatch(Character::isISOControl),"列数或名称错误");
            String id=f[1];
            require(rows.put(id,line)==null,"重复商品 "+id);
            int count=positive(f[2],99,id);
            if (parts.containsKey(id)) {
                require(f[0].equals("PART") && count==1 && f[4].isEmpty(),id);
                parts.put(id,new TradeRules.Attachment(parts.get(id).tier(),positive(f[3],1000000,id)));
                continue;
            }
            var q=quotes.get(id);
            require(q!=null && q.kind()!=Kind.EXTRA && f[0].equals(q.kind().name()),id);
            if (q.kind()==Kind.GUN) {
                require(count==1 && f[3].equals("-"),id);
                var materials=new LinkedHashMap<String,Integer>();
                for (String pair:f[4].split(",",-1)) {
                    String[] kv=pair.split("=",-1);
                    require(kv.length==2 && materials.put(kv[0],positive(kv[1],64,id))==null,id+" 配方错误");
                }
                require(materials.size()>=3 && materials.size()<=5,id+" 需要 3 至 5 种材料");
                recipes.put(id,Collections.unmodifiableMap(materials));
            } else {
                require(f[4].isEmpty() && (q.kind()==Kind.AMMO ? count<=base.samples().get(id).limit()
                        : count==q.count()),id+" 批量无效");
                quotes.put(id,new Quote(q.kind(),positive(f[3],1000000,id),count,q.level(),q.ammo()));
            }
        }
        require(recipes.size()==78,"枪械配方不完整");
        recipes.forEach((gun,materials)->{
            var q=quotes.get(gun);
            long sum=0;
            for (var m:materials.entrySet()) sum=Math.addExact(sum,Math.multiplyExact(unit(quotes,m.getKey()),m.getValue()));
            quotes.put(gun,new Quote(Kind.GUN,sum,1,q.level(),q.ammo()));
        });
        var data=new BundledCatalog(base.loot(),base.membership(),Map.copyOf(parts),Map.copyOf(quotes),base.samples());
        String wire=HEADER+"\n"+String.join("\n",rows.values())+"\n";
        require(wire.length()<=LIMIT,"文件过大");
        return new SupplyPrices(data,recipes,wire);
    }
}
