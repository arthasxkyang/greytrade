package greytrade;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;

public final class Trips {
    private record Zone(String name, int x, int y, int z) {
        double distance(ServerPlayer p) { return Math.hypot(p.getX()-x-.5, p.getZ()-z-.5); }
        boolean contains(ServerPlayer p) { return p.serverLevel().getWorldBorder().isWithinBounds(new BlockPos(x,y,z)) && distance(p) <= 12 && Math.abs(p.getY()-y) <= 5; }
    }
    private static final List<Zone> MAP = List.of(new Zone("出生点",209,69,76),
            new Zone("聚落一",110,72,87), new Zone("聚落二",841,128,646),
            new Zone("聚落三",219,110,-827), new Zone("聚落四",-889,66,228),
            new Zone("聚落五",87,80,1260), new Zone("聚落六",-1927,148,280));
    private record Reading(ServerPlayer player, Zone zone, long revision, long end) {}
    private static final Map<UUID,Reading> active = new HashMap<>();
    private static List<Zone> zones = List.of();
    static WorldLedger book;
    private static MinecraftServer server;
    private static long ticks;
    private static final String COOLDOWN = "greytradeCombatUntil";

    static void start(MinecraftServer owner, WorldLedger ledger) throws IOException {
        var config = owner.getWorldPath(LevelResource.ROOT).resolve("greytrade-mode.txt");
        var level = owner.overworld();
        String mode = Files.exists(config) ? Files.readString(config).strip() : "auto";
        boolean mapped = switch (mode) {
            case "auto" -> level.getSharedSpawnPos().equals(new BlockPos(209,73,79));
            case "r2000" -> true;
            case "direct" -> false;
            default -> throw new IOException("未知交货模式");
        };
        zones = mapped ? MAP.stream().filter(z -> level.isInWorldBounds(new BlockPos(z.x,z.y,z.z))
                && level.getWorldBorder().isWithinBounds(new BlockPos(z.x,z.y,z.z))).toList() : List.of();
        LogUtils.getLogger().info("归航贸易交货模式 {}", modeText());
        book = ledger;
        server = owner;
    }

    private static String modeText() { return zones.isEmpty() ? "直接结算（主世界 /cargo deliver）" : "交货区 " + zones.size() + " 处"; }

    static void stop() {
        DropService.clear();
        Channel.clear();
        active.clear();
        server = null;
        book = null;
        zones = List.of();
        ticks = 0;
    }

