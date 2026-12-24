package greytrade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import greytrade.ShopCatalog.Payment;
import static greytrade.Counter.*;

/** 报价绑定当前连接的同步目录与页内行号。后台只读取数量和等级，绝不使用其确认号。 */
final class ShopLink {
    final ShopCatalog catalog;
    Map<String,Long> inventory=Map.of(), crate=Map.of();
    Payment payment=Payment.G;
    private String gunKey;
    private ShopCatalog.Estimate estimate;
    long balance=-1, purple, gold, red, permits, iron, diamond, pendingValue;
    String route="";
    final Map<String,Long> sell=new LinkedHashMap<>(), trip=new LinkedHashMap<>();
    final Set<String> seen=new HashSet<>();
    final Map<String,Integer> levels=new HashMap<>();
    final List<String> log=new ArrayList<>();
    Page dialog;
    boolean busy, syncing;
    int revision;

    private static final Pattern WALLET=Pattern.compile("(\\d+) G · 紫 (\\d+) 金 (\\d+) 红 (\\d+) 证 (\\d+) 待撤 (\\d+) G");
    private static final Pattern STOCK=Pattern.compile("(.+) · 铁 (\\d+) 钻 (\\d+)");
    private static final Pattern HOLD=Pattern.compile("持有 (\\d+)");
    private static final Pattern LEVEL=Pattern.compile("当前 T([0-3]) · .*");
    private static final Pattern ALL=Pattern.compile("整单回收 · (\\d+) 件");
    private static final Pattern DELTA=Pattern.compile("变动 (-?\\d+) G · 紫 (-?\\d+) 金 (-?\\d+) 红 (-?\\d+) 证 (-?\\d+)");

