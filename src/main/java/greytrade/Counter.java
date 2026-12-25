package greytrade;

import java.util.*;
import static greytrade.TradeRules.*;

/** 页内索引、报价及确认号都只属于当前连接。 */
final class Counter {
    record Row(String tab, String key, int quantity, String label, String info, long price, String color) {
        boolean matches(String category, String query, Account a, boolean affordable) {
            if (!tab.equals(category)) return false;
            if (affordable && (info.startsWith("暂停供应") || price>a.credits() || switch (color) {
                case "紫" -> a.memory().purple()==0;
                case "金" -> a.memory().gold()==0;
                case "红" -> a.memory().red()==0;
                default -> false;
            })) return false;
            var index = (label+" "+key+" "+info).toLowerCase(Locale.ROOT);
            for (String term : query.toLowerCase(Locale.ROOT).split(" ")) if (!index.contains(term)) return false;
            return true;
        }
    }
    record Page(String type, String title, String text, List<String> labels, String token, int pages) {
        static Page note(String type, String message) {
            return new Page(type,"归航贸易",message,List.of(),"",0);
        }
    }
    record Offer(Row row, long revision, long pouch, String inventory, String summary, String payment) {
        Offer(Row row,long revision,long pouch,String inventory,String summary) {
            this(row,revision,pouch,inventory,summary,"g");
        }
    }
    private long start;
    private int requests;
    private String token = "", last = "";
    private long expiry;
    private Offer offer;
    Page receipt;
    boolean ready;
    List<Row> rows = List.of();
    long revision = -1;
    boolean warn() { return requests==11; }
    boolean allow(long now) {
        if (now-start>=1000 || now<start) { start=now; requests=0; }
        return ++requests<=10;
    }
    String issue(Offer next, long now) {
        offer=next;
        token=UUID.randomUUID().toString();
        expiry=now+30000;
        return token;
    }
    boolean repeat(String id) { return receipt!=null && last.equals(id); }
    Offer consume(String id, long now, long rev, long pouch) {
        if (!ready || offer==null || !token.equals(id)) return null;
        var found=offer;
        offer=null;
        if (now>expiry || found.revision!=rev || found.pouch!=pouch) return null;
        last=id;
        receipt=null;
        return found;
    }
    static int capacity(int height) { return Math.clamp((height-123)/21,1,8); }
    static int location(Set<Integer> used, int target) {
        int best=-1, distance=Integer.MAX_VALUE;
        for (int i=0;i<4*(used.size()+4);i++) {
            int d=Math.abs(i%4-target%4)+Math.abs(i/4-target/4);
            if (!used.contains(i) && d<distance) { distance=d; best=i; }
        }
        return best;
    }
    static String weapon(Weapon type) {
        return switch(type) {
            case PISTOL -> "手枪"; case SHOTGUN -> "霰弹枪"; case SMG -> "冲锋枪";
            case SNIPER -> "狙击枪"; case RIFLE -> "步枪"; case MG -> "机枪"; case RPG -> "发射器";
        };
    }
    static Map<String,String[]> descriptions() throws java.io.IOException {
        var map=new HashMap<String,String[]>();
        for (var line : BundledCatalog.rows("display.tsv")) {
            var f=line.split("\t",-1);
            if (f.length!=3 || map.put(f[0],f)!=null) throw new java.io.IOException("商品说明重复或损坏");
        }
        return Map.copyOf(map);
    }
    static List<Row> list(BundledCatalog data, Map<String,String[]> names, WorldLedger.State state) {
        return list(data,names,state,Map.of());
    }
    static List<Row> list(BundledCatalog data, Map<String,String[]> names, WorldLedger.State state,
                          Map<FindRules.Find,Long> carried) {
        var result=new ArrayList<Row>();
        var pouch=state.pouch();
        result.add(new Row("回收","all",1,"整单回收 · "+carried.values().stream().mapToLong(Long::longValue).sum()+" 件","回收主背包和快捷栏中的搜获物",0,""));
        for (var f : data.loot().items()) {
            var n=names.get(f.id());
            var title=f.color()+" · "+n[1]+" · "+f.credits()+" G";
            if (carried.containsKey(f)) result.add(new Row("回收",f.id(),1,"回收 1 件 · "+title+" ×"+carried.get(f),"持有 "+carried.get(f),0,""));
            boolean known=pouch.discovered().contains(f.id());
            result.add(new Row("图鉴",f.id(),1,known?title:"未发现 · "+f.color(),known?n[2]:"探索更多箱桶",0,""));
        }
        for (var type : Weapon.values()) {
            long iron=0, diamond=0, permits=0;
            for (int t=3;t>=1;t--) {
                var cost=data.membership().get(new Level(type,t));
                iron+=cost.iron(); diamond+=cost.diamond(); permits+=cost.permits();
                result.add(new Row("会员",type.name(),t,weapon(type)+" T"+t+" · 铁 "+cost.iron()+" 钻 "+cost.diamond()+" 证 "+cost.permits(),
                        "当前 T"+state.account().tier(type)+" · "+(t==3?"入门":"前置 T"+(t+1))+" · 累计铁 "+iron+" 钻 "+diamond+" 证 "+permits+" · 升级不可撤销",0,""));
            }
        }
        for (var id : new TreeSet<>(names.keySet())) {
            var n=names.get(id);
            var q=data.quotes().get(id);
            var part=data.attachments().get(id);
            if (part!=null) {
                var color=List.of("红","金","紫","").get(part.tier());
                var slot=Market.TECH.get(id);
                result.add(new Row("配件",id,1,"T"+part.tier()+" "+slot.slot().label+" "+n[1]+" · "+part.credits()+" G "+(color.isEmpty()?"":color+"1"),
                        (slot.status()==Market.Status.OPEN?"":"暂停供应 "+slot.status()+" ")+n[2],part.credits(),color));
            } else if (q!=null) {
                String tab=switch(q.kind()) { case GOODS -> "供货"; case EXTRA -> "扩展"; case GUN -> "枪械"; case AMMO -> "弹药"; };
                var level=q.level();
                String title=(level==null?"":weapon(level.type())+" T"+level.tier()+" ")+n[1];
                String info=n[2]+(tab.equals("枪械")?" · 弹药 "+q.ammo():"");
                result.add(new Row(tab,id,1,title+" ×"+q.count()+" · "+q.price()+" G",info,q.price(),""));
                if (tab.equals("枪械")) {
                    var ammo=data.quotes().get(q.ammo());
                    long total=q.price()+ammo.price();
                    result.add(new Row(tab,"kit:"+id.replace(':','/'),1,"起装 "+title+" +"+ammo.count()+" 发 · "+total+" G",info,total,""));
                }
            }
        }
        return result;
    }
}
