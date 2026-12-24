package greytrade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import static greytrade.Counter.*;

/** v8 只接受当前页行号。后台预览只读取数量和等级，绝不使用其确认号。 */
final class ShopLink {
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
    private static final Map<String,Row> ROWS=new HashMap<>();
    private static final Map<String,String> FINDS=new HashMap<>();
    private static final Map<String,String> MEMBERS=new HashMap<>();
    static {
        try {
            var data=BundledCatalog.load();
            var known=new HashSet<String>();
            for (var item:data.loot().items()) known.add(item.id());
            UUID id=new UUID(0,0);
            var pouch=new FindRules.Pouch(id,0,Map.of(),Map.of(),known);
            var state=new WorldLedger.State(TradeRules.Account.initial(id),pouch,0);
            for (var row:list(data,descriptions(),state)) {
                String key=row.key();
                if (row.tab().equals("会员")) {
                    MEMBERS.put(row.label(),key);
                    key+=":"+row.quantity();
                }
                if (row.tab().equals("图鉴")) check(FINDS.put(row.label(),key)==null);
                check(ROWS.put(key,row)==null);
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
    private long pending, sentAt, validUntil, collectAt;
    private Page offer;
    private String action="";
    private boolean submitted;

    ShopLink(BiConsumer<Long,String> send) { this(send,LIVE); }
    ShopLink(BiConsumer<Long,String> send,Pacer pacer) {
        this.send=send;
        this.pacer=pacer;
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
        jobs.clear(); current=null; pending=0; request=null;
        show(Page.note("error",message));
    }
    private void show(Page next) {
        dialog=next;
        if (next!=offer) offer=null;
        busy=false; submitted=false; syncing=false; revision++;
    }
    private void resume() {
        if (busy || request!=null || offer!=null) return;
        current=null;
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
            if (now-sentAt>=6000) stop(submitted?"未收到回执，请先核对账户和聊天记录，勿重复下单。":"响应超时，请刷新。");
            return;
        }
        if (offer!=null && now>=validUntil) show(Page.note("error","报价已过期，请重新查看。"));
        if (collectAt!=0 && now>=collectAt && !busy && offer==null) {
            collectAt=0;
            jobs.addFirst(this::cargo);
        }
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
        if (id==0 || id!=pending || request==null) return;
        var callback=request.reply;
        pending=0; request=null;
        try {
            if ("error".equals(p.type())) { stop(p.text()); return; }
            callback.accept(p);
            resume();
        } catch (RuntimeException ex) {
            stop(submitted?"回执异常，请先核对账户和聊天记录。":"服务端资料已变化，请刷新后再试。");
        }
    }
    void refresh() {
        if (busy || offer!=null || syncing) return;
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
        if (busy) { request=null; pending=0; busy=false; }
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
    private void cargo() { settled(0,new LinkedHashMap<>(),-1); }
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
                else pendingGoods(0,new LinkedHashMap<>());
            });
        });
    }
    private void replace(Map<String,Long> target,Map<String,Long> items) {
        if (!target.equals(items)) {
            target.clear(); target.putAll(items); revision++;
        }
    }
    private void pendingGoods(int index,Map<String,Long> items) {
        page("待撤",index,"",p->{
            for (String title:p.labels()) {
                int at=title.lastIndexOf(" ×");
                var key=FINDS.get(title.substring(0,at));
                long n=Long.parseLong(title.substring(at+2));
                check(n>0 && key!=null && items.put(key,n)==null);
            }
            if (index+1<p.pages()) pendingGoods(index+1,items);
            else {
                check(value(items)==pendingValue);
                replace(trip,items);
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
        String key=member ? MEMBERS.get(label) : FINDS.get(label.substring("回收 1 件 · ".length()));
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
                String key=FINDS.get(label);
                check(key!=null && found.add(key));
            }
            if (index+1<p.pages()) album(index+1,found);
            else if (!seen.equals(found)) { seen.clear(); seen.addAll(found); revision++; }
        });
    }

    void quote(String tab,String key) {
        if (busy || offer!=null) return;
        var row=ROWS.get(key);
        boolean resale="回收".equals(tab);
        if (row==null || !(row.tab().equals(tab) || resale && row.tab().equals("图鉴"))) {
            show(Page.note("error","没有找到对应商品。")); return;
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
            ask("view|"+position,detail->{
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
        } else if (action.equals("会员")) pass=-ShopCatalog.get(key).permits();
        else if (!row.color().isEmpty()) memory[colors.indexOf(row.color())]=-1;
        check(credits==number(m,1) && pass==number(m,5));
        for (int i=0;i<3;i++) check(memory[i]==number(m,i+2));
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
        if (busy || offer!=null || collectAt!=0) return;
        begin("待撤");
        page(action,0,"",p->{
            if (pendingValue==0) {
                replace(trip,Map.of());
                show(Page.note("info","当前没有待交货物。"));
                return;
            }
            submitted=true;
            ask("deliver",result->{
                check("result".equals(result.type()));
                if (result.text().startsWith("已受理交货"))
                    collectAt=pacer.now()+(route.contains("停留 5 秒")?5600:100);
                show(result);
            });
        });
        tick();
    }
}
