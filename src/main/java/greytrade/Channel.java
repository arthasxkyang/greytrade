package greytrade;

import java.util.*;
import java.util.function.BiConsumer;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import static greytrade.Counter.*;
import static greytrade.TradeRules.*;

final class Channel {
    record Ask(long id,String body) implements CustomPacketPayload {
        static final Type<Ask> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("greytrade","request"));
        static final StreamCodec<FriendlyByteBuf,Ask> CODEC=StreamCodec.of((b,v)->b.writeLong(v.id).writeUtf(v.body,192),b->new Ask(b.readLong(),b.readUtf(192)));
        public Type<Ask> type() { return TYPE; }
    }
    record Reply(long id,String body) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("greytrade","page"));
        static final StreamCodec<FriendlyByteBuf,Reply> CODEC=StreamCodec.of((b,v)->b.writeLong(v.id).writeUtf(v.body,131072),b->new Reply(b.readLong(),b.readUtf(131072)));
        public Type<Reply> type() { return TYPE; }
    }
    record Discovery(Reveal signal) implements CustomPacketPayload {
        static final Type<Discovery> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("greytrade","discovery"));
        static final StreamCodec<FriendlyByteBuf,Discovery> CODEC=StreamCodec.of((buf,msg)->{
            Reveal r=msg.signal();
            buf.writeUUID(r.request());
            buf.writeVarInt(r.menuId());
            buf.writeVarInt(r.tier());
            buf.writeEnum(r.status());
            buf.writeUtf(r.itemId(),96);
        },buf->new Discovery(new Reveal(buf.readUUID(),buf.readVarInt(),buf.readVarInt(),
                buf.readEnum(Reveal.Status.class),buf.readUtf(96))));
        public Type<Discovery> type() { return TYPE; }
    }
    static java.util.function.Consumer<Reveal> discovery=signal->{};
    static final Gson JSON=new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
    static BiConsumer<Long,Page> receive=(id,page)->{};
    private static final Map<Object,Counter> sessions=new IdentityHashMap<>();
    private static Map<String,String[]> names;
    static void clear() { sessions.clear(); }
    static void register(net.neoforged.bus.api.IEventBus bus) throws java.io.IOException {
        names=descriptions();
        bus.addListener((RegisterPayloadHandlersEvent event)->{
            var r=event.registrar("12");
            r.playToClient(Discovery.TYPE,Discovery.CODEC,(msg,ctx)->discovery.accept(msg.signal()));
            r.playToServer(Ask.TYPE,Ask.CODEC,(msg,ctx)->{
                var p=(ServerPlayer)ctx.player();
                if (!net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(p.connection,Reply.TYPE.id()) || !Trips.online(p) || Trips.book==null || !p.connection.isAcceptingMessages()) return;
                var session=sessions.computeIfAbsent(p.connection,k->new Counter());
                long now=System.nanoTime()/1000000;
                if (!session.allow(now)) {
                    if (session.warn()) ctx.reply(new Reply(msg.id,JSON.toJson(Page.note("error","操作频繁，请稍后刷新"))));
                    return;
                }
                Page page;
                try { page=handle(session,p,msg.body,now); }
                catch (RuntimeException ex) { page=Page.note("error","请求无效或状态变化，请刷新"); }
                ctx.reply(new Reply(msg.id,JSON.toJson(page)));
            });
            r.playToClient(Reply.TYPE,Reply.CODEC,(msg,ctx)->receive.accept(msg.id,JSON.fromJson(msg.body,Page.class)));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
            if (e.getEntity() instanceof ServerPlayer p) sessions.remove(p.connection);
        });
    }
    static void openDrop(ServerPlayer p,UUID owner,UUID flightId) {
        var session=sessions.computeIfAbsent(p.connection,k->new Counter());
        if (!session.allow(System.nanoTime()/1000000)) return;
        var page=DropService.open(p,owner,flightId);
        if (!session.ready) {
            // 没有商店界面的连接仍可近距离查看、确认领取同一箱货物。
            if (page.type().equals("error")) { Trips.tell(p,page.text()); return; }
            var lines=new StringJoiner("、");
            page.text().lines().forEach(line->{
                int split=line.lastIndexOf('=');
                String key=line.substring(0,split);
                lines.add((names.containsKey(key)?names.get(key)[1]:key)+" ×"+line.substring(split+1));
            });
            Trips.tell(p,page.labels().getFirst()+"\n"+lines);
            p.sendSystemMessage(Component.literal("【领取公开空投】").withStyle(style->style.withColor(0x71f2c3)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/cargo pickup "+page.token()))));
            return;
        }
        PacketDistributor.sendToPlayer(p,new Reply(0,JSON.toJson(page)));
    }
    static void search(ServerPlayer p,UUID request,int menuId,FindRules.Find item) {
        var c=sessions.get(p.connection);
        if (c!=null && c.ready) {
            var start=new Reveal(request,menuId,Reveal.tier(item.color()),Reveal.Status.SEARCHING,"");
            PacketDistributor.sendToPlayer(p,new Discovery(start));
        }
    }

    static void award(ServerPlayer p,UUID request,int menuId,FindRules.Find item,boolean waiting,BlockPos pos) {
        var c=sessions.get(p.connection);
        var status=!waiting ? Reveal.Status.STORED : Checkout.grantBlocked(Trips.book,p.getUUID())
                ? Reveal.Status.CHECK : Reveal.Status.WAITING;
        if (c!=null && c.ready) {
            var result=new Reveal(request,menuId,Reveal.tier(item.color()),status,item.id());
            PacketDistributor.sendToPlayer(p,new Discovery(result));
        }
        if (waiting || c==null || !c.ready) {
            String hint=switch (status) {
                case WAITING -> "待入包，腾出空间并关箱后自动补发";
                case CHECK -> "待入包，请重登核对";
                default -> status.label;
            };
            Trips.tell(p,names.get(item.id())[1]+" · "+item.color()+"色 · 回收价 "+item.credits()+" G · "+hint);
        }
        broadcastRed(p,pos,item);
    }

    // 开箱者按本人的揭晓回执播放，其他玩家只听到从原箱位置传来的红色揭晓声。
    static void broadcastRed(ServerPlayer opener,BlockPos pos,FindRules.Find item) {
        if (item.color().equals("红"))
            opener.serverLevel().playSound(opener,pos,FindSounds.get(Reveal.tier("红"),true),SoundSource.PLAYERS,0.82f,1.0f);
    }
    static Page handle(Counter c,ServerPlayer p,String body,long now) {
        var prices=Trips.book.prices;
        var data=prices.data();
        if (body.equals("hello|12") && !c.ready) {
            c.ready=true;
            return new Page("hello",Long.toString(prices.version()),prices.wire(),List.of(),"",0);
        }
        if (!c.ready) return Page.note("error","请重新连接以同步目录");
        if (body.equals("crate") || body.startsWith("dispatch|") || body.startsWith("collect|") || body.startsWith("inspect|"))
            return DropService.handle(p,body.split("\\|",-1));
        var s=Trips.book.state(p.getUUID());
        var a=s.account();
        var pouch=s.pouch();
        var f=body.split("\\|",-1);
        if (f.length==6 && f[0].equals("page")) {
            int page=Integer.parseInt(f[2]), size=Integer.parseInt(f[3]);
            if (page<0 || page>500 || size<1 || size>8 || f[5].length()>64) throw new IllegalArgumentException();
            var slots=Checkout.copy(p);
            var held=Checkout.carried(slots);
            var rows=list(data,names,s,held).stream().filter(row->row.matches(f[1],f[5],a,f[4].equals("1"))).toList();
            int begin=Math.min(page*size,rows.size());
            c.rows=rows.subList(begin,Math.min(begin+size,rows.size()));
            c.revision=a.revision();
            long value=FindRules.payout(pouch,held).credits();
            var inv=Market.counts(Checkout.snapshot(p,slots));
            return new Page("page",Trips.wallet(a)+" 证 "+a.permits()+" 可收 "+value+" G",
                    Trips.route(p)+" · 铁 "+inv.getOrDefault(IRON,0L)+" 钻 "+inv.getOrDefault(DIAMOND,0L),
                    c.rows.stream().map(Row::label).toList(),"",Math.max(1,(rows.size()+size-1)/size));
        }
        if (f.length==2 && f[0].equals("confirm") && c.repeat(f[1])) return c.receipt;
        if (c.revision!=a.revision()) return Page.note("error","账户修订已变化，请刷新");
        if ((f.length==2 || f.length==3) && f[0].equals("view")) {
            String payment=f.length==2 ? "g" : f[2];
            if (!Set.of("g","material","mixed").contains(payment)) return Page.note("error","支付方式无效");
            var row=c.rows.get(Integer.parseInt(f[1]));
            var detail=row.key()+"\n"+row.info();
            if (Set.of("图鉴","扩展").contains(row.tab()))
                return Page.note("info",row.label()+"\n"+(row.tab().equals("扩展")?"暂停供应\n":"")+detail);
            try {
                var offer=preview(p,s,row,payment);
                return new Page("view",row.label(),offer.summary()+"\n"+detail,List.of(),c.issue(offer,now),0);
            } catch (Denied ex) {
                return Page.note("info",row.label()+"\n"+reason(ex,row,s,p,payment)+"\n"+detail);
            } catch (IllegalArgumentException ex) {
                return Page.note("info",row.label()+"\n"+ex.getMessage()+"\n"+detail);
            }
        }
        if (f.length==2 && f[0].equals("confirm")) {
            var offer=c.consume(f[1],now,a.revision(),pouch.revision());
            if (offer==null) return Page.note("error","确认号无效或报价已过期");
            var row=offer.row();
            if (!Trips.trading(p) || !offer.inventory().equals(Checkout.snapshot(p,Checkout.copy(p))))
                return Page.note("error","背包或战斗状态变化，请重新预览");
            int ok=row.tab().equals("回收") ? Trips.sell(p,a.revision(),row.key().replace("greytrade:find/",""),data)
                    : Checkout.submit(Trips.book,p,a.revision(),new Market.Intent(prices.version(),row.key(),row.quantity(),offer.payment()));
            c.receipt=ok==1 ? Page.note("result","成交 #"+a.revision()+" · "+row.label()+"\n"+offer.summary()
                    +"\n实际余额 "+Trips.wallet(Trips.book.state(p.getUUID()).account()))
                    : Page.note("error","未确认成交，请核查聊天回执与账户");
            return c.receipt;
        }
        return Page.note("error","请求格式错误");
    }
    private static String reason(Denied ex,Row r,WorldLedger.State s,ServerPlayer p,String payment) {
        var data=Trips.book.prices.data();
        var a=s.account();
        if (r.tab().equals("会员")) {
            var cost=data.membership().get(new Level(Weapon.valueOf(r.key()),r.quantity()));
            var inv=Market.counts(Checkout.snapshot(p,Checkout.copy(p)));
            return "只可升级下一档 · 还缺铁 "+Math.max(0,cost.iron()-inv.getOrDefault(IRON,0L))
                    +" 钻 "+Math.max(0,cost.diamond()-inv.getOrDefault(DIAMOND,0L))+" 证 "+Math.max(0,cost.permits()-a.permits());
        }
        return switch(ex.reason) {
            case NO_CREDITS -> payment.equals("g") ? "还缺 "+(r.price()-a.credits())+" G" : "余额不足，请核对材料和弹药费用";
            case NO_MEMORY -> "缺少"+r.color()+"色记忆 1";
            case LOCKED -> "请先解锁对应枪种与档位";
            case MISSING_ITEMS -> r.tab().equals("回收") ? "没有可回收货物" : "背包材料不足";
            default -> "交易条件不符 "+ex.reason;
        };
    }
    private static Counter.Offer preview(ServerPlayer p,WorldLedger.State s,Row row,String payment) {
        var prices=Trips.book.prices;
        if (!payment.equals("g") && !Set.of("枪械","起装").contains(row.tab()))
            throw new IllegalArgumentException("仅枪械可用材料支付");
        boolean crate=false;
        if (!Trips.trading(p)) throw new IllegalArgumentException("需要生存模式、脱战并清空鼠标持物");
        if (Trips.book.outstanding(p.getUUID())!=null) throw new IllegalArgumentException("未决订单，请重登核对");
        var a=s.account();
        var pouch=s.pouch();
        var slots=Checkout.copy(p);
        String before=Checkout.snapshot(p,slots);
        Plan plan;
        if (row.tab().equals("回收")) {
            var removed=Checkout.removeFinds(p,slots,row.key()).moved(prices.data().loot());
            var sale=FindRules.payout(pouch,removed);
            var paid=new Account(a.owner(),Math.addExact(a.revision(),2),Math.addExact(a.credits(),sale.credits()),
                    a.permits(),a.tiers(),a.memory().plus(sale.memory()));
            var take=new TreeMap<String,Long>();
            removed.forEach((item,n)->take.put(item.id(),n));
            plan=new Plan(paid,pouch,take,Map.of());
        } else {
            var part=Market.TECH.get(row.key());
            if (part!=null && part.status()!=Market.Status.OPEN) throw new IllegalArgumentException("该配件暂停供应");
            var intent=new Market.Intent(prices.version(),row.key(),row.quantity(),payment);
            plan=Market.quote(s,Trips.book.shop,intent,before,prices);
            crate=Market.airdrop(intent);
            plan.take().forEach((id,n)->Checkout.change(slots,Checkout.sample(id),n,false));
            if (crate) plan.give().keySet().forEach(id->Checkout.product(p,id));
            else plan.give().forEach((id,n)->Checkout.change(slots,Checkout.product(p,id),n,true));
        }
        var next=plan.next();
        String summary="变动 "+(next.credits()-a.credits())+" G · 紫 "+(next.memory().purple()-a.memory().purple())
                +" 金 "+(next.memory().gold()-a.memory().gold())+" 红 "+(next.memory().red()-a.memory().red())
                +" 证 "+(next.permits()-a.permits())+"\n结余 "+Trips.wallet(next)+" 证 "+next.permits()
                +(plan.give().isEmpty()?"":"\n交付 "+plan.give())+(plan.take().isEmpty()?"":"\n扣除 "+plan.take());
        if (crate) summary+="\n配送 空投箱";
        return new Counter.Offer(row,a.revision(),pouch.revision(),before,summary,payment);
    }
}