    static void listen() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ServerTickEvent.Post e) -> {
            if (e.getServer() != server) return;
            ticks++;
            DropService.tick(server);
            for (var reading : List.copyOf(active.values())) advance(reading);
        });
        bus.addListener((PlayerEvent.Clone e) -> {
            if (e.getEntity() instanceof ServerPlayer p && e.getOriginal() instanceof ServerPlayer old) {
                DropService.remove(old);
                cancel(old);
                p.getPersistentData().putLong(COOLDOWN, old.getPersistentData().getLong(COOLDOWN));
            }
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) { DropService.remove(p); cancel(p); }
        });
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) { DropService.remove(p); cancel(p); }
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && online(p)) { Checkout.recover(book,p); tell(p, modeText()); }
        });
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && online(p)) show(p);
        });
        bus.addListener((LivingDamageEvent.Post e) -> {
            if (e.getNewDamage() <= 0) return;
            var source = e.getSource().getEntity();
            if (e.getEntity() instanceof ServerPlayer p && online(p)) {
                cancel(p);
                if (source instanceof LivingEntity) combat(p);
            }
            if (source instanceof ServerPlayer p && online(p)) combat(p);
        });
    }

    private static void combat(ServerPlayer p) {
        cancel(p);
        p.getPersistentData().putLong(COOLDOWN, server.overworld().getGameTime()+300);
    }

    static long cooldown(ServerPlayer p) {
        return Math.max(0, p.getPersistentData().getLong(COOLDOWN)-server.overworld().getGameTime());
    }

    static boolean online(ServerPlayer p) {
        return server != null && p.getServer()==server && server.isSameThread() && !(p instanceof FakePlayer)
                && server.getPlayerList().getPlayer(p.getUUID())==p;
    }

    static void tell(ServerPlayer p, String msg) { p.sendSystemMessage(Component.literal(msg)); }
    static String label(Find f) { return f.id().substring(f.id().lastIndexOf('/')+1)+" "+f.color()+" "+f.credits()+" G"; }

    private static void deliveryNotice(ServerPlayer p,String text) {
        if (!p.connection.isAcceptingMessages()) return;
        try {
            tell(p,text);
            Channel.delivery(p,text);
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("交货通知未送达，请以账本为准",e);
        }
    }

    private static void cancel(ServerPlayer p) {
        var r = active.get(p.getUUID());
        if (r != null && r.player==p && active.remove(p.getUUID(),r)) deliveryNotice(p,"交货中断，货物保留");
    }

    public static void death(ServerPlayer p) {
        if (!online(p) || !p.isDeadOrDying()) return;
        cancel(p);
        var id = p.getUUID();
        var state = book.state(id);
        if (!state.pouch().pending().isEmpty() || book.pending().values().stream().anyMatch(r ->
                r.order().player().equals(id) && r.trip()==state.trip()))
            finish(p,state.account().revision(),Outcome.DIED);
    }

    private static int finish(ServerPlayer p, long rev, Outcome outcome) {
        boolean deliver = outcome == Outcome.EXTRACTED;
        Receipt r;
        try {
            r = book.submit(new Order(p.getUUID(), UUID.randomUUID(),rev,deliver ? new Deliver() : new Finish(outcome)));
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().error("行程结算失败",ex);
            if (deliver) deliveryNotice(p,"交货未确认，请核对账本与余额");
            else tell(p,"结算失败，请核对账本");
            return 0;
        }
        if (deliver) {
            var gain = r.after().memory().minus(r.before().memory());
            var text = "交货完成 · +"+(r.after().credits()-r.before().credits())+" G";
            if (gain.purple()>0) text += " · 紫色记忆 +"+gain.purple();
            if (gain.gold()>0) text += " · 金色记忆 +"+gain.gold();
            if (gain.red()>0) text += " · 红色记忆 +"+gain.red();
            deliveryNotice(p,text);
        } else tell(p,"行程 "+r.trip()+" 已结束，货物全价可回收 · /cargo");
        return 1;
    }

    private static Zone nearest(ServerPlayer p) {
        return zones.stream().min(Comparator.comparingDouble(z -> z.distance(p))).orElse(null);
    }

    static boolean trading(ServerPlayer p) {
        return online(p) && p.isAlive() && p.connection.isAcceptingMessages() && cooldown(p)==0
                && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL && p.containerMenu==p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty();
    }

    private static boolean ready(ServerPlayer p) {
        return online(p) && p.connection.isAcceptingMessages() && p.isAlive() && p.serverLevel()==server.overworld()
                && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL && cooldown(p)==0;
    }

    static String route(ServerPlayer p) {
        var z = nearest(p);
        return (z==null ? modeText() : "主世界 "+z.name+" ("+z.x+", "+z.y+", "+z.z+") 距 "+Math.round(z.distance(p))+" 格 · 停留 5 秒")
                +" · 冷却 "+(cooldown(p)+19)/20+" 秒";
    }

    static int deliver(ServerPlayer p) {
        var result = requestDelivery(p);
        if (result.type().equals("result")) return 1;
        tell(p,result.text());
        return 0;
    }

    static Counter.Page requestDelivery(ServerPlayer p) {
        if (!ready(p)) return Counter.Page.note("error","请在主世界生存模式下脱战 15 秒后再交货。");
        var state=book.state(p.getUUID());
        if (state.pouch().pending().isEmpty()) return Counter.Page.note("error","本趟没有可交的货物。");
        var z = nearest(p);
        long rev = state.account().revision();
        if (z==null) {
            if (finish(p,rev,Outcome.EXTRACTED)!=1) return Counter.Page.note("error","交货未确认，请核对账本与余额。");
            return Counter.Page.note("result","已受理交货，收益已入账。");
        }
        if (!z.contains(p)) return Counter.Page.note("error","请前往交货区。"+route(p));
        if (active.putIfAbsent(p.getUUID(),new Reading(p,z,rev,ticks+100))!=null)
            return Counter.Page.note("error","正在交货，请留在交货区。");
        tell(p,"交货中，请停留 5 秒");
        return Counter.Page.note("result","已受理交货，请在交货区停留 5 秒，完成后自动入账。");
    }

    private static void advance(Reading r) {
        var p = r.player;
        if (active.get(p.getUUID())!=r) return;
        if (!ready(p) || !r.zone.contains(p) || book.state(p.getUUID()).account().revision()!=r.revision) {
            cancel(p);
            return;
        }
        long left = r.end-ticks;
        if (left>0) {
            if (left%20==0) p.displayClientMessage(Component.literal("交货剩余 "+left/20+" 秒"),true);
        } else if (active.remove(p.getUUID(),r)) finish(p,r.revision,Outcome.EXTRACTED);
    }

    static String wallet(TradeRules.Account a) {
        var m = a.memory();
        return a.credits()+" G · 紫 "+m.purple()+" 金 "+m.gold()+" 红 "+m.red();
    }

    private static int show(ServerPlayer p) {
        var s = book.state(p.getUUID());
        var a = s.account();
        tell(p,"行程 "+s.trip()+" · 修订 "+a.revision()+" · "+wallet(a)+" · "+modeText());
        var z = nearest(p);
        if (z!=null) tell(p,"主世界 "+z.name+" ("+z.x+", "+z.y+", "+z.z+") 水平距离 "+Math.round(z.distance(p))+" 格");
        tell(p,"战斗冷却 "+(cooldown(p)+19)/20+" 秒 · /cargo deliver 交货");
        s.pouch().pending().forEach((f,n)->tell(p,"待撤 "+label(f)+" × "+n));
        s.pouch().settled().forEach((f,n)->tell(p,"可回收 "+label(f)+" × "+n));
        tell(p,"回收确认 /cargo sell "+a.revision()+" <货名或 all> · 图鉴 /cargo album");
        return 1;
    }

    static int sell(ServerPlayer p, long rev, String key, BundledCatalog catalog) {
        if (!online(p) || !p.connection.isAcceptingMessages() || !p.isAlive() || p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL) return 0;
        var one = catalog.loot().items().stream().filter(f->f.id().equals("greytrade:find/"+key)).findFirst();
        if (one.isEmpty() && !key.equals("all")) { tell(p,"未知货物"); return 0; }
        var id = p.getUUID();
        var request = UUID.nameUUIDFromBytes(("sell/"+id+"/"+rev+"/"+key).getBytes(StandardCharsets.UTF_8));
        var order = new Order(id,request,rev,new Sell(one));
        var old = book.receipt(new Ticket(id,request));
        var state = book.state(id);
        var goods = state.pouch().settled();
        if (old==null && cooldown(p)>0) { tell(p,"战斗中不能回收"); return 0; }
        if (old==null && (rev!=state.account().revision() || goods.isEmpty() || one.isPresent() && !goods.containsKey(one.get()))) {
            tell(p,"货单已变更或无可回收货物，请查看 /cargo");
            return 0;
        }
        try {
            var r = book.submit(order);
            tell(p,(old==null?"格雷回收":"历史回执")+" #"+rev+" "+key+" · +"+(r.after().credits()-r.before().credits())
                    +" G · 当时余额 "+wallet(r.after()));
            return 1;
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().error("格雷回收失败",ex);
            tell(p,"回收失败，请核对账本");
            return 0;
        }
    }

    static void register(RegisterCommandsEvent event, BundledCatalog catalog) {
        var cmd = Commands.literal("cargo").requires(src -> src.getEntity() instanceof ServerPlayer p && online(p));
        cmd.executes(c -> show(c.getSource().getPlayerOrException()));
        cmd.then(Commands.literal("pickup").then(Commands.argument("ticket",StringArgumentType.word()).executes(c -> {
            var p=c.getSource().getPlayerOrException();
            if (book==null) return 0;
            var result=DropService.handle(p,new String[]{"collect",StringArgumentType.getString(c,"ticket")});
            if (!result.type().equals("crate")) tell(p,result.text());
            return result.type().equals("error")?0:1;
        })));
        cmd.then(Commands.literal("deliver").executes(c -> deliver(c.getSource().getPlayerOrException())));
        cmd.then(Commands.literal("album").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            var found = book.state(p.getUUID()).pouch().discovered();
            tell(p,"图鉴 "+found.size()+"/36");
            for (var f : catalog.loot().items()) if (found.contains(f.id())) tell(p,label(f));
            return 1;
        }));
        String groups = "北方兵器 /cargo north pistol、shotgun、smg、sniper、rifle、mg、rpg、ammo 或 extra";
        var north = Commands.literal("north").executes(c -> {
            tell(c.getSource().getPlayerOrException(),groups);
            return 1;
        });
        for (String group : List.of("pistol","shotgun","smg","sniper","rifle","mg","rpg","ammo","extra")) {
            north.then(Commands.literal(group).executes(c -> {
                var p = c.getSource().getPlayerOrException();
                var a = book.state(p.getUUID()).account();
                tell(p,"/cargo trade "+a.revision()+" "+book.prices.version()+" 商品ID 批数 · "+a.credits()+" G");
                if (!group.equals("ammo") && !group.equals("extra"))
                    tell(p,"命令使用纯 G 购买。枪弹和配件进入空投箱，起装含一批弹药。");
                new TreeMap<>(book.prices.data().quotes()).forEach((id,q)->{
                    if (q.kind()==BundledCatalog.Kind.EXTRA && group.equals("extra")) {
                        tell(p,id+" · 使用条件待核，暂停供应");
                        return;
                    }
                    if (!Market.NORTH.containsKey(id) ||
                            !(q.level()==null ? group.equals("ammo") : q.level().type().name().equalsIgnoreCase(group))) return;
                    String status;
                    try { Checkout.product(p,id); status = ""; }
                    catch (IllegalArgumentException ex) { status = " · 暂停供应"; }
                    if (q.level()==null) {
                        var tiers = new EnumMap<TradeRules.Weapon,Integer>(TradeRules.Weapon.class);
                        for (var gun : Market.NORTH.values()) if (gun.ammo().equals(id))
                            tiers.merge(gun.level().type(),gun.level().tier(),Math::max);
                        tell(p,id+" ×"+q.count()+" · "+q.price()+" G · 任一 "+tiers+status);
                    } else {
                        if (Set.of("tacz:ai_awp","tacz:m107","tacz:m95","tacz:m700","tacz:lonetrail",
                                "tacz:hk416d","tacz:m4a1","tacz:rpk","tacz:sks_tactical").contains(id))
                            status += " · 不含原配方附赠的镜或枪托";
                        var ammo = book.prices.data().quotes().get(q.ammo());
                        tell(p,id+" T"+q.level().tier()+" · 裸枪 "+q.price()+" G · 起装 kit:"+id.replace(':','/')
                                +" 含 "+q.ammo()+" ×"+ammo.count()+" · "+(q.price()+ammo.price())+" G"+status);
                    }
                });
                return 1;
            }));
        }
        cmd.then(north);
        var tech = Commands.literal("tech").executes(c -> {
            tell(c.getSource().getPlayerOrException(),"泰克 · /cargo tech scope 瞄具、muzzle 枪口、grip 握把、stock 枪托、laser 激光、extended_mag 弹匣");
            return 1;
        });
        for (var slot : Market.Slot.values()) {
            tech.then(Commands.literal(slot.name().toLowerCase(Locale.ROOT)).executes(c -> {
                var p = c.getSource().getPlayerOrException();
                var a = book.state(p.getUUID()).account();
                tell(p,"/cargo trade "+a.revision()+" "+book.prices.version()+" 配件ID 件数 · "+a.credits()
                        +" G · 紫 "+a.memory().purple()+" 金 "+a.memory().gold()+" 红 "+a.memory().red());
                Market.TECH.forEach((id,part)->{
                    if (part.slot()!=slot) return;
                    var q = book.prices.data().attachments().get(id);
                    String status = switch (part.status()) {
                        case OPEN -> "";
                        case SPECIAL -> " · 无适配枪械，暂停供应";
                        case HIDDEN -> " · 隐藏件，暂停供应";
                        case EXPLOSIVE -> " · 爆炸影响待核，暂停供应";
                    };
                    if (status.isEmpty()) {
                        try { Checkout.product(p,id); }
                        catch (IllegalArgumentException ex) { status = " · 枪包异常，暂停供应"; }
                    }
                    tell(p,slot.label+" "+id+" T"+q.tier()+" · "+q.credits()+" G"
                            +List.of(" + 红 1"," + 金 1"," + 紫 1","").get(q.tier())+status);
                });
                return 1;
            }));
        }
        cmd.then(tech);
        cmd.then(Commands.literal("shop").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            var a = book.state(p.getUUID()).account();
            tell(p,"/cargo trade "+a.revision()+" "+book.prices.version()+" 商品ID 批数 或 枪种 档位 · "+a.credits()+" G · 许可 "+a.permits()+" · "+a.tiers());
            tell(p,groups);
            new TreeMap<>(book.prices.data().quotes()).forEach((key,q)->{
                if (q.kind()==BundledCatalog.Kind.GOODS) tell(p,key+" ×"+q.count()+" · "+q.price()+" G"
                        +(Checkout.available(key) ? "" : " · 未注册，暂停供应"));
            });
            for (var w : TradeRules.Weapon.values()) {
                int next = a.tier(w)==0 ? 3 : a.tier(w)-1;
                if (next==0) continue;
                var cost = book.shop.costs().get(new TradeRules.Level(w,next));
                tell(p,"member:"+w.name().toLowerCase(Locale.ROOT)+" "+next+" · 铁 "+cost.iron()+" 钻 "+cost.diamond()+" 许可 1");
            }
            return 1;
        }));
        cmd.then(Commands.literal("trade").then(Commands.argument("revision",LongArgumentType.longArg(0))
                .then(Commands.argument("price",LongArgumentType.longArg(0))
                .then(Commands.argument("key",net.minecraft.commands.arguments.ResourceLocationArgument.id())
                .then(Commands.argument("quantity",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,64))
                .executes(c -> {
                    var key = net.minecraft.commands.arguments.ResourceLocationArgument.getId(c,"key");
                    String item = key.getNamespace().equals("member") ? key.getPath().toUpperCase(Locale.ROOT) : key.toString();
                    return Checkout.submit(book,c.getSource().getPlayerOrException(),LongArgumentType.getLong(c,"revision"),
                            new Market.Intent(LongArgumentType.getLong(c,"price"),item,
                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"quantity")));
                }))))));
        cmd.then(Commands.literal("sell").then(Commands.argument("revision",LongArgumentType.longArg(0))
                .then(Commands.argument("item",StringArgumentType.word()).executes(c ->
                        sell(c.getSource().getPlayerOrException(),LongArgumentType.getLong(c,"revision"),
                                StringArgumentType.getString(c,"item"),catalog)))));
        event.getDispatcher().register(cmd);
    }
}