    // 复用服务端同一份目录及行格式，完整标签与详情中的独立 ID 行均须匹配。
    private final Map<String,Row> rows=new HashMap<>();
    private final Map<String,String> finds=new HashMap<>();
    private final Map<String,String> members=new HashMap<>();
    private void index() {
        try {
            var data=catalog.prices==null?BundledCatalog.load():catalog.prices.data();
            var known=new HashSet<String>();
            for (var item:data.loot().items()) known.add(item.id());
            UUID id=new UUID(0,0);
            var pouch=new FindRules.Pouch(id,0,Map.of(),Map.of(),known);
            var state=new WorldLedger.State(TradeRules.Account.initial(id),pouch,0);
            for (var row:list(data,descriptions(),state)) {
                String key=row.key();
                if (row.tab().equals("会员")) {
                    members.put(row.label(),key);
                    key+=":"+row.quantity();
                }
                if (row.tab().equals("图鉴")) check(finds.put(row.label(),key)==null);
                check(rows.put(key,row)==null);
            }
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    // 跨界面共享发送节拍和编号，旧界面的迟到包不能被新界面误认。
    static final class Pacer {
        private final LongSupplier clock;
        private long next=Long.MIN_VALUE;
        Pacer(LongSupplier clock) { this.clock=clock; }
        long now() { return clock.getAsLong(); }
    }
    private static final Pacer LIVE=new Pacer(()->System.nanoTime()/1_000_000);
    private static long sequence;
    private final BiConsumer<Long,String> send;
    private final Pacer pacer;
    private final Deque<Runnable> jobs=new ArrayDeque<>();
    private Runnable current;
    private record Request(String body,Consumer<Page> reply) {}
    private Request request;
    private long pending, sentAt, validUntil, collectAt, pollAt;
    private long deliveryNumber;
    private boolean refreshTrip,checkingTrip;
    boolean delivering(){return collectAt!=0 || refreshTrip || checkingTrip;}
    private long allowCrateActionAt=Long.MIN_VALUE;
    private Page offer;
    private String action="";
    private boolean submitted;
    private boolean publicOnly;

    ShopLink(BiConsumer<Long,String> send) { this(send,LIVE); }
    ShopLink(BiConsumer<Long,String> send,Pacer pacer) {
        this(send,pacer,new ShopCatalog(null));
    }
    ShopLink(BiConsumer<Long,String> send,ShopCatalog catalog) { this(send,LIVE,catalog); }
    ShopLink(BiConsumer<Long,String> send,Pacer pacer,ShopCatalog catalog) {
        this.send=send;
        this.pacer=pacer;
        this.catalog=catalog;
        index();
    }
    void inventory(Map<String,Long> next) {
        if (!next.equals(inventory)) {
            inventory=Map.copyOf(next);
            revision++;
        }
    }
    private static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("账单与本地目录不符");
    }
    private static long number(Matcher m,int index) { return Long.parseLong(m.group(index)); }
    private void account(Page p) {
        var a=WALLET.matcher(p.title());
        var b=STOCK.matcher(p.text());
        check(a.matches() && b.matches());
        long money=number(a,1), v=number(a,2), g=number(a,3), r=number(a,4), pass=number(a,5);
        long value=number(a,6), fe=number(b,2), gem=number(b,3);
        if (balance!=money || purple!=v || gold!=g || red!=r || permits!=pass ||
                pendingValue!=value || iron!=fe || diamond!=gem || !route.equals(b.group(1))) {
            balance=money; purple=v; gold=g; red=r; permits=pass;
            pendingValue=value; iron=fe; diamond=gem; route=b.group(1); revision++;
        }
    }
    private void ask(String body,Consumer<Page> reply) {
        check(request==null);
        request=new Request(body,reply);
    }
    private void page(String tab,int index,String query,Consumer<Page> reply) {
        check(index>=0 && index<20 && query.length()<=64 && !query.contains("|"));
        ask("page|"+tab+"|"+index+"|8|0|"+query,p->{
            check(p.type().equals("page") && p.pages()>index && p.pages()<=20 && p.labels().size()<=8);
            account(p);
            reply.accept(p);
        });
    }
    private void stop(String message) {
        jobs.clear(); current=null; pending=0; request=null; checkingTrip=false;
        if(action.equals("空投箱"))crate=Map.of();
        show(Page.note("error",message));
    }
    private void show(Page next) {
        dialog=next;
        if (next!=offer) offer=null;
        busy=false; submitted=false; syncing=false; revision++;
    }
    private void resume() {
        if (publicOnly || busy || request!=null || offer!=null || inCrate()) return;
        current=null;
        if(refreshTrip){
            current=this::syncTrip;
            current.run();
        }
        while (request==null && !jobs.isEmpty()) {
            current=jobs.removeFirst();
            current.run();
        }
        syncing=request!=null;
        if (!syncing) current=null;
    }
    void tick() {
        long now=pacer.now();
        if (pending!=0) {
            if (now-sentAt>=6000) stop(action.equals("空投箱")?"未收到回执，请重新打开空投箱，核对清单和背包。":
                submitted?"未收到回执，请先核对账户和聊天记录，勿重复下单。":"响应超时，请刷新。");
            return;
        }
        if (offer!=null && now>=validUntil) show(Page.note("error","报价已过期，请重新查看。"));
        if (collectAt!=0 && now>=collectAt) {
            collectAt=0;
            refreshTrip=true;
        }
        if (inCrate() && !dialog.title().equals("待投放") && now>=pollAt && request==null)
            inspectCrate();
        resume();
        if (request==null || now<pacer.next) return;
        if (request.body.startsWith("confirm|") && now>=validUntil) {
            stop("报价已过期，请重新查看。");
            return;
        }
        pending=++sequence;
        sentAt=now;
        pacer.next=now+125;
        try { send.accept(pending,request.body); }
        catch (RuntimeException ex) { stop("连接中断，请先核对账户和聊天记录。"); }
    }
    void accept(long id,Page p) {
        if(id==0 && "delivery".equals(p.type())){
            if(publicOnly)return;
            deliveryNumber++;
            collectAt=0;
            refreshTrip=true;
            log.addFirst(p.text());
            if(log.size()>50)log.removeLast();
            revision++;
            // 直接交货的最终通知有时先于受理回执。只结束本次交货请求，其他操作继续等待各自的回复。
            if(busy && submitted && action.equals("待撤")){
                pending=0;request=null;
                show(null);
            }
            if(!busy && offer==null && !inCrate() && current!=null){
                jobs.addFirst(current);
                current=null;request=null;pending=0;
            }
            resume();
            return;
        }
        if (id==0 || id!=pending || request==null) return;
        var callback=request.reply;
        pending=0; request=null;
        try {
            if ("error".equals(p.type())) { stop(p.text()); return; }
            callback.accept(p);
            resume();
        } catch (RuntimeException ex) {
            stop(action.equals("空投箱")?"空投箱信息已变化，请核对背包并重新开箱。":
                submitted?"回执异常，请先核对账户和聊天记录。":"服务端资料已变化，请刷新后再试。");
        }
    }
    void refresh() {
        if (publicOnly || busy || offer!=null || syncing) return;
        dialog=null;
        jobs.clear();
        jobs.add(this::cargo);
        jobs.add(()->members(0,new HashSet<>()));
        jobs.add(()->album(0,new HashSet<>()));
        revision++;
        tick();
    }
    // 用户报价可以抢占后台分页，但后台的下一条 view 必须先重取所属页。
    private void begin(String tab) {
        if (current!=null) jobs.addFirst(current);
        current=null; request=null; pending=0; syncing=false; busy=true;
        action=tab; dialog=null; offer=null; revision++;
    }
    void dismiss() {
        if (submitted) return;
        if (busy || inCrate()) { request=null; pending=0; busy=false; }
        dialog=null; offer=null; revision++;
        resume();
    }
    private static String detail(Page p,String title,String key) {
        boolean preview=p.type().equals("view");
        check(preview ? title.equals(p.title()) : p.type().equals("info") && p.text().startsWith(title+"\n"));
        int i=p.text().lastIndexOf("\n"+key+"\n");
        check(i>=0);
        return p.text().substring(i+key.length()+2);
    }
    private void cargo() {
        pendingGoods(0,new LinkedHashMap<>(),items->{
            replace(trip,items);
            settled(0,new LinkedHashMap<>(),-1);
        });
    }
    private void syncTrip(){
        refreshTrip=false;
        checkingTrip=true;
        pendingGoods(0,new LinkedHashMap<>(),items->{
            replace(trip,items);
            checkingTrip=false;
        });
    }
    private void settled(int index,Map<String,Long> items,long expected) {
        page("回收",index,"",p->{
            var labels=p.labels();
            long count=expected;
            if (index==0) {
                var m=ALL.matcher(labels.getFirst());
                check(m.matches());
                count=number(m,1);
            }
            long n=count;
            inspect(labels,index==0?1:0,false,new HashSet<>(),items,()->{
                if (index+1<p.pages()) { settled(index+1,items,n); return; }
                check(items.values().stream().reduce(0L,Math::addExact)==n);
                replace(sell,items);
                if (pendingValue==0) replace(trip,Map.of());
            });
        });
    }
    private void replace(Map<String,Long> target,Map<String,Long> items) {
        if (!target.equals(items)) {
            target.clear(); target.putAll(items); revision++;
        }
    }
    private void pendingGoods(int index,Map<String,Long> items,Consumer<Map<String,Long>> complete) {
        page("待撤",index,"",p->{
            for (String title:p.labels()) {
                int at=title.lastIndexOf(" ×");
                var key=finds.get(title.substring(0,at));
                long n=Long.parseLong(title.substring(at+2));
                check(n>0 && key!=null && items.put(key,n)==null);
            }
            if (index+1<p.pages()) pendingGoods(index+1,items,complete);
            else {
                check(value(items)==pendingValue);
                complete.accept(items);
            }
        });
    }
    private static long value(Map<String,Long> items) {
        long total=0;
        for (var e:items.entrySet())
            total=Math.addExact(total,Math.multiplyExact(ShopCatalog.get(e.getKey()).price(),e.getValue()));
        return total;
    }
    private void members(int index,Set<String> done) {
        page("会员",index,"",p->inspect(p.labels(),0,true,done,Map.of(),()->{
            if (index+1<p.pages()) members(index+1,done);
            else check(done.size()==TradeRules.Weapon.values().length);
        }));
    }
    private void inspect(List<String> labels,int index,boolean member,Set<String> done,
                         Map<String,Long> items,Runnable complete) {
        if (index>=labels.size()) { complete.run(); return; }
        String label=labels.get(index);
        String key=member ? members.get(label) : finds.get(label.substring("回收 1 件 · ".length()));
        check(key!=null);
        Runnable next=()->inspect(labels,index+1,member,done,items,complete);
        if (member && !done.add(key)) { next.run(); return; }
        ask("view|"+index,p->{
            var m=(member?LEVEL:HOLD).matcher(detail(p,label,key));
            check(m.matches());
            if (member) {
                int level=Integer.parseInt(m.group(1));
                if (!Objects.equals(levels.put(key,level),level)) revision++;
            } else {
                long n=number(m,1);
                check(n>0 && items.put(key,n)==null);
            }
            next.run();
        });
    }
    private void album(int index,Set<String> found) {
        page("图鉴",index,"",p->{
            for (var label:p.labels()) {
                if (label.startsWith("未发现 · ")) continue;
                String key=finds.get(label);
                check(key!=null && found.add(key));
            }
            if (index+1<p.pages()) album(index+1,found);
            else if (!seen.equals(found)) { seen.clear(); seen.addAll(found); revision++; }
        });
    }

    void quote(String tab,String key) {
        quote(tab,key,Payment.G);
    }
    void quote(String tab,String key,Payment mode) {
        if (busy || offer!=null) return;
        var row=rows.get(key);
        boolean resale="回收".equals(tab);
        if (row==null || !(row.tab().equals(tab) || resale && row.tab().equals("图鉴"))) {
            show(Page.note("error","没有找到对应商品。")); return;
        }
        payment=mode;
        estimate=tab.equals("枪械") && catalog.prices!=null?catalog.estimate(key,mode,inventory):null;
        gunKey=estimate==null?null:key;
        if (estimate!=null && !estimate.enough()) {
            show(Page.note("error","背包材料不足，可改用材料补 G。")); return;
        }
        begin(tab);
        String title=row.label();
        if (resale) {
            if (key.equals("all")) {
                long n=sell.values().stream().reduce(0L,Math::addExact);
                title="整单回收 · "+n+" 件";
            } else title="回收 1 件 · "+title;
        }
        locate(row,key,title,0);
        tick();
    }
    private void locate(Row row,String key,String title,int index) {
        String term=row.key();
        page(action,index,term.substring(0,Math.min(term.length(),64)),p->{
            int position=p.labels().indexOf(title);
            if (position<0 && index+1<p.pages()) { locate(row,key,title,index+1); return; }
            check(position>=0 && position==p.labels().lastIndexOf(title));
            ask("view|"+position+(estimate==null?"":"|"+payment.code),detail->{
                String info=detail(detail,title,row.key());
                if ("info".equals(detail.type())) { show(detail); return; }
                check(!Set.of("图鉴","扩展","待撤").contains(action) && !info.startsWith("暂停供应"));
                check(UUID.fromString(detail.token()).toString().equals(detail.token()));
                verify(row,key,detail.text());
                offer=detail;
                validUntil=sentAt+30000;
                show(detail);
            });
        });
    }
    private void verify(Row row,String key,String text) {
        var m=DELTA.matcher(text.lines().findFirst().orElseThrow());
        check(m.matches());
        long credits=-row.price(), pass=key.equals("greytrade:northern_permit")?1:0;
        long[] memory=new long[3];
        var colors=List.of("紫","金","红");
        if (action.equals("回收")) {
            var items=key.equals("all")?sell:Map.of(key,1L);
            credits=value(items);
            for (var entry:items.entrySet()) {
                int index=colors.indexOf(ShopCatalog.get(entry.getKey()).tier());
                if (index>=0) memory[index]=Math.addExact(memory[index],entry.getValue());
            }
        } else if (estimate!=null) {
            credits=-estimate.credits();
        } else if (action.equals("会员")) pass=-ShopCatalog.get(key).permits();
        else if (!row.color().isEmpty()) memory[colors.indexOf(row.color())]=-1;
        if (catalog.prices!=null && Set.of("枪械","弹药","配件","供货").contains(action)) {
            var item=catalog.product(key);
            var delivery=new HashMap<String,Long>();
            if (!key.equals(Market.PERMIT)) delivery.put(item.id(),(long)item.qty());
            if (key.startsWith("kit:")) delivery.put(item.ammo(),(long)item.rounds());
            check(lines(text,"交付 ").equals(delivery));
            check(lines(text,"扣除 ").equals(estimate==null?Map.of():estimate.take()));
            check(text.lines().anyMatch("配送 空投箱"::equals)!=action.equals("供货"));
        }
        check(credits==number(m,1) && pass==number(m,5));
        for (int i=0;i<3;i++) check(memory[i]==number(m,i+2));
    }
    private static Map<String,Long> counts(List<String> entries) {
        var out=new LinkedHashMap<String,Long>();
        for (String line:entries) {
            var pair=line.split("=",-1);
            check(pair.length==2 && pair[0].matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            long n=Long.parseLong(pair[1]);
            check(n>0 && out.put(pair[0],n)==null);
        }
        return Collections.unmodifiableMap(out);
    }
    private static Map<String,Long> lines(String summary,String prefix) {
        var lines=summary.lines().filter(s->s.startsWith(prefix)).toList();
        if (lines.isEmpty()) return Map.of();
        check(lines.size()==1);
        return entries(lines.getFirst().substring(prefix.length()));
    }
    private static Map<String,Long> entries(String value) {
        check(value.startsWith("{") && value.endsWith("}"));
        if (value.equals("{}")) return Map.of();
        return counts(List.of(value.substring(1,value.length()-1).split(", ",-1)));
    }
    static String readable(String line) {
        if (!line.startsWith("扣除 {") && !line.startsWith("交付 {")) return line;
        var labels=new StringJoiner("、");
        try {
            entries(line.substring(3)).forEach((id,n)->{
                var product=ShopCatalog.get(id);
                labels.add((product==null?id:ShopView.name(product))+" ×"+n);
            });
        } catch (IllegalArgumentException ex) { return line; }
        return line.substring(0,3)+labels;
    }
    String summary(Page page) {
        var body=new StringJoiner("\n");
        if (action.equals("回收")) body.add("仅回收往期存货 · "+page.title());
        else if (estimate==null) body.add(page.title());
        else body.add(ShopView.name(catalog.product(gunKey))+" · "+(gunKey.startsWith("kit:")?"起装":"裸枪")+" · "+payment.label);
        body.add("");
        page.text().lines().filter(line->line.startsWith("变动 ")||line.startsWith("结余 ")||
            line.startsWith("交付 ")||line.startsWith("扣除 ")||line.startsWith("配送 "))
            .map(ShopLink::readable).forEach(body::add);
        return body.add("").add("请在 30 秒内确认。").toString();
    }
    boolean publicOnly(){return publicOnly;}
    void openPublic(Page p){
        if(publicOnly || busy || request!=null || dialog!=null || offer!=null)return;
        publicOnly=true;
        action="空投箱";
        try{
            check("public_crate".equals(p.type()) && "已落地".equals(p.title()));
            crateReply(new Page("crate",p.title(),p.text(),p.labels(),p.token(),0),true);
        }catch(RuntimeException ex){
            stop("无法读取空投箱，请重新开箱。");
        }
    }
    boolean inCrate() { return dialog!=null && "crate".equals(dialog.type()); }
    boolean checkingCrate() { return inCrate() && request!=null; }
    boolean canAct(String state) {
        return !busy && inCrate() && !checkingCrate() && dialog.title().equals(state) &&
                !crate.isEmpty() && pacer.now()>=allowCrateActionAt;
    }
    private void crateReply(Page p,boolean landed) {
        if(landed && "info".equals(p.type())){
            crate=Map.of();
            show(p);
            return;
        }
        check("crate".equals(p.type()) && Set.of("待投放","投放中","已落地").contains(p.title()));
        check(!(landed||publicOnly) || p.title().equals("已落地"));
        check(!p.token().isBlank() && p.token().length()<150 && !p.token().contains("|")
                && p.token().chars().noneMatch(Character::isISOControl));
        check(p.labels()!=null && p.labels().size()<=2 && p.labels().stream().noneMatch(Objects::isNull));
        var items=counts(p.text().lines().toList());
        check(!items.isEmpty() || p.title().equals("待投放"));
        crate=items;
        // 一次双击不能在签收回执返回后顺带呼叫下一批。
        if (submitted) allowCrateActionAt=pacer.now()+550;
        pollAt=pacer.now()+1000;
        show(p);
    }
    void showCrate() {
        if (busy || offer!=null || checkingCrate()) return;
        if (publicOnly && !inCrate())return;
        if (!inCrate()) begin("空投箱");
        inspectCrate();
        tick();
    }
    private void inspectCrate(){
        boolean landed=inCrate() && dialog.title().equals("已落地");
        check(!publicOnly || landed);
        ask(landed?"inspect|"+dialog.token():"crate",p->crateReply(p,landed));
    }
    // 投放和领取只由点击触发，已落地的箱子始终按本箱凭据查询。
    void dispatch() { if(!publicOnly)crateAction("待投放","dispatch","|chute"); }
    void collect() { crateAction("已落地","collect",""); }
    private void crateAction(String state,String verb,String option) {
        if (!canAct(state)) return;
        String token=dialog.token();
        begin("空投箱");
        submitted=true;
        ask(verb+"|"+token+option,p->crateReply(p,verb.equals("collect")));
        tick();
    }
    void confirm() {
        if (busy || offer==null || dialog!=offer) return;
        if (pacer.now()>=validUntil) {
            show(Page.note("error","报价已过期，请重新查看。"));
            return;
        }
        String token=offer.token();
        begin(action);
        submitted=true;
        ask("confirm|"+token,p->{
            check("result".equals(p.type()) && p.text().startsWith("成交 #"));
            log.addFirst(p.text());
            if (log.size()>50) log.removeLast();
            if (action.equals("回收")) jobs.addFirst(this::cargo);
            else if (action.equals("会员")) jobs.addFirst(()->members(0,new HashSet<>()));
            else jobs.addFirst(()->page("供货",0,"greytrade:northern_permit",ignored->{}));
            show(p);
        });
        tick();
    }
    void deliver() {
        if (busy || offer!=null || delivering() || trip.isEmpty()) return;
        begin("待撤");
        long before=deliveryNumber;
        pendingGoods(0,new LinkedHashMap<>(),items->{
            if (before!=deliveryNumber || !items.equals(trip)) {
                replace(trip,items);
                show(before!=deliveryNumber?null:Page.note("info","本趟货单已变化，请核对后再交货。"));
                return;
            }
            submitted=true;
            ask("deliver",result->{
                check("result".equals(result.type()) && result.text().startsWith("已受理交货"));
                if (before==deliveryNumber) collectAt=pacer.now()+(route.contains("停留 5 秒")?6800:1000);
                show(null);
            });
        });
        tick();
    }
}
