package greytrade;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static greytrade.FindRules.*;

public final class Trips {
    static WorldLedger book;
    private static MinecraftServer server;
    private static final String COOLDOWN = "greytradeCombatUntil";

    static void start(MinecraftServer owner, WorldLedger ledger) {
        LogUtils.getLogger().info("归航贸易实物搜获已启用，脱战后随地回收");
        book = ledger;
        server = owner;
    }

    static void stop() {
        Checkout.clear();
        DropService.clear();
        Channel.clear();
        server = null;
        book = null;
    }

    private static void refill(ServerPlayer p) {
        var pouch = book.state(p.getUUID()).pouch();
        if (pouch.pending().isEmpty() && pouch.settled().isEmpty()) return;
        int count = Checkout.grant(book,p);
        if (count>0) tell(p,"已补发 "+count+" 件搜获物到背包");
    }

    static void listen() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ServerTickEvent.Post e) -> {
            if (e.getServer() != server) return;
            Openings.tick();
            DropService.tick(server);
            if (server.getTickCount()%20==0) {
                for (var p : server.getPlayerList().getPlayers())
                    if (p.containerMenu==p.inventoryMenu && online(p)) refill(p);
            }
        });
        bus.addListener((PlayerContainerEvent.Close e) -> {
            if (e.getEntity() instanceof ServerPlayer p && online(p)) Openings.close(p, e.getContainer());
        });
        bus.addListener((PlayerEvent.Clone e) -> {
            if (e.getEntity() instanceof ServerPlayer p && e.getOriginal() instanceof ServerPlayer old) {
                Openings.detach(old);
                DropService.remove(old);
                p.getPersistentData().putLong(COOLDOWN, old.getPersistentData().getLong(COOLDOWN));
            }
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                Openings.detach(p);
                Checkout.forget(p.getUUID());
                DropService.remove(p);
            }
        });
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                Openings.detach(p);
                DropService.remove(p);
                if (online(p)) refill(p);
            }
        });
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && online(p)) {
                Openings.detach(p);
                refill(p);
            }
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && online(p)) {
                Checkout.forget(p.getUUID());
                Openings.detach(p);
                Checkout.recover(book,p);
                refill(p);
                if (waiting(p)>0 && !Checkout.grantBlocked(book,p.getUUID()))
                    tell(p,"还有 "+waiting(p)+" 件搜获物待入包，腾出背包空间后自动补发。");
            }
        });
        bus.addListener((LivingDamageEvent.Post e) -> {
            if (e.getNewDamage() <= 0) return;
            var source = e.getSource().getEntity();
            if (source instanceof LivingEntity && e.getEntity() instanceof ServerPlayer p && online(p)) combat(p);
            if (source instanceof ServerPlayer p && online(p)) combat(p);
        });
    }

    private static void combat(ServerPlayer p) {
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

    static boolean survival(ServerPlayer p) {
        return online(p) && p.isAlive() && p.connection.isAcceptingMessages()
                && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL;
    }

    static boolean trading(ServerPlayer p) {
        return survival(p) && cooldown(p)==0 && p.containerMenu==p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty();
    }

    private static long waiting(ServerPlayer p) {
        return book.state(p.getUUID()).pouch().waiting().values().stream().mapToLong(Long::longValue).sum();
    }

    static String route(ServerPlayer p) {
        return "随地回收 · 冷却 "+(cooldown(p)+19)/20+" 秒 · 待入包 "+waiting(p)+" 件";
    }

    static int deliver(ServerPlayer p) {
        return Checkout.salvage(book,p,book.state(p.getUUID()).account().revision(),"all");
    }

    static String wallet(TradeRules.Account a) {
        var m = a.memory();
        return a.credits()+" G · 紫 "+m.purple()+" 金 "+m.gold()+" 红 "+m.red();
    }

    private static int show(ServerPlayer p) {
        var s = book.state(p.getUUID());
        var a = s.account();
        tell(p,"修订 "+a.revision()+" · "+wallet(a)+" · "+route(p));
        Checkout.carried(p.getInventory().items).forEach((f,n)->tell(p,"背包 "+label(f)+" × "+n));
        s.pouch().waiting().forEach((f,n)->tell(p,"待入包 "+label(f)+" × "+n));
        tell(p,"整包回收 /cargo deliver · 指定回收 /cargo sell "+a.revision()+" <货名或 all> · 图鉴 /cargo album");
        return 1;
    }

    static int sell(ServerPlayer p, long rev, String key, BundledCatalog catalog) {
        if (!key.equals("all") && catalog.loot().items().stream().noneMatch(f->f.id().equals("greytrade:find/"+key))) {
            tell(p,"未知货物");
            return 0;
        }
        return Checkout.salvage(book,p,rev,key);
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
