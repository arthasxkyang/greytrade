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
    private static final boolean AUTO_PAY = Lab.class.getResource("/greytrade/WorldLedger$Deliver.class") != null;
    private static final BlockPos CHEST = new BlockPos(209, 69, 78);
    private static final List<String> messages = new ArrayList<>();
    private static int stage, ticks, step;
    private static int northScroll;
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

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        var f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    // S09 固定候选仍使用分页按钮，探针须能用它的 JAR 单独编译。
    private static boolean legacyShop(ShopScreen screen) throws ReflectiveOperationException {
        if ((boolean)field(screen, "waiting")) return false;
        var page = (Counter.Page)field(screen, "response");
        if (page == null) return false;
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
                    return false;
                }
                case 1 -> { click(screen, "买许可"); return false; }
                case 2 -> {
                    check(page.labels().size() == 1 && page.labels().getFirst().contains("许可"), page.title());
                    click(screen, "贸易许可");
                    return false;
                }
                case 3 -> {
                    check(page.text().contains("还缺 300 G"), page.text());
                    screen.onClose();
                    return false;
                }
                case 4 -> { screen.onClose(); return false; }
                case 5 -> {
                    check((int)field(screen, "page") == 1 && page.labels().getFirst().contains("手枪"), "返回页码或筛选错误");
                    System.out.println("CROSS_OK");
                }
            }
        }
        screen.onClose();
        return true;
    }

    private static boolean hasShopField(String name) {
        try {
            ShopScreen.class.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException oldCandidate) {
            return false;
        }
    }

    private static final boolean SIDEBAR = hasShopField("gridX");

    // 只读取渲染完成后的命中区域，真正点击走 Screen 的坐标缩放、遮挡和事件分派。
    private static void press(ShopScreen screen, Object a, String name) throws ReflectiveOperationException {
        double scale = (float)field(screen, "scale");
        double x = ((int)field(a, "x") + (int)field(a, "w") / 2.0) * scale;
        double y = ((int)field(a, "y") + (int)field(a, "h") / 2.0) * scale;
        check(x >= 0 && x < screen.width && y >= 0 && y < screen.height, "按钮超出屏幕 " + name);
        check(screen.mouseClicked(x, y, 0) && ((List<?>)field(screen, "actions")).isEmpty(), "未命中 " + name);
        screen.mouseReleased(x, y, 0);
    }

    private static void press(ShopScreen screen, int width, int height, int index, String name)
            throws ReflectiveOperationException {
        var actions = (List<?>)field(screen, "actions");
        int n = Math.max(0, index);
        for (var a : index < 0 ? actions.reversed() : actions) {
            int w = (int)field(a, "w"), h = (int)field(a, "h");
            if (SIDEBAR && width == 0 && (height == 25 || height == 29)
                    && (int)field(a, "x") < (int)field(screen, "l") + (int)field(screen, "gridWidth")) continue;
            if (h != height || (width != 0 && w != width) || n-- > 0) continue;
            press(screen, a, name);
            return;
        }
        throw new AssertionError("未找到按钮 " + name);
    }

    private static Object side(ShopScreen screen, String name) throws ReflectiveOperationException {
        for (var a : (List<?>)field(screen, "actions")) {
            if (name.equals(field(a, "hint")) &&
                    (int)field(a, "x") + (int)field(a, "w") <= (int)field(screen, "gridX")) return a;
        }
        throw new AssertionError("左侧栏缺少 " + name);
    }

    private static void sidebar(ShopScreen screen, String... labels) throws ReflectiveOperationException {
        int end = 0;
        for (String label : labels) {
            var a = side(screen, label);
            check((int)field(a, "y") >= end, "侧栏顺序或间距错误 " + label);
            end = (int)field(a, "y") + (int)field(a, "h");
            check(end <= (int)field(screen, "bottom"), "侧栏越界 " + label);
        }
    }

    // 首屏下方露出第四行，滚到底后上方露出上一行。按实际商品点击区域检查裁剪。
    private static void rack(ShopScreen screen, boolean atEnd) throws ReflectiveOperationException {
        int x = (int)field(screen, "gridX"), y = (int)field(screen, "gridY");
        int bottom = (int)field(screen, "bottom"), card = (int)field(screen, "cardH");
        check((int)field(screen, "columns") == 3, "货架列数错误");
        int right = (int)field(screen, "l") + (int)field(screen, "gridWidth");
        int cards = 0, last = y, rowTop = y, lastX = x;
        for (var a : (List<?>)field(screen, "actions")) {
            int left = (int)field(a, "x"), top = (int)field(a, "y");
            int w = (int)field(a, "w"), h = (int)field(a, "h");
            if (left < x || left >= right || top < y || top >= bottom || w < (right - x) / 4) continue;
            if (cards % 3 == 0) {
                boolean peek = cards / 3 == (atEnd ? 0 : 3);
                check(left == x && top >= last && top + h <= bottom && (peek ? h > 0 && h < card : h == card),
                        "货架行高或裁剪错误 " + cards / 3 + " " + top + "+" + h);
                if (cards == 0) check(top == y, "货架首行未对齐");
                rowTop = top;
                last = top + h;
                lastX = x;
            }
            check(top == rowTop && top + h == last && left >= lastX && left + w <= right, "货架列错位 " + cards);
            lastX = left + w;
            cards++;
        }
        check(cards == 12 && last == bottom, "货架应显示三整行及一行局部 " + cards);
    }

    private static boolean nativeShop(ShopScreen screen) throws ReflectiveOperationException {
        var link = field(screen, "link");
        var view = field(screen, "view");
        var state = field(view, "s");
        var dialog = (Counter.Page)field(link, "dialog");
        if (dialog != null) check(stage == 5 && step == 10 && dialog.type().equals("info"), dialog.text());
        if ((boolean)field(link, "syncing") || (boolean)field(link, "busy") ||
                ((List<?>)field(screen, "actions")).isEmpty()) return false;
        check((long)field(link, "balance") == 0 && ((List<?>)field(link, "log")).isEmpty(), "初始账户或成交记录异常");
        int shop = (int)field(state, "shop"), tab = (int)field(state, "tab");
        var selected = field(view, "selected");
        var items = (List<?>)field(view, "items");
        String key = selected == null ? "" : (String)field(selected, "id");
        if (stage == 3) {
            check(shop == (step < 3 ? step : 0) && tab == (step == 4 ? 1 : 0), "顶部切店或格雷分类失败 " + step);
            if (step < 3) {
                press(screen, 82, 40, ++step % 3, "切换商店");
                return false;
            }
            if (SIDEBAR && step == 4) {
                check(items.size() == 48, "格雷物资与许可数量错误");
                sidebar(screen, "回收", "物资", "矿石", "许可", "图鉴");
                rack(screen, false);
                press(screen, side(screen, "回收"), "回收");
                step++;
                return false;
            }
            check(items.isEmpty() && selected == null, "新玩家回收货单不为空");
            if (SIDEBAR && step == 3) {
                sidebar(screen, "回收", "物资", "图鉴");
                press(screen, side(screen, "物资"), "物资");
                step++;
                return false;
            }
        } else if (stage == 5) {
            switch (step++) {
                case 0 -> {
                    check(shop == 1 && tab == 0 && key.equals("tacz:ak47"), "北方默认商品");
                    press(screen, 0, 25, 0, "查看适配配件");
                }
                case 1 -> {
                    check(shop == 2 && field(state, "fit").equals("tacz:ak47") && items.size() == 55, "适配筛选失败");
                    press(screen, 86, 23, -1, "从泰克返回北方");
                }
                case 2 -> {
                    check(shop == 1 && key.equals("tacz:ak47"), "跨店丢失枪型");
                    if (SIDEBAR) {
                        sidebar(screen, "枪械", "手枪", "步枪", "重型武器", "弹药", "会员", "扩展");
                        press(screen, side(screen, "手枪"), "手枪");
                    } else press(screen, 0, 20, 1, "手枪");
                }
                case 3 -> {
                    check(field(state, "category").equals("手枪") && items.size() == 18, "手枪分类错误");
                    if (SIDEBAR) {
                        rack(screen, false);
                        check((int)field(state, "scroll") == 0 && (int)field(screen, "maxScroll") == 3, "手枪可滚动行数错误");
                        check(screen.mouseScrolled(screen.width * .3, screen.height * .75, 0, -1)
                                && (int)field(state, "scroll") == 1, "单次滚轮未滚动一行");
                        check(screen.mouseScrolled(screen.width * .3, screen.height * .75, 0, -10)
                                && (int)field(state, "scroll") == 2, "快速滚动跳过一行");
                    }
                    check(screen.mouseScrolled(screen.width * .3, screen.height * .75, 0, -10), "滚轮未响应");
                }
                case 4 -> {
                    northScroll = (int)field(state, "scroll");
                    check(northScroll > 0, "未滚动至后排商品");
                    if (SIDEBAR) {
                        check(northScroll == 3, "未停在最后三行手枪");
                        rack(screen, true);
                    }
                    press(screen, 0, (int)field(screen, "cardH"), -1, "最后一把手枪");
                }
                case 5 -> {
                    check(key.equals("tacz:taurus500"), "后排商品选择错误");
                    press(screen, 0, 29, 0, "查看会员条件");
                }
                case 6 -> {
                    check(shop == 1 && tab == 2 && key.equals("PISTOL:2"), "手枪会员前置错误");
                    press(screen, 0, 25, 0, "购买军火贸易许可");
                }
                case 7 -> {
                    check(shop == 0 && tab == (AUTO_PAY ? 1 : 2) && items.size() == 1 && key.equals("greytrade:northern_permit"),
                            "格雷许可筛选错误");
                    press(screen, 0, (int)field(screen, "cardH"), 0, "军火贸易许可");
                }
                case 8 -> {
                    check(key.equals("greytrade:northern_permit") && (long)field(selected, "price") == 300, "许可报价错误");
                    press(screen, 0, 29, 0, "余额不足时去回收");
                }
                case 9 -> {
                    check(shop == 0 && tab == 0 && items.isEmpty(), "回收入口错误");
                    press(screen, 86, 23, -1, "返回许可");
                    check(field(field(view, "selected"), "id").equals("greytrade:northern_permit"), "未返回许可");
                    // 新界面对余额不足者只显示回收入口。另查一次服务端报价，不提交确认。
                    var quote = link.getClass().getDeclaredMethod("quote", String.class, String.class);
                    quote.setAccessible(true);
                    quote.invoke(link, "供货", "greytrade:northern_permit");
                    screen.accept(-999, Counter.Page.note("error", "stale"));
                    check((boolean)field(link, "busy") && field(link, "dialog") == null, "误收过期回复");
                }
                case 10 -> {
                    check(dialog != null && dialog.text().contains("还缺 300 G") &&
                            dialog.text().contains("greytrade:northern_permit"), "未取得服务端许可差额");
                    press(screen, 0, 28, 0, "返回商店");
                }
                case 11 -> {
                    check(shop == 0 && tab == (AUTO_PAY ? 1 : 2) && key.equals("greytrade:northern_permit"), "回执关闭后未还原许可");
                    press(screen, 0, 25, 0, "查看会员升级");
                }
                case 12 -> {
                    check(shop == 1 && tab == 2 && key.equals("PISTOL:2"), "未返回手枪会员");
                    press(screen, 86, 23, -1, "返回枪械");
                }
                case 13 -> {
                    check(shop == 1 && tab == 0 && key.equals("tacz:taurus500") &&
                            field(state, "category").equals("手枪") && (int)field(state, "scroll") == northScroll,
                            "手枪选择、滚动位置或分类未还原");
                    System.out.println("CROSS_OK");
                    press(screen, 86, 23, -1, "返回背包");
                    return true;
                }
                default -> throw new AssertionError("北方流程异常");
            }
            return false;
        } else {
            check(stage == 7 && shop == 2, "泰克入口错误");
            if (step == 0) {
                check(tab == 0 && items.size() == 126, "泰克目录错误");
                if (SIDEBAR) {
                    sidebar(screen, "T3", "T0", "瞄具", "枪口", "弹匣");
                    rack(screen, false);
                    press(screen, side(screen, "瞄具"), "瞄具");
                    step++;
                    return false;
                }
            } else {
                check(tab == 1 && !items.isEmpty() && items.size() < 126, "瞄具分类错误");
                for (var item : items) check(field(item, "slot").equals("瞄具"), "错误配件进入瞄具列表");
                System.out.println("SIDEBAR_GRID_OK");
            }
            System.out.println("NATIVE_UI_OK");
        }
        if (SIDEBAR || hasShopField("flight")) press(screen, 86, 23, -1, "返回背包");
        else press(screen, 52, 24, 0, "背包");
        return true;
    }

    private static void shop(Minecraft mc) throws ReflectiveOperationException {
        if (stage % 2 == 0) {
            step = 0;
            parent = new InventoryScreen(mc.player);
            mc.setScreen(parent);
            mc.player.getRecipeBook().setOpen(RecipeBookType.CRAFTING, true);
            String key = List.of("grey", "north", "tech").get(stage / 2 - 1);
            SidebarButtonManager.INSTANCE.getButton(ResourceLocation.parse("greytrade:" + key))
                    .orElseThrow().clickButton(false);
            stage++;
            return;
        }
        if (!(mc.screen instanceof ShopScreen screen)) return;
        if (!(hasShopField("view") ? nativeShop(screen) : legacyShop(screen))) return;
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
                check(!received("行程 1 已结束") && !received("交货完成"), "断线前已交货");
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
                if (!received("交货中，请停留 5 秒")) return;
                if (AUTO_PAY) {
                    if (!received("交货完成 · +" + value)) return;
                    mc.player.connection.sendCommand("cargo");
                    stage = 22;
                    return;
                }
                if (!received("行程 1 已结束，货物全价可回收")) return;
                mc.player.connection.sendCommand("cargo sell 3 all");
            }
            case 21 -> {
                if (!received("格雷回收 #3 all · +" + value + " · 当时余额 " + value + " ·")) return;
                mc.player.connection.sendCommand("cargo");
            }
            case 22 -> {
                if (!received("行程 2 · 修订 " + (AUTO_PAY ? 3 : 4) + " · " + value + " ·")) return;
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
