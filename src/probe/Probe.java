package probe;

import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.world.level.Level;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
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
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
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

    static void click(ServerPlayer p, BlockPos pos) {
        p.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        p.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 1));
        if (!(p.containerMenu instanceof ChestMenu menu)) throw new IllegalStateException("no menu " + pos);
        var c = menu.getContainer();
        var slots = new ArrayList<String>();
        for (int i = 0; i < c.getContainerSize(); ++i)
            slots.add(c.getItem(i).isEmpty() ? "-" : c.getItem(i).save(p.registryAccess()).toString());
        System.out.println("PROBE " + pos + " " + p.getScoreboardName() + " " + slots);
        p.closeContainer();
    }

    static void cmd(ServerPlayer p, String suffix, int expected) throws Exception {
        int n = p.getServer().getCommands().getDispatcher().execute("cargo"+suffix,p.createCommandSourceStack());
        if (n!=expected) throw new IllegalStateException(suffix+" returned "+n);
    }

    static void ticks(MinecraftServer server, int count) {
        for (int i=0;i<count;i++) NeoForge.EVENT_BUS.post(new ServerTickEvent.Post(()->true,server));
    }

    static void interfaceOrder(ServerPlayer p, String query) throws Exception {
        var type=Class.forName("greytrade.Counter");
        var ctor=type.getDeclaredConstructor();
        ctor.setAccessible(true);
        var session=ctor.newInstance();
        var method=Class.forName("greytrade.Channel").getDeclaredMethod("handle",type,ServerPlayer.class,String.class,long.class);
        method.setAccessible(true);
        var page=Class.forName("greytrade.Counter$Page");
        var token=page.getDeclaredMethod("token");
        token.setAccessible(true);
        var text=page.getDeclaredMethod("text");
        text.setAccessible(true);
        var kind=page.getDeclaredMethod("type");
        kind.setAccessible(true);
        class Wire {
            Object send(String body,String expected) throws Exception {
                var reply=method.invoke(null,session,p,body,100L);
                if (!expected.equals(kind.invoke(reply))) throw new AssertionError(reply);
                return reply;
            }
        }
        var w=new Wire();
        w.send(query,"error");
        w.send("confirm|fake","error");
        w.send("hello|8|3","error");
        w.send("hello|8|4","hello");
        w.send(query,"page");
        var view=w.send("view|0","view");
        String submit="confirm|"+token.invoke(view);
        w.send(submit+"|64|0","error");
        w.send("confirm|fake","error");
        var paid=w.send(submit,"result");
        String actual=(String)text.invoke(paid);
        var expected=((String)text.invoke(view)).split("\\n");
        if (!actual.contains(expected[0]) || !actual.contains(expected[1]) ||
                !actual.endsWith(expected[1].substring(3,expected[1].lastIndexOf(" 证 "))) ||
                !paid.equals(w.send(submit,"result"))) throw new AssertionError(actual);
        w.send("view|0","error");
        System.out.println("INTERFACE_OK "+actual);
    }

    static void travel(MinecraftServer server, ServerPlayer a, ServerPlayer b) throws Exception {
        var level = server.overworld();
        a.setPos(209.5,69,76.5);
        cmd(a,"",1);
        cmd(a," deliver",1);
        ticks(server,99);
        a.setPos(222,69,76.5);
        ticks(server,1);
        a.setPos(209.5,69,76.5);
        cmd(a," deliver",1);
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(a));
        ticks(server,101);
        cmd(a," deliver",1);
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerChangedDimensionEvent(a,Level.OVERWORLD,Level.NETHER));
        ticks(server,101);
        cmd(a," deliver",1);
        var mob = new net.minecraft.world.entity.monster.Zombie(level);
        if (!a.hurt(a.damageSources().mobAttack(mob),2)) throw new IllegalStateException("no damage");
        var clone = player(server,1);
        NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(clone,a,true));
        a = clone;
        a.setPos(209.5,69,76.5);
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+299);
        cmd(a," deliver",0);
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+1);
        cmd(a," deliver",1);
        if (!mob.hurt(a.damageSources().playerAttack(a),2)) throw new IllegalStateException("no attack");
        cmd(a," deliver",0);
        server.getWorldData().overworldData().setGameTime(level.getGameTime()+300);
        cmd(a," deliver",1);
        ticks(server,99);
        cmd(a," sell 17 all",0);
        ticks(server,1);
        String item = System.getProperty("firstItem");
        cmd(a," sell 17 "+item,1);
        cmd(a," sell 17 "+item,1);
        cmd(a," sell 17 all",0);
        interfaceOrder(a,"page|回收|0|5|0|");
        cmd(a," sell 18 all",1);
        cmd(a," album",1);
        b.setPos(209.5,69,76.5);
        cmd(b," deliver",1);
        System.out.println("TRAVEL_OK");
    }

    static void catalog(MinecraftServer server) throws Exception {
        var p = player(server,4);
        int rev = 34;
        var slots = p.getInventory().items;
        int goods = 0, upgrades = 0;
        for (String row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("quotes.tsv"))) {
            var f = row.split("\t");
            if (!f[0].equals("GOODS") || f[1].startsWith("greytrade:")) continue;
            boolean vanilla = f[1].startsWith("minecraft:");
            cmd(p," trade "+rev+" 4 "+f[1]+" 1",vanilla ? 1 : 0);
            if (vanilla) {
                var stack = slots.get(0);
                if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(f[1])
                        || stack.getCount()!=Integer.parseInt(f[3])) throw new AssertionError(row);
                slots.set(0,ItemStack.EMPTY);
                rev+=2;
                goods++;
            }
        }
        for (String row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("membership.tsv"))) {
            var f = row.split("\t");
            if (f[0].equals("type")) continue;
            String key = " member:"+f[0]+" "+f[1];
            if (f[4].equals("0")) { cmd(p," trade "+rev+" 4"+key,0); continue; }
            cmd(p," trade "+rev+" 4 greytrade:northern_permit 1",1);
            rev++;
            int slot = 0;
            for (int n=Integer.parseInt(f[2]);n>0;n-=64)
                slots.set(slot++,new ItemStack(Items.IRON_INGOT,Math.min(n,64)));
            slots.set(slot,new ItemStack(Items.DIAMOND,Integer.parseInt(f[3])));
            cmd(p," trade "+rev+" 4"+key,1);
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
        cmd(p," trade "+rev+" 4 minecraft:iron_ingot 1",0);
        if (stage[0]!=1 || !slots.get(0).is(Items.STONE)) throw new AssertionError("preflight");
        slots.set(0,ItemStack.EMPTY);
        cmd(p," trade "+rev+" 4 minecraft:iron_ingot 1",0);
        if (stage[0]!=3 || !slots.get(0).isEmpty()) throw new AssertionError("rollback");
        cmd(p," trade "+(rev+2)+" 4 greytrade:northern_permit 1",0);
        System.out.println("CATALOG_OK 28 goods, 19 unavailable, 20 upgrades");
    }

    static void market(MinecraftServer server) throws Exception {
        var p = player(server,3);
        var slots = p.getInventory().items;
        String mode = System.getProperty("market");
        if (mode.equals("market")) {
            cmd(p," trade 4 4 kit:tacz/taurus943 1",0);
            catalog(server);
            cmd(p," shop",1);
            cmd(p," trade 4 3 greytrade:northern_permit 1",0);
            cmd(p," trade 4 4 create:shaft 1",0);
            interfaceOrder(p,"page|供货|0|5|0|northern_permit");
            cmd(p," trade 4 4 greytrade:northern_permit 1",1);
            cmd(p," trade 4 4 greytrade:northern_permit 1",1);
            slots.set(0,new ItemStack(Items.IRON_INGOT,64));
            slots.set(1,new ItemStack(Items.IRON_INGOT,32));
            p.getInventory().offhand.set(0,new ItemStack(Items.DIAMOND,3));
            cmd(p," trade 5 4 member:pistol 2",0);
            slots.set(2,new ItemStack(Items.DIAMOND,3));
            cmd(p," trade 5 4 member:pistol 1",0);
            cmd(p," trade 5 4 member:pistol 2",1);
            if (slots.stream().anyMatch(x->!x.isEmpty())) throw new AssertionError("materials");
            for (int i=0;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
            cmd(p," trade 7 4 minecraft:iron_ingot 1",0);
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
            cmd(p," trade 7 4 minecraft:iron_ingot 1",0);
            slots.set(0,new ItemStack(Items.IRON_INGOT,56));
            p.getPersistentData().putLong("greytradeCombatUntil",server.overworld().getGameTime()+300);
            cmd(p," trade 7 4 minecraft:iron_ingot 1",0);
            p.getPersistentData().remove("greytradeCombatUntil");
            cmd(p," trade 7 4 minecraft:iron_ingot 1",1);
        } else {
            server.getPlayerList().load(p);
            if (mode.equals("conflict")) slots.set(0,ItemStack.EMPTY);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
        }
        cmd(p," trade 7 4 minecraft:iron_ingot 1",mode.equals("cancel")||mode.equals("conflict")?0:1);
        int expected = mode.equals("conflict") ? 0 : mode.equals("cancel") ? 56 : 64;
        if (slots.get(0).getCount()!=expected) throw new AssertionError("wrong delivery");
        System.out.println(mode.toUpperCase(Locale.ROOT)+"_OK");
    }

    static void north(MinecraftServer server) throws Exception {
        var p = player(server,3);
        var slots = p.getInventory().items;
        if ("rejoin".equals(System.getProperty("northern"))) {
            server.getPlayerList().load(p);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            cmd(p," trade 4 4 kit:tacz/taurus943 1",1);
            cmd(p," trade 8 4 tacz:taurus943 1",1);
            if (slots.stream().filter(s->!s.isEmpty() && s.save(p.registryAccess()).toString().contains("tacz:taurus943")).count()!=2)
                throw new AssertionError("duplicate gun");
            slots.set(3,ItemStack.EMPTY);
            cmd(p," trade 10 4 create_armorer:pistol_revolver_torque 1",0);
            if (!slots.get(0).save(p.registryAccess()).toString().contains("tacz:taurus943")
                    || !slots.get(1).save(p.registryAccess()).toString().contains("tacz:22wmr")
                    || slots.get(0).getCount()!=1 || slots.get(1).getCount()!=64) throw new AssertionError("replay");
            var gun = slots.get(0);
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
        var factory = Class.forName("greytrade.Checkout").getDeclaredMethod("product",ServerPlayer.class,String.class);
        factory.setAccessible(true);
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
                cmd(p," trade 4 4 "+f[1]+" 1",0);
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
        cmd(p," trade 4 4 kit:tacz/taurus943 2",0);
        cmd(p," trade 4 4 tacz:taurus943 2",0);
        cmd(p," north ammo",1);
        cmd(p," north extra",1);
        for (int i=1;i<36;i++) slots.set(i,new ItemStack(Items.STONE,64));
        cmd(p," trade 4 4 kit:tacz/taurus943 1",0);
        if (!slots.get(0).isEmpty()) throw new AssertionError("partial kit");
        slots.set(1,ItemStack.EMPTY);
        cmd(p," trade 4 4 kit:tacz/taurus943 1",1);
        int index = slots.get(0).save(p.registryAccess()).toString().contains("tacz:22wmr") ? 0 : 1;
        var ammo = slots.get(index);
        var named = ammo.copy();
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("备用"));
        slots.set(index,named);
        cmd(p," trade 6 4 tacz:22wmr 1",0);
        if (!ItemStack.matches(slots.get(index),named) || named.getCount()!=32) throw new AssertionError("components");
        slots.set(index,ammo);
        cmd(p," trade 6 4 tacz:22wmr 1",1);
        if (slots.get(1).save(p.registryAccess()).toString().contains("tacz:taurus943")) Collections.swap(slots,0,1);
        slots.set(2,ItemStack.EMPTY);
        cmd(p," trade 8 4 tacz:taurus943 1",1);
    }

    static void run(MinecraftServer server) throws Exception {
        var level = server.overworld();
        if (System.getProperty("tech")!=null) {
            var p = player(server,7);
            var slots = p.getInventory().items;
            boolean restore = "restore".equals(System.getProperty("tech"));
            boolean refund = "refund".equals(System.getProperty("tech"));
            if (restore || refund) {
                server.getPlayerList().load(p);
                NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            } else {
                var factory = Class.forName("greytrade.Checkout").getDeclaredMethod("product",ServerPlayer.class,String.class);
                factory.setAccessible(true);
                TechProbe.run(p,factory);
                cmd(p," tech",1);
                cmd(p," tech extended_mag",1);
                for (var row : java.nio.file.Files.readAllLines(java.nio.file.Path.of("tech.tsv"))) {
                    if (!row.endsWith("OPEN")) cmd(p," trade 8 4 "+row.split("\t")[0]+" 1",0);
                }
                cmd(p," trade 8 4 tacz:stock_militech_b5 2",0);
            }
            int i=0;
            for (var id : List.of("tacz:sight_coyote","tacz:laser_compact","tacz:extended_mag_3","tacz:stock_militech_b5")) {
                if (refund && i==3) {
                    cmd(p," trade 14 4 "+id+" 1",0);
                    if (slots.stream().filter(s->!s.isEmpty()).count()!=3) throw new AssertionError("撤销后发货");
                    System.out.println("REFUND_OK PROBE_DONE");
                    return;
                }
                cmd(p," trade "+(8+2*i)+" 4 "+id+" 1",1);
                if (!slots.get(i++).save(p.registryAccess()).toString().contains(id)) throw new AssertionError(id);
            }
            if (slots.stream().filter(s->!s.isEmpty()).count()!=4) throw new AssertionError("重复发货");
            System.out.println((restore?"RESTORE":"TECH")+"_OK PROBE_DONE");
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
        var a = player(server, 1);
        var b = player(server, 2);
        var pos = new BlockPos(101, 80, 100);
        String dungeon = "minecraft:chests/simple_dungeon";
        if (level.getBlockEntity(pos) != null) {
            click(a, pos);
            click(a, pos.east(3));
            if (Boolean.getBoolean("direct")) {
                cmd(a," deliver",1);
                cmd(a," sell 17 all",1);
                System.out.println("DIRECT_OK");
            }
            if (Boolean.getBoolean("travel")) travel(server,a,b);
            if (Boolean.getBoolean("death")) {
                ticks(server,105);
                cmd(a," sell 18 all",1);
                cmd(b," sell 3 all",0);
                b.hurt(b.damageSources().genericKill(),Float.MAX_VALUE);
                if (b.isAlive()) throw new IllegalStateException("survived");
                b = player(server,2);
                b.hurt(b.damageSources().genericKill(),Float.MAX_VALUE);
                b = player(server,2);
                cmd(b," sell 3 all",1);
                cmd(b," sell 3 all",1);
                System.out.println("DEATH_OK");
            }
            System.out.println("PROBE_RESTART");
            return;
        }
        place(level, pos, "chest", dungeon);
        click(a, pos);
        click(a, pos);
        click(b, pos);
        place(level, pos, "chest", dungeon);
        click(a, pos);
        String[] tables = {"philipsruins:chest/ancient_ruins_loot", "nova_structures:chests/dungeon_2",
                "dungeons_arise:chests/bathhouse/bathhouse_barrels", dungeon, "philipsruins:chest/ancient_ruins",
                "minecraft:chests/spawn_bonus_chest", "minecraft:chests/end_city_treasure"};
        for (int i = 0; i < tables.length; i++) {
            var next = pos.east(3 * (i + 1));
            place(level, next, i == 2 ? "barrel" : i == 3 ? "trapped_chest" : "chest", tables[i]);
            click(a, next);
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
        System.out.println("PROBE_DONE");
    }
}
