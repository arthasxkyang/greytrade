package probe;

import com.mojang.authlib.GameProfile;
import java.util.*;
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
        var profile = new GameProfile(new UUID(9876, id), "Probe" + id);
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
        cmd(a," sell 18 all",1);
        cmd(a," album",1);
        b.setPos(209.5,69,76.5);
        cmd(b," deliver",1);
        System.out.println("TRAVEL_OK");
    }

    static void run(MinecraftServer server) throws Exception {
        var level = server.overworld();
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
