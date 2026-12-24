package greytrade;

import java.util.*;
import static greytrade.ShopCatalog.*;

/** 搜索、比较和跨店历史留在当前客户端，本地推算永远不作为成交凭据。 */
final class ShopView {
    static final String[] STORES={"格雷商行","北方兵器","泰克改枪店"};
    static final String[] SLOGANS={"带回来的宝贝，件件都算数。","挑把趁手的，弹药也给你备齐。","告诉我枪型，剩下的交给我。"};
    static final String[][] TABS={{"回收","供货","图鉴"},{"枪械","弹药","会员","扩展"},{"全部","瞄具","枪口","握把","枪托","激光","弹匣"}};
    static final List<String> WEAPONS=List.of("手枪","冲锋枪","步枪","霰弹枪","狙击枪","机枪","重型武器");
    static final List<String> KEYS=List.of("PISTOL","SMG","RIFLE","SHOTGUN","SNIPER","MG","RPG");
    static final String[] SORT={"默认顺序","价格从低到高","价格从高到低","档位优先"};
    static final String PERMIT="greytrade:northern_permit";
    static final List<String> FIRST=List.of("tacz:ak47","tacz:m4a1","tacz:hk416d","tacz:scar_l","tacz:aug",
        "tacz:g36k","tacz:scar_h","tacz:m16a4","tacz:qbz_191","tacz:sight_coyote","tacz:scope_acog_ta31",
        "tacz:sight_552","tacz:scope_mk5hd","tacz:scope_vudu","tacz:sight_t1");
    static final Set<String> stars=new HashSet<>();
    static final class State {
        final int shop;
        int tab,sort,scroll;
        boolean old;
        String category="全部",query="",fit="",selected="",pin="";
        boolean favorites,afford,kit;
        Payment payment=Payment.MIXED;
        State(int shop,int tab) { this.shop=shop; this.tab=tab; }
        String section(){ return shop==2?"配件":TABS[shop][tab]; }
    }
    final ShopLink account;
    private final State[] states={new State(0,0),new State(1,0),new State(2,0)};
    private record Waypoint(State origin,State target) {}
    private final Deque<Waypoint> trail=new ArrayDeque<>();
    State s;
    List<Item> items=List.of();
    Item selected;
    int tripSize;
    record Cargo(long count,long credits,long purple,long gold,long red,int kinds) {
        static Cargo total(Map<String,Long> list){
            long count=0,sum=0,purple=0,gold=0,red=0;
            for(var e:list.entrySet()){
                var item=get(e.getKey());long n=e.getValue();
                count+=n;sum+=item.price()*n;
                switch(item.tier()){case "紫"->purple+=n;case "金"->gold+=n;case "红"->red+=n;default->{}}
            }
            return new Cargo(count,sum,purple,gold,red,list.size());
        }
    }
    Cargo trip,old;
    boolean cargo(){return s.section().equals("回收");}
    int index(){return cargo()&&s.old?items.lastIndexOf(selected):items.indexOf(selected);}
    boolean hidden(){return s.old?items.size()-tripSize<old.kinds():tripSize<trip.kinds();}
    int revision=-1;

