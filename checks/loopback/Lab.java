package greytrade;

import dev.ftb.mods.ftblibrary.sidebar.SidebarButtonManager;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** 只加入隔离客户端的测试副本。所有输入来自本机专服。 */
@EventBusSubscriber(modid="greytrade", value=Dist.CLIENT)
public final class Lab {
    private static final int PORT = Integer.getInteger("greytrade.testPort", -1);
    private static final BlockPos CHEST = new BlockPos(209, 69, 78);
    private static final List<String> messages = new ArrayList<>();
    private static int stage, ticks, step;
    private static InventoryScreen parent;
    private static List<ItemStack> original;
    private static String award, value;
    private static long disconnectedAt, started;

    @SubscribeEvent
    public static void chat(ClientChatReceivedEvent.System event) {
        String text = event.getMessage().getString();
        if (text.equals("交货中，请停留 5 秒")) started = System.nanoTime();
        if (!event.isOverlay()) messages.add(text);
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static void click(ShopScreen screen, String name) {
        for (var child : screen.children()) {
            if (child instanceof Button b && b.getMessage().getString().contains(name)) {
                b.onPress();
                return;
            }
        }
        throw new AssertionError(name);
    }

    private static Object field(ShopScreen screen, String name) throws ReflectiveOperationException {
        var f = ShopScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(screen);
    }

    private static void shop(Minecraft mc) throws ReflectiveOperationException {
        if (stage % 2 == 0) {
            parent = new InventoryScreen(mc.player);
            mc.setScreen(parent);
            mc.player.getRecipeBook().setOpen(RecipeBookType.CRAFTING, true);
            String key = List.of("grey", "north", "tech").get(stage / 2 - 1);
            SidebarButtonManager.INSTANCE.getButton(ResourceLocation.parse("greytrade:" + key))
                    .orElseThrow().clickButton(false);
            stage++;
            return;
        }
        if (!(mc.screen instanceof ShopScreen screen) || (boolean)field(screen, "waiting")) return;
        var page = (Counter.Page)field(screen, "response");
        if (page == null) return;
        check(!page.type().equals("error"), page.text());
        if (stage != 5 || step == 0 || step == 1 || step == 5) {
            check(page.type().equals("page") && (int)field(screen, "shop") == stage / 2 - 1, page.title());
        }
        if (stage == 5) {
            switch (step++) {
                case 0 -> {
                    check(page.pages() > 1, "北方页数");
                    click(screen, "下页");
                    screen.accept(-999, Counter.Page.note("error", "stale"));
                    return;
                }
                case 1 -> { click(screen, "买许可"); return; }
                case 2 -> {
                    check(page.labels().size() == 1 && page.labels().getFirst().contains("许可"), page.title());
                    click(screen, "贸易许可");
                    return;
                }
                case 3 -> {
                    check(page.text().contains("还缺 300 G"), page.text());
                    screen.onClose();
                    return;
                }
                case 4 -> { screen.onClose(); return; }
                case 5 -> {
                    check((int)field(screen, "page") == 1 && page.labels().getFirst().contains("手枪"), "返回页码或筛选错误");
                    System.out.println("CROSS_OK");
                }
            }
        }
        screen.onClose();
        check(mc.screen == parent && mc.player.getRecipeBook().isOpen(RecipeBookType.CRAFTING), "返回背包失败");
        System.out.println("SHOP_OK " + (stage / 2 - 1) + " " + screen.width + "x" + screen.height);
        stage++;
    }

    private static boolean received(String prefix) {
        return messages.stream().anyMatch(m -> m.startsWith(prefix));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (stage < 0 || ++ticks % 10 != 0 || mc.getOverlay() != null) return;
        try {
            check(PORT > 0 && PORT <= 65535, "缺少测试端口");
            if (mc.screen != null && mc.screen.getClass().getName().contains("DisconnectedScreen"))
                throw new AssertionError("连接失败");
            if (mc.player != null && mc.getConnection() != null) {
                var remote = mc.getConnection().getConnection().getRemoteAddress();
                check(remote instanceof InetSocketAddress a && a.getAddress().isLoopbackAddress()
                        && a.getPort() == PORT, "仅限本机测试地址");
            }
            if (ticks % 40 == 0) System.out.println("LAB " + stage + " " + mc.screen + " " + ClientUI.connected());
            advance(mc);
        } catch (Exception | AssertionError error) {
            System.out.println("LAB_FAIL " + stage + " " + error);
            error.printStackTrace();
            stage = -1;
            mc.stop();
        }
    }

    private static void advance(Minecraft mc) throws ReflectiveOperationException {
        if (stage == 17) {
            if (System.nanoTime() - disconnectedAt < 4_000_000_000L) return;
            String host = "127.0.0.1:" + PORT;
            var server = new ServerData("Loop", host, ServerData.Type.OTHER);
            ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(host), server, false, null);
            stage++;
            return;
        }
        if (mc.player == null || mc.level == null || !ClientUI.connected()) return;
        if (stage == 0 || stage == 18) {
            if (mc.screen != null) { mc.setScreen(null); return; }
            if (stage == 0) stage = 2;
            else {
                System.out.println("REJOIN_OK");
                messages.clear();
                mc.player.connection.sendCommand("cargo");
                stage++;
            }
            return;
        }
        if (stage < 8) { shop(mc); return; }
        switch (stage) {
            case 8 -> {
                mc.setScreen(null);
                System.out.println("CLIENT_OK");
                messages.clear();
            }
            case 9, 12 -> {
                if (!mc.level.getBlockState(CHEST).toString().contains("lootr")) return;
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(CHEST), Direction.NORTH, CHEST, false));
            }
            case 10, 13 -> {
                if (mc.player.containerMenu == mc.player.inventoryMenu || !received("已收货 ")) return;
                var slots = mc.player.containerMenu.getItems().subList(0, 27);
                if (slots.stream().allMatch(ItemStack::isEmpty)) return;
                System.out.println("SLOTS " + slots);
                if (stage == 10) {
                    original = slots.stream().map(ItemStack::copy).toList();
                    String msg = messages.stream().filter(m -> m.startsWith("已收货 ")).findFirst().orElseThrow();
                    award = msg.substring(4, msg.indexOf(" · /cargo"));
                    value = award.substring(award.lastIndexOf(' ', award.length() - 3) + 1);
                    check(value.matches("[1-9][0-9]* G"), award);
                } else {
                    for (int i = 0; i < 27; i++)
                        check(ItemStack.matches(original.get(i), slots.get(i)), "物品差异 " + i);
                    check(messages.stream().filter(m -> m.startsWith("已收货 ")).count() == 1, "重复发货");
                    System.out.println("SLOTS_OK");
                }
                mc.player.closeContainer();
            }
            case 11 -> { /* 等待关箱同步 */ }
            case 14 -> mc.player.connection.sendCommand("cargo deliver");
            case 15 -> {
                if (started == 0 || System.nanoTime() - started < 2_000_000_000L) return;
                check(!received("行程 1 已结束"), "断线前已交货");
                System.out.println("INTERRUPT_MS " + (System.nanoTime() - started) / 1_000_000);
                mc.level.disconnect();
                mc.disconnect();
                mc.setScreen(new TitleScreen());
                disconnectedAt = System.nanoTime();
                stage = 17;
                return;
            }
            case 19 -> {
                if (!received("行程 1 · 修订 2 · 0 G ·") || !received("待撤 " + award + " × 1")) return;
                mc.player.connection.sendCommand("cargo deliver");
            }
            case 20 -> {
                if (!received("交货中，请停留 5 秒") || !received("行程 1 已结束，货物全价可回收")) return;
                mc.player.connection.sendCommand("cargo sell 3 all");
            }
            case 21 -> {
                if (!received("格雷回收 #3 all · +" + value + " · 当时余额 " + value + " ·")) return;
                mc.player.connection.sendCommand("cargo");
            }
            case 22 -> {
                if (!received("行程 2 · 修订 4 · " + value + " ·")) return;
                System.out.println("LAB_OK " + award);
                mc.stop();
                stage = -1;
                return;
            }
            default -> throw new AssertionError(stage);
        }
        stage++;
    }
}
