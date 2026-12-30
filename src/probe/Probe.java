package probe;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@Mod("openingprobe")
public class Probe {
    public Probe() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            try { run(event.getServer()); }
            catch (Exception e) { e.printStackTrace(); }
        });
    }

    private static final List<Integer> redListeners=new ArrayList<>();
    private static final Map<Class<?>,Integer> flightPackets=new HashMap<>();
    private static final Map<Integer,Set<Integer>> displays=new HashMap<>();
    // 箱体第一件是桶身，位置 Y 即箱底。只读取发给买家的实体包，避免从账本反推画面。
    private static int barrel=-1;
    private static double barrelY=Double.NaN;
    private static void record(int id,net.minecraft.network.protocol.Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle) {
            for (var sub:bundle.subPackets()) record(id,sub);
            return;
        }
        if (id==3) flightPackets.merge(packet.getClass(),1,Integer::sum);
        var seen=displays.computeIfAbsent(id,k->new HashSet<>());
        if (packet instanceof ClientboundAddEntityPacket add && add.getType()==net.minecraft.world.entity.EntityType.BLOCK_DISPLAY) {
            seen.add(add.getId());
            if (id==3 && barrel<0) {
                barrel=add.getId();
                barrelY=add.getY();
            }
        }
        if (id==3 && packet instanceof ClientboundTeleportEntityPacket move && move.getId()==barrel)
            barrelY=move.getY();
        if (packet instanceof ClientboundRemoveEntitiesPacket remove)
            for (int key:remove.getEntityIds().toIntArray()) seen.remove(key);
    }

    @SuppressWarnings("unchecked")
    static ServerPlayer player(MinecraftServer server, int id) throws Exception {
        var profile = new GameProfile(new UUID(id==7 ? 0 : 9876, id==7 ? 1 : id), "Probe" + id);
        var p = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
        var protection = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
        protection.setAccessible(true);
        protection.setInt(p,0);
        var network = new Connection(PacketFlow.SERVERBOUND);
        p.connection = new ServerGamePacketListenerImpl(server, network, p, CommonListenerCookie.createInitial(profile, false)) {
            @Override public boolean isAcceptingMessages() { return true; }
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {
                if ("flight".equals(System.getProperty("northern"))) record(id,packet);
                if (packet instanceof ClientboundSoundPacket sound
                        && sound.getSound().value().getLocation().toString().equals("greytrade:reveal_red")) {
                    if (sound.getSource()!=net.minecraft.sounds.SoundSource.PLAYERS)
                        throw new AssertionError("红色搜获未使用玩家音量通道");
                    redListeners.add(id);
                }
            }
        };
        var field = PlayerList.class.getDeclaredField("playersByUUID");
        field.setAccessible(true);
        ((Map<UUID, ServerPlayer>)field.get(server.getPlayerList())).put(p.getUUID(), p);
        return p;
    }

    static void place(ServerLevel level, BlockPos pos, String type, String table) {
        level.removeBlock(pos, false);
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("lootr:lootr_" + type));
        level.setBlock(pos, block.defaultBlockState(), 2);
        var be = (RandomizableContainerBlockEntity)level.getBlockEntity(pos);
        be.setLootTable(ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(table)), 12345L);
    }

    static ChestMenu open(ServerPlayer p, BlockPos pos) {
        p.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        p.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 1));
        if (!(p.containerMenu instanceof ChestMenu menu)) throw new IllegalStateException("no menu " + pos);
        var c = menu.getContainer();
        var slots = new ArrayList<String>();
        for (int i = 0; i < c.getContainerSize(); ++i)
            slots.add(c.getItem(i).isEmpty() ? "-" : c.getItem(i).save(p.registryAccess()).toString());
        System.out.println("PROBE " + pos + " " + p.getScoreboardName() + " " + slots);
        return menu;
    }

    static void click(ServerPlayer p, BlockPos pos) {
        open(p,pos);
        p.closeContainer();
    }

    static void cmd(ServerPlayer p, String suffix, int expected) throws Exception {
        int n = p.getServer().getCommands().getDispatcher().execute("cargo"+suffix,p.createCommandSourceStack());
        if (n!=expected) throw new IllegalStateException(suffix+" returned "+n);
    }

    static void ticks(MinecraftServer server, int count) {
        for (int i=0;i<count;i++) NeoForge.EVENT_BUS.post(new ServerTickEvent.Post(()->true,server));
    }

    static String trade(int revision) {
        return " trade "+revision+" "+System.getProperty("supplyVersion")+" ";
    }

    private record Reply(String type, String title, String text, List<?> labels, String token, int pages) {}

    /** 每个合成玩家单独握手，调用与服务端消息处理器相同的入口。 */
    private static final class Wire {
        private final ServerPlayer player;
        private final Object session;
        private final Method handle, kind, title, text, labels, token, pages;

        Wire(ServerPlayer p, String query) throws Exception {
            player=p;
            var type=Class.forName("greytrade.Counter");
            var ctor=type.getDeclaredConstructor();
            ctor.setAccessible(true);
            session=ctor.newInstance();
            handle=Class.forName("greytrade.Channel").getDeclaredMethod("handle",type,ServerPlayer.class,String.class,long.class);
            var page=Class.forName("greytrade.Counter$Page");
            kind=page.getDeclaredMethod("type");
            title=page.getDeclaredMethod("title");
            text=page.getDeclaredMethod("text");
            labels=page.getDeclaredMethod("labels");
            token=page.getDeclaredMethod("token");
            pages=page.getDeclaredMethod("pages");
            for (var method:List.of(handle,kind,title,text,labels,token,pages)) method.setAccessible(true);
            send(query,"error");
            send("confirm|fake","error");
            send("hello|8|3","error");
            send("hello|8|4","error");
            send("hello|9","error");
            send("hello|10","error");
            send("hello|11","error");
            var hello=send("hello|12","hello");
            if (!hello.title().equals(System.getProperty("supplyVersion"))
                    || !hello.text().equals(java.nio.file.Files.readString(java.nio.file.Path.of("supply.tsv"))))
                throw new AssertionError("价格表同步内容或版本不一致");
            send("hello|12","error");
        }

        Reply send(String body,String expected) throws Exception {
            var page=handle.invoke(null,session,player,body,100L+player.level().getGameTime()*50);
            var reply=new Reply((String)kind.invoke(page),(String)title.invoke(page),(String)text.invoke(page),
                    (List<?>)labels.invoke(page),(String)token.invoke(page),(int)pages.invoke(page));
            if (!expected.equals(reply.type())) throw new AssertionError(body+" → "+reply);
            return reply;
        }

        String crate(String status,String expected) throws Exception {
            var page=send("crate","crate");
            if (!status.equals(page.title()) || !expected.equals(page.text())
                    || (!expected.isEmpty() && page.token().isBlank())) throw new AssertionError(page);
            return page.token();
        }
    }

    static void interfaceOrder(ServerPlayer p, String query) throws Exception {
        var w=new Wire(p,query);
        if (System.getProperty("oldVersion")!=null) {
            var guns=w.send("page|枪械|0|5|0|tacz:ak47","page").labels();
            if (guns.size()!=1 || !guns.getFirst().toString().endsWith(" · 320 G"))
                throw new AssertionError("铁价变化未传递到 AKM "+guns);
        }
        w.send(query,"page");
        boolean mixed=query.startsWith("page|枪械|");
        if (mixed) {
            var denied=w.send("view|0|material","info");
            if (!denied.text().contains("材料不足")) throw new AssertionError(denied);
        }
        var view=w.send(mixed?"view|0|mixed":"view|0","view");
        if (mixed && (!view.text().contains("配送 空投箱") || !view.text().contains("扣除 {minecraft:iron_ingot=8}")
                || !view.text().startsWith("变动 -28 G"))) throw new AssertionError(view);
        String submit="confirm|"+view.token();
        w.send(submit+"|64|0","error");
        w.send("confirm|fake","error");
        var paid=w.send(submit,"result");
        String actual=paid.text();
        var expected=view.text().split("\\n");
        if (!actual.contains(expected[0]) || !actual.contains(expected[1]) ||
                !actual.endsWith(expected[1].substring(3,expected[1].lastIndexOf(" 证 "))) ||
                !paid.equals(w.send(submit,"result"))) throw new AssertionError(actual);
        w.send("view|0","error");
        System.out.println("INTERFACE_OK "+actual);
    }

    static void checkCrate(ServerPlayer p, String contents) throws Exception {
        new Wire(p,"crate").crate("待投放",contents);
    }

    private static final String SELL_PAGE="page|回收|0|5|0|";

    private static String itemKey(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static void bag(ServerPlayer p,int expected) {
        int count=p.getInventory().items.stream().filter(s->itemKey(s).startsWith("greytrade:find/"))
                .mapToInt(ItemStack::getCount).sum();
        if (count!=expected) throw new AssertionError(p.getScoreboardName()+" 搜获物数量 "+count+"，预期 "+expected);
    }

    private static void login(ServerPlayer p) {
        p.getServer().getPlayerList().load(p);
        for (int i=0;i<2;i++) NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
    }

    private static int grant(ServerPlayer p) throws Exception {
        var book=Class.forName("greytrade.Trips").getDeclaredField("book");
        var grant=Class.forName("greytrade.Checkout").getDeclaredMethod("grant",book.getType(),ServerPlayer.class);
        book.setAccessible(true);
        grant.setAccessible(true);
        return (int)grant.invoke(null,book.get(null),p);
    }

    private static void paid(ServerPlayer p,int revision) throws Exception {
        bag(p,0);
        cmd(p," deliver",0);
        cmd(p," sell "+revision+" spindle",0);
        cmd(p," sell "+revision+" all",0);
        var wire=new Wire(p,SELL_PAGE);
        var page=wire.send(SELL_PAGE,"page");
        if (!page.title().endsWith("可收 0 G") || page.labels().size()!=1
                || !page.labels().getFirst().toString().endsWith(" · 0 件"))
            throw new AssertionError("回收后仍有可收货物 "+page);
        wire.send("view|0","info");
        wire.send("deliver","error");
        cmd(p," album",1);
        if (grant(p)!=0) throw new AssertionError("回收后重复发放");
    }

    // 合成连接只在 UUID 索引里。广播及按在线列表轮询的测试临时加入，结束后移除。
    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> onlinePlayers(MinecraftServer server) throws Exception {
        var field=PlayerList.class.getDeclaredField("players");
        field.setAccessible(true);
        return (List<ServerPlayer>)field.get(server.getPlayerList());
    }

    private static void proximity(ServerPlayer owner,BlockPos pos) throws Exception {
        var server=owner.getServer();
        var near=player(server,9);
        var far=player(server,10);
        var other=player(server,11);
        near.setPos(pos.getCenter().add(15.5,0,0));
        far.setPos(pos.getCenter().add(16.5,0,0));
        other.setServerLevel(Objects.requireNonNull(server.getLevel(Level.NETHER)));
        other.setPos(pos.getCenter());
        var group=List.of(owner,near,far,other);
        var listeners=onlinePlayers(server);
        var find=Class.forName("greytrade.FindRules$Find");
        var constructor=find.getConstructor(String.class,String.class,int.class,String.class);
        var broadcast=Class.forName("greytrade.Channel").getDeclaredMethod("broadcastRed",ServerPlayer.class,BlockPos.class,find);
        broadcast.setAccessible(true);
        listeners.addAll(group);
        try {
            for (String row:java.nio.file.Files.readAllLines(java.nio.file.Path.of("finds.tsv"))) {
                if (row.startsWith("id\t")) continue;
                var entry=row.split("\t");
                redListeners.clear();
                broadcast.invoke(null,owner,pos,constructor.newInstance(entry[0],"0.4",Integer.parseInt(entry[1]),entry[2]));
                if (!redListeners.equals(entry[2].equals("红")?List.of(9):List.of()))
                    throw new AssertionError("红色搜获广播范围异常 "+entry[0]+" "+redListeners);
            }
        } finally { listeners.removeAll(group); }
        System.out.println("RED_RANGE_OK");
    }

    private static void search(MinecraftServer server,ServerPlayer p,BlockPos pos) throws Exception {
        var menu=open(p,pos);
        var log=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("greytrade/orders.tsv");
        var snapshot=java.nio.file.Files.readAllLines(log);
        var row=snapshot.getLast().split("\t");
        if (snapshot.size()!=2 || !row[3].equals("opened")) throw new AssertionError("首开未单独锁定结果");
        var item=row[row.length-3].split(",");
        int delay=switch(item[3]) {
            case "灰" -> 16; case "绿" -> 20; case "蓝" -> 25;
            case "紫" -> 32; case "金" -> 40; case "红" -> 48;
            default -> throw new AssertionError("未知品质");
        };
        var wire=new Wire(p,SELL_PAGE);
        // 图鉴搜索是子串匹配，例如 cipher 还会命中 cipher_radio。按图鉴目录取精确的一页。
        var entries=java.nio.file.Files.readAllLines(java.nio.file.Path.of("finds.tsv")).stream()
                .skip(1).map(line->line.split("\t")[0]).toList();
        String album="page|图鉴|"+entries.indexOf(item[0])+"|1|0|";
        // 搜寻期间实际拿起、放回原箱的一格，逐格对照仍以未安装模组的结果为准。
        int slot=0;
        while (slot<menu.getContainer().getContainerSize() && !menu.getSlot(slot).hasItem()) slot++;
        if (slot==menu.getContainer().getContainerSize()) throw new AssertionError("原箱取物样本为空");
        var original=menu.getSlot(slot).getItem().copy();
        menu.clicked(slot,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
        if (!ItemStack.matches(original,menu.getCarried())) throw new AssertionError("搜寻期间无法取物");
        menu.clicked(slot,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
        if (!menu.getCarried().isEmpty() || !ItemStack.matches(original,menu.getSlot(slot).getItem()))
            throw new AssertionError("搜寻期间原物未放回");
        ticks(server,delay-1);
        if (!snapshot.equals(java.nio.file.Files.readAllLines(log)) || grant(p)!=0
                || !wire.send(album,"page").labels().equals(List.of("未发现 · "+item[3]))
                || !wire.send(SELL_PAGE,"page").text().contains("待入包 0 件"))
            throw new AssertionError("揭晓前已可查到物品或提前发放");
        bag(p,0);
        ticks(server,1);
        bag(p,1);
        var known=wire.send(album,"page").labels();
        if (p.containerMenu!=menu || !itemKey(p.getInventory().items.getFirst()).equals(item[0])
                || known.size()!=1 || !known.getFirst().toString().startsWith(item[3]+" · "))
            throw new AssertionError("揭晓未按预记发放或图鉴未更新");
        p.closeContainer();
        ticks(server,49);
        bag(p,1);
        System.out.println("SEARCH_OK "+item[3]+" "+delay);
    }

    private static void fullBag(MinecraftServer server) throws Exception {
        var p=player(server,8);
        var slots=p.getInventory().items;
        for (int i=0;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
        var pos=new BlockPos(101,80,100);
        place(server.overworld(),pos,"chest","minecraft:chests/simple_dungeon");
        open(p,pos);
        ticks(server,48);
        if (!new Wire(p,SELL_PAGE).send(SELL_PAGE,"page").text().contains("待入包 1 件"))
            throw new AssertionError("满包搜获未保留");
        p.closeContainer();
        click(p,pos);
        if (grant(p)!=0 || slots.stream().anyMatch(s->!s.is(Items.STONE) || s.getCount()!=64))
            throw new AssertionError("满包覆盖物品");
        cmd(p," deliver",0);
        slots.set(35,ItemStack.EMPTY);
        var online=onlinePlayers(server);
        online.add(p);
        try {
            p.inventoryMenu.setCarried(new ItemStack(Items.STONE));
            ticks(server,1);
            bag(p,0);
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
            ticks(server,2);
        } finally { online.remove(p); }
        if (!itemKey(slots.get(35)).startsWith("greytrade:find/") || grant(p)!=0)
            throw new AssertionError("未按空位补发一次");
        p=player(server,8);
        login(p);
        bag(p,1);
        cmd(p," deliver",1);
        paid(p,6);
        for (int i=0;i<35;i++) if (!p.getInventory().items.get(i).is(Items.STONE)
                || p.getInventory().items.get(i).getCount()!=64) throw new AssertionError("回收误扣原物");
    }

    private static void savedCargo(MinecraftServer server,String mode) throws Exception {
        if (mode.equals("full")) fullBag(server);
        else {
            var p=player(server,7);
            login(p);
            grant(p);
            bag(p,3);
            var page=new Wire(p,SELL_PAGE).send(SELL_PAGE,"page");
            if (!page.title().endsWith("可收 1136 G") || page.labels().size()!=4) throw new AssertionError(page);
            if (mode.equals("colored")) {
                cmd(p," deliver",1);
                paid(p,10);
            } else {
                // 旧版已经撤离但未出售的三色货物，与新开箱实物可放在同一背包。
                var pos=new BlockPos(101,80,100);
                place(server.overworld(),pos,"chest","minecraft:chests/simple_dungeon");
                click(p,pos);
                bag(p,4);
                cmd(p," sell 13 spindle",1);
                cmd(p," sell 13 spindle",1);
                cmd(p," sell 13 all",0);
                bag(p,3);
                interfaceOrder(p,SELL_PAGE);
                paid(p,17);
            }
        }
        System.out.println(mode.toUpperCase(Locale.ROOT)+"_OK PROBE_DONE");
    }

    private static void travel(MinecraftServer server,ServerPlayer a) throws Exception {
        var level=server.overworld();
        bag(a,8);
        cmd(a,"",1);
        var original=new Wire(a,SELL_PAGE).send(SELL_PAGE,"page").title();
        if (!original.endsWith("可收 "+System.getProperty("value")+" G")) throw new AssertionError(original);
        a.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.CREATIVE);
        cmd(a," deliver",0);
        a.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        a.containerMenu=ChestMenu.threeRows(1,a.getInventory());
        cmd(a," deliver",0);
        a.closeContainer();
        a.inventoryMenu.setCarried(new ItemStack(Items.STONE));
        cmd(a," deliver",0);
        a.inventoryMenu.setCarried(ItemStack.EMPTY);
        var mob = new net.minecraft.world.entity.monster.Zombie(level);
        if (!a.hurt(a.damageSources().mobAttack(mob),2)) throw new IllegalStateException("no damage");
        var clone=player(server,1);
        clone.getInventory().replaceWith(a.getInventory());
        NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(clone,a,true));
        a=clone;
        a.setPos(5123,100,-3432);
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+299);
        cmd(a," deliver",0);
        if (!mob.hurt(a.damageSources().playerAttack(a),2)) throw new IllegalStateException("no attack");
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+299);
        cmd(a," deliver",0);
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+1);
        if (!new Wire(a,SELL_PAGE).send(SELL_PAGE,"page").title().equals(original))
            throw new AssertionError("拒绝回收后钱包或背包变化");
        // 旧版 r2000 配置不能再强制等待或限制地点。回收后不推进游戏刻即检查余额和物品。
        cmd(a," deliver",1);
        paid(a,34);
        System.out.println("TRAVEL_OK");
    }

    private static void transfer(MinecraftServer server,ServerPlayer b) throws Exception {
        bag(b,1);
        var wire=new Wire(b,SELL_PAGE);
        wire.send(SELL_PAGE,"page");
        var token=wire.send("view|1","view").token();
        var storage=new net.minecraft.world.SimpleContainer(1);
        storage.setItem(0,b.getInventory().removeItemNoUpdate(0));
        wire.send("confirm|"+token,"error");
        cmd(b," deliver",0);
        if (grant(b)!=0) throw new AssertionError("存放到容器后重复发放");
        var guest=player(server,5);
        guest.setServerLevel(Objects.requireNonNull(server.getLevel(Level.NETHER)));
        if (guest.serverLevel().dimension()!=Level.NETHER) throw new AssertionError("未切至下界");
        var gift=storage.removeItemNoUpdate(0);
        gift.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("礼物"));
        guest.getInventory().offhand.set(0,gift);
        cmd(guest," deliver",0);
        guest.getInventory().items.set(28,guest.getInventory().offhand.set(0,ItemStack.EMPTY));
        bag(guest,1);
        cmd(guest," deliver",1);
        paid(guest,2);
        paid(b,4);
        System.out.println("TRANSFER_OK");
    }

    private static void death(MinecraftServer server,ServerPlayer b) throws Exception {
        server.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(true,server);
        for (int i=0;i<2;i++) {
            bag(b,1);
            b.hurt(b.damageSources().genericKill(),Float.MAX_VALUE);
            if (b.isAlive()) throw new IllegalStateException("survived");
            var next=player(server,2);
            next.restoreFrom(b,false);
            b=next;
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(b,false));
            if (grant(b)!=0) throw new AssertionError("复活重复发放");
        }
        bag(b,1);
        interfaceOrder(b,SELL_PAGE);
        paid(b,6);
        System.out.println("DEATH_OK");
    }

    static void catalog(MinecraftServer server) throws Exception {
        var p = player(server,4);
        int rev = 34;
        var slots = p.getInventory().items;
        int goods = 0, upgrades = 0;
        for (String row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("supply.tsv"))) {
            var f = row.split("\t");
            if (!f[0].equals("GOODS") || f[1].startsWith("greytrade:")) continue;
            boolean vanilla = f[1].startsWith("minecraft:");
            cmd(p,trade(rev)+f[1]+" 1",vanilla ? 1 : 0);
            if (vanilla) {
                var stack = slots.get(0);
                if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(f[1])
                        || stack.getCount()!=Integer.parseInt(f[2])) throw new AssertionError(row);
                slots.set(0,ItemStack.EMPTY);
                rev+=2;
                goods++;
            }
        }
        for (String row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("membership.tsv"))) {
            var f = row.split("\t");
            if (f[0].equals("type")) continue;
            String key = "member:"+f[0]+" "+f[1];
            if (f[4].equals("0")) { cmd(p,trade(rev)+key,0); continue; }
            cmd(p,trade(rev)+"greytrade:northern_permit 1",1);
            rev++;
            int slot = 0;
            for (int n=Integer.parseInt(f[2]);n>0;n-=64)
                slots.set(slot++,new ItemStack(Items.IRON_INGOT,Math.min(n,64)));
            slots.set(slot,new ItemStack(Items.DIAMOND,Integer.parseInt(f[3])));
            cmd(p,trade(rev)+key,1);
            if (slots.stream().anyMatch(x->!x.isEmpty())) throw new AssertionError(row);
            rev+=2;
            upgrades++;
        }
        if (goods!=28 || upgrades!=20) throw new AssertionError("coverage");
        // 在玩家存档事件中改变预写阶段的槽位，随后破坏发货阶段的回读证据。
        var stage = new int[]{0};
        NeoForge.EVENT_BUS.addListener((PlayerEvent.SaveToFile event)->{
            if (event.getEntity()!=p) return;
            if (stage[0]==0) slots.set(0,new ItemStack(Items.STONE));
            if (stage[0]==2) p.getPersistentData().putString("greytradeDelivery","fault");
            stage[0]++;
        });
        cmd(p,trade(rev)+"minecraft:iron_ingot 1",0);
        if (stage[0]!=1 || !slots.get(0).is(Items.STONE)) throw new AssertionError("preflight");
        slots.set(0,ItemStack.EMPTY);
        cmd(p,trade(rev)+"minecraft:iron_ingot 1",0);
        if (stage[0]!=3 || !slots.get(0).isEmpty()) throw new AssertionError("rollback");
        cmd(p,trade(rev+2)+"greytrade:northern_permit 1",0);
        System.out.println("CATALOG_OK 28 goods, 19 unavailable, 20 upgrades");
    }

    static void market(MinecraftServer server) throws Exception {
        var p = player(server,3);
        var slots = p.getInventory().items;
        String mode = System.getProperty("market");
        if (mode.equals("reprice")) {
            server.getPlayerList().load(p);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            if (!slots.get(0).is(Items.IRON_INGOT) || slots.get(0).getCount()!=64)
                throw new AssertionError("调价前订单未保留");
            slots.set(1,ItemStack.EMPTY);
            String old=System.getProperty("oldVersion");
            cmd(p," trade 7 "+old+" minecraft:iron_ingot 1",1);
            cmd(p," trade 9 "+old+" minecraft:iron_ingot 1",0);
            if (!slots.get(1).isEmpty()) throw new AssertionError("旧价重发");
            interfaceOrder(p,"page|供货|0|5|0|minecraft:iron_ingot");
            if (!slots.get(1).is(Items.IRON_INGOT) || slots.get(1).getCount()!=8)
                throw new AssertionError("调价后交付错误");
            System.out.println("REPRICE_OK");
            return;
        }
        if (mode.equals("market")) {
            cmd(p,trade(4)+"kit:tacz/taurus943 1",0);
            catalog(server);
            cmd(p," shop",1);
            cmd(p," trade 4 3 greytrade:northern_permit 1",0);
            cmd(p," trade 4 4 greytrade:northern_permit 1",0);
            cmd(p,trade(4)+"create:shaft 1",0);
            interfaceOrder(p,"page|供货|0|5|0|northern_permit");
            cmd(p,trade(4)+"greytrade:northern_permit 1",1);
            cmd(p,trade(4)+"greytrade:northern_permit 1",1);
            slots.set(0,new ItemStack(Items.IRON_INGOT,64));
            slots.set(1,new ItemStack(Items.IRON_INGOT,32));
            p.getInventory().offhand.set(0,new ItemStack(Items.DIAMOND,3));
            cmd(p,trade(5)+"member:pistol 2",0);
            slots.set(2,new ItemStack(Items.DIAMOND,3));
            cmd(p,trade(5)+"member:pistol 1",0);
            cmd(p,trade(5)+"member:pistol 2",1);
            if (slots.stream().anyMatch(x->!x.isEmpty())) throw new AssertionError("materials");
            for (int i=0;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
            cmd(p,trade(7)+"minecraft:iron_ingot 1",0);
            slots.set(0,ItemStack.EMPTY);
            var change = Class.forName("greytrade.Checkout").getDeclaredMethod("change",List.class,ItemStack.class,long.class,boolean.class);
            change.setAccessible(true);
            var plan = new ArrayList<>(slots);
            change.invoke(null,plan,new ItemStack(Items.DIAMOND),1L,true);
            try {
                change.invoke(null,plan,new ItemStack(Items.IRON_INGOT),1L,true);
                throw new AssertionError("double space");
            } catch (java.lang.reflect.InvocationTargetException ex) {
                if (!(ex.getCause() instanceof IllegalArgumentException)) throw ex;
            }
            slots.set(0,new ItemStack(Items.IRON_INGOT,57));
            cmd(p,trade(7)+"minecraft:iron_ingot 1",0);
            slots.set(0,new ItemStack(Items.IRON_INGOT,56));
            p.getPersistentData().putLong("greytradeCombatUntil",server.overworld().getGameTime()+300);
            cmd(p,trade(7)+"minecraft:iron_ingot 1",0);
            p.getPersistentData().remove("greytradeCombatUntil");
            cmd(p,trade(7)+"minecraft:iron_ingot 1",1);
        } else {
            server.getPlayerList().load(p);
            if (mode.equals("conflict")) slots.set(0,ItemStack.EMPTY);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
        }
        cmd(p,trade(7)+"minecraft:iron_ingot 1",mode.equals("cancel")||mode.equals("conflict")?0:1);
        int expected = mode.equals("conflict") ? 0 : mode.equals("cancel") ? 56 : 64;
        if (slots.get(0).getCount()!=expected) throw new AssertionError("wrong delivery");
        checkCrate(p,"");
        System.out.println(mode.toUpperCase(Locale.ROOT)+"_OK");
    }

    private static void checkTargets(ServerLevel level,BlockPos pos,int expected) {
        var targets=level.getEntitiesOfClass(net.minecraft.world.entity.Interaction.class,new AABB(pos));
        if (targets.size()!=expected || targets.stream().anyMatch(net.minecraft.world.entity.Entity::shouldBeSaved))
            throw new AssertionError("空投交互区数量或持久化异常，预期 "+expected+" 个临时交互区，实际 "+targets);
        if (!level.getBlockState(pos).isAir()) throw new AssertionError("空投修改了地面");
    }

    private static void lowerFloor(ServerLevel level,BlockPos origin,int depth) {
        // 挖出平底坑，保留两名玩家换位、远离和放置视线遮挡所需的空间。
        for (int x=-3;x<=8;x++) for (int z=-3;z<=3;z++) {
            var column=origin.offset(x,0,z);
            level.setBlockAndUpdate(column.below(depth+1),Blocks.STONE.defaultBlockState());
            for (int n=1;n<=depth;n++)
                level.setBlockAndUpdate(column.below(n),Blocks.AIR.defaultBlockState());
        }
        if (!level.getBlockState(origin.below(depth+1)).is(Blocks.STONE))
            throw new AssertionError("试验坑底未铺石头");
    }

    private static final String CARGO = "tacz:22wmr=64\ntacz:taurus943=2";

    private static void flight(MinecraftServer server,ServerPlayer p,ItemStack named,
                               ItemStack ammo,ItemStack gun,boolean restart) throws Exception {
        server.getPlayerList().load(p);
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
        var slots=p.getInventory().items;
        var w=new Wire(p,"crate");
        class Check {
            void bag(boolean rounds) {
                for (int i=0;i<36;i++) {
                    var expected=switch (i) {
                        case 1 -> named;
                        case 2 -> rounds ? ammo.copyWithCount(64) : ItemStack.EMPTY;
                        default -> new ItemStack(Items.STONE,64);
                    };
                    if (!ItemStack.matches(slots.get(i),expected))
                        throw new AssertionError("空投领取背包第 "+i+" 格与预期不符");
                }
            }
        }
        var check=new Check();
        boolean timeout=Boolean.getBoolean("timeout");
        var origin=new BlockPos(120,80,120);
        var pos=origin.below(timeout?6:0);
        int ground=pos.getY();
        int duration=timeout?960:900;
        if (restart) {
            var guest=player(server,4);
            server.getPlayerList().load(guest);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(guest));
            String empty=w.crate("待投放",timeout?"tacz:taurus943=2":"");
            w.send("collect|"+empty,"error");
            check.bag(true);
            long guns=guest.getInventory().items.stream().filter(stack->ItemStack.matches(stack,gun)).count();
            if (guns!=(timeout?0:2)) throw new AssertionError("重启后领取者背包异常 "+guns);
            checkTargets(server.overworld(),pos,0);
            if (timeout) checkTargets(server.overworld(),origin,0);
            System.out.println((timeout?"RETURNED":"LANDED")+"_OK 2 guns, 64 rounds");
            return;
        }

        check.bag(false);
        var level=server.overworld();
        p.setPos(120.5,80,120.5);
        String dispatch="dispatch|"+w.crate("待投放",CARGO)+"|";
        String request=dispatch+"chute";
        level.setBlockAndUpdate(origin.below(),Blocks.AIR.defaultBlockState());
        w.send(request,"error");
        lowerFloor(level,origin,0);
        level.setBlockAndUpdate(origin.above(5),Blocks.STONE.defaultBlockState());
        w.send(request,"error");
        level.setBlockAndUpdate(origin.above(5),Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(origin,Blocks.WATER.defaultBlockState());
        w.send(request,"error");
        level.setBlockAndUpdate(origin,Blocks.AIR.defaultBlockState());
        long start=level.getGameTime();
        p.getPersistentData().putLong("greytradeCombatUntil",start+300);
        w.send(request,"error");
        p.getPersistentData().remove("greytradeCombatUntil");
        w.crate("待投放",CARGO);
        check.bag(false);

        var service=Class.forName("greytrade.DropService");
        var update=service.getDeclaredMethod("update",MinecraftServer.class,List.class);
        var open=service.getDeclaredMethod("open",ServerPlayer.class,UUID.class,UUID.class);
        update.setAccessible(true);
        open.setAccessible(true);
        var other=player(server,4);
        other.setPos(122.5,80,120.5);
        var foreign=new Wire(other,"crate");
        var viewers=List.of(p,other);
        displays.clear();flightPackets.clear();barrel=-1;barrelY=Double.NaN;
        w.send(dispatch+"plane","error");
        w.send(dispatch+"beacon","error");
        w.send(request,"crate");
        update.invoke(null,server,viewers);
        if (flightPackets.getOrDefault(ClientboundAddEntityPacket.class,0)<2
                || !flightPackets.containsKey(ClientboundSetEntityDataPacket.class)
                || !displays.get(3).equals(displays.get(4)) || displays.get(4).size()!=31)
            throw new AssertionError("公开空投首帧未同步 "+displays);
        if (barrelY!=170) throw new AssertionError("首帧箱底应高于呼叫点 90 格，实际 Y="+barrelY);
        w.send(request,"error");
        String airborne=w.crate("投放中",CARGO);
        w.send("dispatch|"+airborne+"|chute","error");
        w.send("collect|"+airborne,"error");
        int lastFrame=0;
        double previousY=barrelY;
        for (int elapsed=1;elapsed<=duration;elapsed++) {
            server.getWorldData().overworldData().setGameTime(start+elapsed);
            if (timeout && (elapsed==850 || elapsed==910)) {
                int depth=elapsed==850?3:6;
                lowerFloor(level,origin,depth);
                p.setPos(120.5,80-depth,120.5);
                other.setPos(122.5,80-depth,120.5);
            }
            update.invoke(null,server,viewers);
            if (barrelY!=previousY) {
                if (Math.abs(barrelY-(170-elapsed/10.0))>1e-6)
                    throw new AssertionError("第 "+elapsed+" 刻箱底高度不符，实际 Y="+barrelY);
                previousY=barrelY;
                lastFrame=elapsed;
            }
            if (elapsed-lastFrame>=(lastFrame==0?10:6)) throw new AssertionError("下降动画中断于第 "+lastFrame+" 刻");
            if (elapsed==duration-1 || timeout && (elapsed==900 || elapsed==930)) {
                w.send("collect|"+w.crate("投放中",CARGO),"error");
                checkTargets(level,origin,0);
                if (timeout) {
                    checkTargets(level,origin.below(3),0);
                    checkTargets(level,pos,0);
                }
                if (displays.get(3).size()!=31 || !displays.get(3).equals(displays.get(4)))
                    throw new AssertionError("第 "+elapsed+" 刻货箱尚未触地就撤伞");
            }
        }
        if (lastFrame!=duration || barrelY!=ground || !level.getBlockState(pos.below()).is(Blocks.STONE))
            throw new AssertionError("落地画面未贴合石头表面 Y="+ground+"，实际 Y="+barrelY);
        w.crate("已落地",CARGO);
        int moves=flightPackets.getOrDefault(ClientboundTeleportEntityPacket.class,0);
        if (moves<1000 || !displays.get(3).equals(displays.get(4)) || displays.get(3).size()!=8)
            throw new AssertionError("落地未同步清理伞面和伞绳 "+moves+" "+displays);
        checkTargets(level,pos,1);
        for (long t=start+duration+1;t<=start+duration+100;t++) {
            server.getWorldData().overworldData().setGameTime(t);
            update.invoke(null,server,viewers);
        }
        if (moves!=flightPackets.getOrDefault(ClientboundTeleportEntityPacket.class,0))
            throw new AssertionError("落地后仍在发送动画");
        String first="collect|"+w.crate("已落地",CARGO);
        foreign.send(first,"error");
        foreign.crate("待投放","");
        UUID fid=UUID.fromString(first.split("\\.")[1]);
        Object page=open.invoke(null,other,p.getUUID(),fid);
        if (!foreign.kind.invoke(page).equals("public_crate") || !foreign.text.invoke(page).equals(CARGO))
            throw new AssertionError("其他玩家无法查看落地空投 "+page);
        String guestToken=(String)foreign.token.invoke(page);
        other.setPos(130.5,ground,120.5);
        foreign.send("inspect|"+guestToken,"error");
        foreign.send("collect|"+guestToken,"error");
        other.setPos(120.5,ground,120.5);
        p.setPos(126.5,ground,120.5);
        w.send(first,"error");
        p.setPos(122.5,ground,120.5);
        level.setBlockAndUpdate(pos.east(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.east().above(),Blocks.STONE.defaultBlockState());
        w.send(first,"error");
        p.setPos(120.5,ground,120.5);
        w.crate("已落地",CARGO);
        check.bag(false);
        for (int i=2;i<=4;i++) slots.set(i,new ItemStack(Items.STONE,64));
        w.send(first,"error");
        w.crate("已落地",CARGO);
        for (int i=2;i<=4;i++)
            if (!ItemStack.matches(slots.get(i),new ItemStack(Items.STONE,64))) throw new AssertionError("满背包收到空投");
        slots.set(2,ItemStack.EMPTY);
        w.send(first,"crate");
        String rest="collect|"+w.crate("已落地","tacz:taurus943=2");
        w.send(first,"error");
        foreign.send("collect|"+guestToken,"error");
        check.bag(true);
        var fresh=foreign.send("inspect|"+guestToken,"crate");
        if (!fresh.text().equals("tacz:taurus943=2")) throw new AssertionError("余货未同步");
        long expires=start+duration+6000;
        if (timeout) {
            // 以原呼叫地面计算的截止时刻仍应有 60 刻可领。
            server.getWorldData().overworldData().setGameTime(start+900+6000);
            update.invoke(null,server,viewers);
            foreign.send("inspect|"+fresh.token(),"crate");
            checkTargets(level,pos,1);
        }
        // 落地后每 10 刻更新一次可见范围。跨重启的起始时刻不一定是整十刻。
        for (long t=expires-21;t<expires-11;t++) {
            server.getWorldData().overworldData().setGameTime(t);
            update.invoke(null,server,List.of());
        }
        checkTargets(level,pos,0);
        if (displays.values().stream().anyMatch(set->!set.isEmpty())) throw new AssertionError("无人时展示残留");
        for (long t=expires-11;t<expires-1;t++) {
            server.getWorldData().overworldData().setGameTime(t);
            update.invoke(null,server,List.of(other));
        }
        if (displays.get(4).size()!=8 || !displays.get(3).isEmpty()) throw new AssertionError("买家离开后显示异常");
        checkTargets(level,pos,1);
        var hit=level.getEntitiesOfClass(net.minecraft.world.entity.Interaction.class,new AABB(pos)).getFirst();
        if (!hit.interact(other,InteractionHand.MAIN_HAND).consumesAction()) throw new AssertionError("右键未响应");
        String take="collect|"+fresh.token();
        server.getWorldData().overworldData().setGameTime(expires-1);
        foreign.send("inspect|"+fresh.token(),"crate");
        if (!timeout) {
            foreign.send(take,"info");
            checkTargets(level,pos,0);
            if (other.getInventory().items.stream().filter(stack->ItemStack.matches(stack,gun)).count()!=2)
                throw new AssertionError("枪未交给实际领取者");
        }
        server.getWorldData().overworldData().setGameTime(expires);
        update.invoke(null,server,List.of());
        checkTargets(level,pos,0);
        foreign.send(take,"error");
        w.send(rest,"error");
        foreign.crate("待投放","");
        w.crate("待投放",timeout?"tacz:taurus943=2":"");
        check.bag(true);
        if (displays.values().stream().anyMatch(set->!set.isEmpty())) throw new AssertionError("空投结束后展示残留");
        System.out.println((timeout?"TIMEOUT":"FLIGHT")+"_OK "+duration+" ticks, Y=170 to "+ground+", public drop, 2 guns, 64 rounds");
    }

    static void north(MinecraftServer server) throws Exception {
        var p = player(server,3);
        var slots = p.getInventory().items;
        var factory = Class.forName("greytrade.Checkout").getDeclaredMethod("product",ServerPlayer.class,String.class);
        factory.setAccessible(true);
        var ammo = ((ItemStack)factory.invoke(null,p,"tacz:22wmr")).copyWithCount(32);
        var named = ammo.copy();
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("备用"));
        String contents = CARGO;
        String mode = System.getProperty("northern");
        if (mode.equals("flight") || mode.equals("landed")) {
            var gun = (ItemStack)factory.invoke(null,p,"tacz:taurus943");
            flight(server,p,named,ammo,gun,mode.equals("landed"));
            return;
        }
        if ("rejoin".equals(mode)) {
            server.getPlayerList().load(p);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            checkCrate(p,contents);
            cmd(p,trade(4)+"kit:tacz/taurus943 1",1);
            cmd(p,trade(5)+"tacz:22wmr 1",1);
            cmd(p,trade(8)+"create_armorer:pistol_revolver_torque 1",0);
            checkCrate(p,contents);
            if (!slots.get(2).isEmpty() || !ItemStack.matches(slots.get(1),named))
                throw new AssertionError("重登后背包数量或组件异常");
            for (int i=0;i<36;i++) if (i!=1 && i!=2 && (!slots.get(i).is(Items.STONE) || slots.get(i).getCount()!=64))
                throw new AssertionError("重登后重复发货");
            // 独立核验待投放商品的组件和装填。这里只使用样本，不经空投箱领取。
            var gun = (ItemStack)factory.invoke(null,p,"tacz:taurus943");
            slots.set(0,gun);
            slots.set(1,ammo.copyWithCount(64));
            var item = gun.getItem();
            var type = Class.forName("com.tacz.guns.entity.shooter.ShooterDataHolder");
            var holder = type.getConstructor().newInstance();
            var state = type.getField("reloadStateType");
            state.set(holder,state.getType().getField("EMPTY_RELOAD_FEEDING").get(null));
            type.getField("reloadTimestamp").setLong(holder,System.currentTimeMillis()-12000L);
            var signature = new Class<?>[]{type,ItemStack.class,net.minecraft.world.entity.LivingEntity.class};
            if (!(boolean)item.getClass().getMethod("startReload",signature).invoke(item,holder,gun,p))
                throw new AssertionError("startReload");
            item.getClass().getMethod("tickReload",signature).invoke(item,holder,gun,p);
            if (slots.get(1).getCount()!=56 ||
                    (int)item.getClass().getMethod("getCurrentAmmoCount",ItemStack.class).invoke(item,gun)!=8)
                throw new AssertionError("tickReload "+gun.save(p.registryAccess())+" "+slots.get(1).getCount());
            System.out.println("REJOIN_OK 943 tickReload 64 -> 56 + 8");
            return;
        }
        var field = Class.forName("greytrade.Market").getDeclaredField("NORTH");
        field.setAccessible(true);
        var quotes = (Map<?,?>)field.get(null);
        int count = 0;
        for (String row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("quotes.tsv"))) {
            var f = row.split("\t");
            if (f[0].equals("EXTRA")) {
                var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(f[1]));
                if (item.isPresent()) {
                    var original = new ItemStack(item.get());
                    var saved = original.save(p.registryAccess());
                    var restored = ItemStack.parse(p.registryAccess(),saved).orElseThrow();
                    if (!ItemStack.matches(original,restored)) throw new AssertionError(row);
                    System.out.println("EXTRA "+f[1]+" "+saved);
                } else System.out.println("EXTRA "+f[1]+" missing");
                cmd(p,trade(4)+f[1]+" 1",0);
            }
            if (!quotes.containsKey(f[1])) continue;
            try {
                var stack = ((ItemStack)factory.invoke(null,p,f[1])).copyWithCount(Integer.parseInt(f[3]));
                var saved = stack.save(p.registryAccess());
                var read = ItemStack.parse(p.registryAccess(),saved).orElseThrow();
                if (!ItemStack.matches(stack,read)) throw new AssertionError(row);
                System.out.println("NORTH "+row+" limit="+stack.getMaxStackSize()+" "+saved);
                count++;
            } catch (Exception ex) {
                System.out.println("FAILED "+row);
                ex.printStackTrace();
            }
        }
        if (count!=102) throw new IllegalStateException("count "+count);
        TechProbe.run(p,factory);
        cmd(p," north",1);
        cmd(p," north pistol",1);
        cmd(p,trade(4)+"kit:tacz/taurus943 2",0);
        cmd(p,trade(4)+"tacz:taurus943 2",0);
        cmd(p," north ammo",1);
        cmd(p," north extra",1);
        for (int i=0;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
        slots.set(1,named.copy());
        checkCrate(p,"");
        cmd(p,trade(4)+"kit:tacz/taurus943 1",1);
        checkCrate(p,"tacz:22wmr=32\ntacz:taurus943=1");
        cmd(p,trade(5)+"tacz:22wmr 1",1);
        checkCrate(p,"tacz:22wmr=64\ntacz:taurus943=1");
        for (int i=0;i<36;i++) if (i!=1 && (!slots.get(i).is(Items.STONE) || slots.get(i).getCount()!=64))
            throw new AssertionError("满背包时改动了物品");
        if (!ItemStack.matches(slots.get(1),named)) throw new AssertionError("同类自定义弹药被改动");
        slots.set(2,new ItemStack(Items.IRON_INGOT,8));
        interfaceOrder(p,"page|枪械|0|5|0|tacz:taurus943");
        if (!slots.get(2).isEmpty()) throw new AssertionError("混合支付未扣足铁锭");
        checkCrate(p,contents);
        checkCrate(player(server,4),"");
    }

    static void tech(MinecraftServer server,String mode) throws Exception {
        var p = player(server,7);
        var slots = p.getInventory().items;
        var checkout = Class.forName("greytrade.Checkout");
        var factory = checkout.getDeclaredMethod("product",ServerPlayer.class,String.class);
        factory.setAccessible(true);
        if (mode.equals("refund") || mode.equals("commit")) {
            // 仅 0.4 历史订单会留下待补确认的配件。重建旧版交付前后存档，验证重登恢复。
            boolean commit = mode.equals("commit");
            var stock = (ItemStack)factory.invoke(null,p,"tacz:stock_militech_b5");
            if (commit) slots.set(0,stock.copy());
            var save = checkout.getDeclaredMethod("save",ServerPlayer.class,String.class);
            save.setAccessible(true);
            save.invoke(null,p,(commit?"after/":"before/")+System.getProperty("legacyOrder"));
            server.getPlayerList().load(p);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            if (slots.stream().filter(s->!s.isEmpty()).count()!=(commit?1:0)
                    || (commit && !ItemStack.matches(slots.get(0),stock)))
                throw new AssertionError("历史配件恢复异常");
            checkCrate(p,"");
            System.out.println(mode.toUpperCase(Locale.ROOT)+"_OK PROBE_DONE");
            return;
        }
        boolean restore = mode.equals("restore");
        String contents="tacz:extended_mag_3=1\ntacz:laser_compact=1\ntacz:sight_coyote=1\ntacz:stock_militech_b5=1";
        if (restore) {
            server.getPlayerList().load(p);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            checkCrate(p,contents);
        } else {
            TechProbe.run(p,factory);
            cmd(p," tech",1);
            cmd(p," tech extended_mag",1);
            for (var row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("tech.tsv"))) {
                if (!row.endsWith("OPEN")) cmd(p,trade(8)+row.split("\t")[0]+" 1",0);
            }
            cmd(p,trade(8)+"tacz:stock_militech_b5 2",0);
            checkCrate(p,"");
        }
        if (slots.stream().anyMatch(s->!s.isEmpty())) throw new AssertionError("配件提前交付");
        for (int i=0;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
        int rev=8;
        for (var id : List.of("tacz:sight_coyote","tacz:laser_compact","tacz:extended_mag_3","tacz:stock_militech_b5")) {
            if (!restore && rev==8) interfaceOrder(p,"page|配件|0|5|0|"+id);
            cmd(p,trade(rev++)+id+" 1",1);
        }
        for (var id : List.of("tacz:laser_compact","tacz:extended_mag_3","tacz:stock_militech_b5"))
            cmd(p,trade(rev)+id+" 1",0);
        if (slots.stream().anyMatch(s->!s.is(Items.STONE) || s.getCount()!=64))
            throw new AssertionError("配件购买改动背包");
        checkCrate(p,contents);
        checkCrate(player(server,4),"");
        System.out.println((restore?"RESTORE":"TECH")+"_OK PROBE_DONE");
    }

    static void run(MinecraftServer server) throws Exception {
        var level = server.overworld();
        if (System.getProperty("tech")!=null) {
            tech(server,System.getProperty("tech"));
            return;
        }
        if (System.getProperty("northern")!=null) {
            north(server);
            System.out.println("NORTH_OK PROBE_DONE");
            return;
        }
        if (System.getProperty("market")!=null) {
            market(server);
            System.out.println("PROBE_DONE");
            return;
        }
        if (System.getProperty("savedCargo")!=null) {
            savedCargo(server,System.getProperty("savedCargo"));
            return;
        }
        var a = player(server, 1);
        var b = player(server, 2);
        var pos = new BlockPos(101, 80, 100);
        String dungeon = "minecraft:chests/simple_dungeon";
        if (level.getBlockEntity(pos) != null) {
            login(a);
            login(b);
            click(a, pos);
            click(a, pos.east(3));
            if (Boolean.getBoolean("travel")) travel(server,a);
            if (Boolean.getBoolean("transfer")) transfer(server,b);
            if (Boolean.getBoolean("death")) {
                paid(a,34);
                death(server,b);
            }
            System.out.println("PROBE_RESTART");
            return;
        }
        boolean physical=Boolean.getBoolean("physical");
        place(level, pos, "chest", dungeon);
        if (physical) search(server,a,pos);
        else click(a,pos);
        click(a,pos);
        if (physical) {
            bag(a,1);
            open(b,pos);
            ticks(server,1);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(b));
            bag(b,0);
            b.closeContainer();
            b=player(server,2);
            login(b);
            bag(b,1);
            ticks(server,49);
            bag(b,1);
        } else click(b,pos);
        place(level, pos, "chest", dungeon);
        click(a, pos);
        String[] tables = {"philipsruins:chest/ancient_ruins_loot", "nova_structures:chests/dungeon_2",
                "dungeons_arise:chests/bathhouse/bathhouse_barrels",
                "integrated_villages:chests/pirate_village/pirate_village", "philipsruins:chest/ancient_ruins",
                "openingprobe:unknown", "openingprobe:other"};
        for (int i = 0; i < tables.length; i++) {
            var next = pos.east(3 * (i + 1));
            place(level, next, i == 2 ? "barrel" : i == 3 ? "trapped_chest" : "chest", tables[i]);
            click(a, next);
            if (physical && i<5) bag(a,i+2);
        }
        var left = pos.east(30);
        var right = left.east();
        place(level, left, "chest", dungeon);
        place(level, right, "chest", dungeon);
        var type = net.minecraft.world.level.block.ChestBlock.TYPE;
        level.setBlock(left, level.getBlockState(left).setValue(type,
                net.minecraft.world.level.block.state.properties.ChestType.LEFT), 18);
        level.setBlock(right, level.getBlockState(right).setValue(type,
                net.minecraft.world.level.block.state.properties.ChestType.RIGHT), 18);
        click(a, left);
        click(a, right);
        place(level, pos.east(36), "chest", dungeon);
        place(level, pos.east(37), "chest", dungeon);
        click(a, pos.east(37));
        click(a, pos.east(36));
        var excluded = pos.east(42);
        place(level, excluded, "chest", dungeon);
        a.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.CREATIVE);
        click(a, excluded);
        a.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        click(a, excluded);
        var automatic = pos.east(45);
        place(level, automatic, "chest", dungeon);
        level.setBlock(automatic.below(), net.minecraft.world.level.block.Blocks.HOPPER.defaultBlockState(), 2);
        var hopper = (net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(automatic.below());
        net.minecraft.world.level.block.entity.HopperBlockEntity.suckInItems(level, hopper);
        var fake = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
                new GameProfile(new UUID(9876, 3), "ProbeFake"));
        fake.setPos(automatic.getCenter());
        level.getBlockState(automatic).useWithoutItem(level, fake,
                new BlockHitResult(automatic.getCenter(), Direction.UP, automatic, false));
        if (physical) {
            ticks(server,49);
            bag(a,8);
            bag(b,1);
            var keys=new HashSet<String>();
            for (String row:java.nio.file.Files.readAllLines(java.nio.file.Path.of("finds.tsv"))) {
                if (row.startsWith("id\t")) continue;
                String key=row.split("\t")[0];
                var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(key)).orElseThrow();
                var stack=new ItemStack(item);
                if (!keys.add(key) || stack.getMaxStackSize()!=64 || !itemKey(stack).equals(key))
                    throw new AssertionError("搜获物注册或堆叠上限异常 "+key);
            }
            if (keys.size()!=36) throw new AssertionError("搜获物类型不足");
            proximity(a,excluded);
            System.out.println("ACTIVE_OK");
        }
        System.out.println("PROBE_DONE");
    }
}