    ShopView(ShopLink link,int shop) {
        account=link;
        states[1].category="步枪";
        s=states[shop];
        update();
    }
    void store(int shop) {
        trail.clear();
        s=states[shop];
        update();
    }
    void tab(int tab) {
        var next=new State(s.shop,tab);
        if (s.shop==2) next.fit=s.fit;
        s=states[s.shop]=next;
        update();
    }
    void jump(int shop,int tab,String id,String category,String fit,String query) {
        if (trail.size()>=20) trail.removeLast();
        trail.push(new Waypoint(s,states[shop]));
        s=states[shop]=new State(shop,tab);
        s.selected=id;s.category=category;s.fit=fit;s.query=query;
        update();
    }
    String backTitle(){
        if (trail.isEmpty()) return "返回背包";
        var prior=trail.peek().origin();
        return "返回"+(prior.shop==s.shop?caption(prior.section()):STORES[prior.shop]);
    }
    boolean back() {
        if (trail.isEmpty()) return false;
        var previous=trail.pop();
        states[s.shop]=previous.target();
        s=previous.origin();
        states[s.shop]=s;
        update();return true;
    }
    boolean returningToMember(){return !trail.isEmpty()&&trail.peek().origin().section().equals("会员");}
    static String caption(String tab) {
        return tab.equals("供货")?"物资":tab;
    }
    static String name(Item i){return i.name().replace("【机械动力】","机械 · ").replace("【安山科技】","安山 · ");}
    static String key(String category) {int n=WEAPONS.indexOf(category);return n<0?"":KEYS.get(n);}
    static int tier(Item i){return i.tier().startsWith("T")?Integer.parseInt(i.tier().substring(1)):0;}
    int level(Item i){return account.levels.getOrDefault(key(i.category()),-1);}
    boolean owns(Item i){return level(i)>0 && level(i)<=tier(i);}
    boolean locked(Item i){
        if (i.tab().equals("弹药")) return !i.fits().isEmpty() && i.fits().stream().map(ShopCatalog::get).allMatch(this::locked);
        return i.tab().equals("枪械") && level(i)>=0 && !owns(i);
    }
    int nextTier(Item i){int l=level(i);return l<=0?3:Math.max(1,l-1);}
    long memory(String color){return switch(color){case "紫"->account.purple;case "金"->account.gold;case "红"->account.red;default->Long.MAX_VALUE;};}
    long price(Item i){return s.kit&&i.pack()>0?i.pack():i.price();}
    boolean possible(Item i) {
        if (!i.available()) return false;
        if (s.section().equals("图鉴")) return account.seen.contains(i.id());
        if (s.section().equals("会员")) return level(i)>=0&&!owns(i)&&tier(i)==nextTier(i)&&account.iron>=i.iron()
                &&account.diamond>=i.diamond()&&account.permits>=i.permits();
        if (cargo()) return true;
        if(i.tab().equals("枪械")){
            if(!owns(i))return false;
            if(account.catalog.prices!=null){
                var due=account.catalog.estimate(orderKey(i),s.payment,account.inventory);
                return due.enough() && due.credits()<=account.balance;
            }
        }
        if(i.tab().equals("弹药")&&i.fits().stream().map(ShopCatalog::get).noneMatch(this::owns))return false;
        return price(i)<=account.balance&&memory(i.memory())>0;
    }
    String orderKey(Item i){return s.kit&&i.pack()>0?"kit:"+i.id().replace(':','/'):i.id();}
    List<String> categories(){
        if(s.shop==2)return List.of("T3","T2","T1","T0");
        if(s.shop==1)return WEAPONS;
        return s.section().equals("供货")?List.of("矿石","工厂","航运","军需","异界","许可"):List.of("工业","电子","航空","生活","文物","军需");
    }
    private static String compact(String line){
        return line.toLowerCase(Locale.ROOT).replace("-","").replace(".","").replace("_","").replace(" ","");
    }
    static boolean search(Item i,String query) {
        if(query.isBlank())return true;
        var ammo=get(i.ammo());
        var text=new StringBuilder(i.name()).append(i.id()).append(i.category()).append(i.slot())
                .append(i.tier()).append(i.note()).append(i.source()).append(i.ammo());
        if(ammo!=null)text.append(ammo.name());
        for(String fit:i.fits())text.append(fit).append(get(fit).name());
        String hay=compact(text.toString());
        for(String word:query.strip().split("\\s+")){
            if(i.tab().equals("枪械")&&word.matches("[Tt][123]")) {
                if(!word.equalsIgnoreCase(i.tier()))return false;
            }else if(!hay.contains(compact(word)))return false;
        }
        return true;
    }
    private boolean matches(Item i) {
        boolean wanted=switch(s.section()){
            case "回收" -> account.sell.getOrDefault(i.id(),0L)>0||account.trip.getOrDefault(i.id(),0L)>0;
            default -> i.tab().equals(s.section());
        };
        if(!wanted || (s.favorites&&!stars.contains(i.id())) || (s.afford&&!possible(i)))return false;
        if(s.shop==2 && ((s.tab>0&&!i.slot().equals(TABS[2][s.tab]))||(!s.fit.isEmpty()&&(!i.available()||!i.fits().contains(s.fit)))))return false;
        if(!s.category.equals("全部")){
            if(i.tab().equals("弹药")){
                if(i.fits().stream().noneMatch(id->get(id).category().equals(s.category)))return false;
            }else if(!(s.shop==2?i.tier():i.category()).equals(s.category))return false;
        }
        return search(i,s.query);
    }
    String cargoLabel(int index){
        boolean prior=index>=tripSize;
        String prefix=trip.count()>0&&old.count()>0?(prior?"可收 ":"待交 "):"";
        return prefix+"×"+(prior?account.sell:account.trip).get(items.get(index).id());
    }
    void filter(){s.scroll=0;update();}
    void clearCargoFilters(){s.query="";s.category="全部";s.favorites=false;filter();}
    void update(){
        revision=account.revision;
        Comparator<Item> sort=switch(s.sort){
            case 1->Comparator.comparingLong(this::price);
            case 2->Comparator.comparingLong(this::price).reversed();
            case 3->Comparator.comparing(Item::tier);
            default->Comparator.comparingInt(i->{int n=FIRST.indexOf(i.id());return n<0?500:n;});
        };
        items=account.catalog.shelf.stream().filter(this::matches).sorted(sort).toList();
        if(cargo()){
            trip=Cargo.total(account.trip);old=Cargo.total(account.sell);
            var groups=new ArrayList<Item>();
            for(var i:items)if(account.trip.getOrDefault(i.id(),0L)>0)groups.add(i);
            tripSize=groups.size();
            for(var i:items)if(account.sell.getOrDefault(i.id(),0L)>0)groups.add(i);
            items=List.copyOf(groups);
            if(!items.isEmpty()){
                var wanted=get(s.selected);
                int target=wanted==null?-1:s.old?items.lastIndexOf(wanted):items.indexOf(wanted);
                if(target<0)target=s.old&&items.size()>tripSize?tripSize:0;
                choose(target);
            }else selected=null;
            return;
        }
        selected=items.stream().filter(i->i.id().equals(s.selected)).findFirst().orElse(items.isEmpty()?null:items.getFirst());
        if(selected!=null)s.selected=selected.id();
    }
    void choose(int index){
        s.old=cargo()&&index>=tripSize;
        choose(items.get(index));
    }
    void choose(Item i){s.selected=i.id();selected=i;}
    void star(Item i){if(!stars.remove(i.id()))stars.add(i.id());update();}
    void member(Item i){
        int next=nextTier(i);
        jump(1,2,key(i.category())+":"+next,i.category(),"","");
    }
    static List<Item> fitting(Item i){
        return all().stream().filter(p->p.tab().equals("配件")&&p.available()&&p.fits().contains(i.id())).toList();
    }
}
