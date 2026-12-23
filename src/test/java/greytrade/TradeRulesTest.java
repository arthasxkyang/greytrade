package greytrade;

import greytrade.FindRules.Memory;
import greytrade.FindRules.Pouch;

import static greytrade.TradeRules.*;
import static greytrade.TradeRules.Reason.*;
import static greytrade.TradeRules.Weapon.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 离线回归。普通商品使用样例报价，会员、搜获物、配件取自正式设计表。 */
public final class TradeRulesTest {
    private static final UUID PLAYER = new UUID(0, 1);
    private static final long MAX = Long.MAX_VALUE;
    private static final Inventory EMPTY = new Inventory(Map.of(), Map.of());
    private static final Pouch BLANK = Pouch.empty(PLAYER);
    private static final Inventory FULL = stock(7888, 343);
    private static final String GUN = "tacz:taurus943";
    private static final String AMMO = "tacz:22wmr";
    private static final String M870 = "tacz:m870";
    private static int checks;
    private final Catalog shop;
    private final List<FindRules.Find> finds;

    private TradeRulesTest(Path costs) throws IOException {
        Path data = costs.toAbsolutePath().getParent();
        finds = new FindRules.Catalog(data).items();
        shop = new Catalog(7, readCosts(costs), Map.of(
                GUN, new Offer(25, 1, new Level(PISTOL, 3)),
                M870, new Offer(40, 1, new Level(SHOTGUN, 3)),
                AMMO, new Offer(1, 100, null)), readAttachments(data.resolve("attachments.tsv")));
    }

    private static Inventory stock(long iron, long diamond) {
        return new Inventory(Map.of(IRON, iron, DIAMOND, diamond), Map.of());
    }
    private static Account wallet(long credits, long permits) {
        return funded(credits, permits, Memory.ZERO);
    }
    private static Account funded(long credits, long permits, Memory memory) {
        return new Account(PLAYER, 0, credits, permits, Map.of(PISTOL, 3), memory);
    }
    private Plan run(Account a, Inventory inv, Order order) {
        return run(a, BLANK, inv, order);
    }
    private Plan run(Account a, Pouch pouch, Inventory inv, Order order) {
        return plan(PLAYER, a, pouch, inv, shop, new Request(a.revision(), shop.version(), order));
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("检查失败");
        checks++;
    }
    private static void denied(Reason expected, Runnable action) {
        try {
            action.run();
            throw new AssertionError("应当拒绝 " + expected);
        } catch (Denied error) {
            check(error.reason == expected);
        }
    }
    private static void invalid(Runnable action) {
        try {
            action.run();
            throw new AssertionError("应当拒绝无效参数");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    private void membership() {
        var a = Account.initial(PLAYER);
        check(a.equals(wallet(0, 0)));
        for (Weapon type : Weapon.values()) check(a.tier(type) == (type == PISTOL ? 3 : 0));
        check(shop.costs().get(new Level(PISTOL, 2)).equals(shop.costs().get(new Level(SHOTGUN, 3))));
        check(shop.costs().get(new Level(PISTOL, 1)).equals(shop.costs().get(new Level(RIFLE, 3))));
        long iron = 7888, diamond = 343;
        a = wallet(6000, 0);
        for (Weapon type : Weapon.values()) {
            int start = type == PISTOL ? 2 : 3;
            for (int tier = start; tier >= 1; tier--) {
                Level target = new Level(type, tier);
                Cost cost = shop.costs().get(target);
                var issued = run(a, EMPTY, new Permit());
                check(issued.next().credits() == a.credits() - 300 && issued.next().permits() == 1);
                check(issued.take().isEmpty() && issued.give().isEmpty());
                var upgrade = run(issued.next(), stock(iron, diamond), new Upgrade(target));
                check(upgrade.take().equals(Map.of(IRON, cost.iron(), DIAMOND, cost.diamond())));
                check(upgrade.give().isEmpty() && upgrade.next().permits() == 0);
                check(upgrade.next().credits() == issued.next().credits());
                iron -= upgrade.take().get(IRON);
                diamond -= upgrade.take().get(DIAMOND);
                for (Weapon other : Weapon.values()) {
                    if (other != type) check(upgrade.next().tier(other) == a.tier(other));
                }
                a = upgrade.next();
                for (int t = 3; t >= 1; t--) check(a.unlocked(new Level(type, t)) == (t >= tier));
                denied(WRONG_TIER, () -> run(upgrade.next(), FULL, new Upgrade(target)));
            }
        }
        check(a.revision() == 40 && a.credits() == 0 && iron == 0 && diamond == 0);
        for (Weapon type : Weapon.values()) check(a.tier(type) == 1);
    }

    private void rejectedUpgrades() {
        var a = wallet(300, 1);
        var next = new Upgrade(new Level(PISTOL, 2));
        denied(WRONG_TIER, () -> run(a, FULL, new Upgrade(new Level(PISTOL, 1))));
        denied(WRONG_TIER, () -> run(a, FULL, new Upgrade(new Level(RIFLE, 2))));
        denied(WRONG_TIER, () -> run(a, FULL, new Upgrade(new Level(PISTOL, 3))));
        denied(NO_PERMIT, () -> run(wallet(300, 0), FULL, next));
        denied(MISSING_ITEMS, () -> run(a, stock(95, 3), next));
        denied(MISSING_ITEMS, () -> run(a, stock(96, 2), next));
        check(a.equals(wallet(300, 1)));
        var ok = run(a, stock(96, 3), next);
        check(ok.next().tier(PISTOL) == 2 && ok.next().permits() == 0);
        var gunSlot = new Inventory(Map.of(), Map.of(GUN, 1L));
        check(run(ok.next(), gunSlot, new Buy(GUN, 1)).next().credits() == 275);
        denied(WRONG_OWNER, () -> plan(new UUID(0, 2), a, BLANK, FULL, shop, new Request(0, 7, next)));
        denied(STALE_PRICE, () -> plan(PLAYER, a, BLANK, FULL, shop, new Request(0, 6, next)));
        denied(STALE_ACCOUNT, () -> plan(PLAYER, ok.next(), BLANK, FULL, shop, new Request(0, 7, next)));
        check(a.equals(wallet(300, 1)));
    }

    private void trades() {
        var inv = new Inventory(Map.of(), Map.of(GUN, 1L, AMMO, 99L, M870, 1L));
        var a = Account.initial(PLAYER);
        denied(NO_CREDITS, () -> run(a, inv, new Buy(GUN, 1)));
        denied(NO_CREDITS, () -> run(wallet(299, 0), inv, new Permit()));
        var bearing = finds.getFirst();
        var goods = new Pouch(PLAYER, 1, Map.of(), Map.of(bearing, 30L), Set.of(bearing.id()));
        denied(MISSING_ITEMS, () -> run(a, inv, new RedeemAll(0)));
        denied(MISSING_ITEMS, () -> run(a, goods, inv, new RedeemOne(1, GUN, "test")));
        denied(UNKNOWN_ITEM, () -> run(a, inv, new Buy(bearing.id(), 1)));
        var sold = run(a, goods, inv, new RedeemAll(1));
        check(sold.next().credits() == 300 && sold.take().isEmpty() && sold.nextPouch().settled().isEmpty());
        denied(STALE_ACCOUNT, () -> plan(PLAYER, sold.next(), sold.nextPouch(), inv, shop, new Request(0, 7, new RedeemAll(1))));
        denied(LOCKED, () -> run(sold.next(), inv, new Buy(M870, 1)));
        denied(NO_SPACE, () -> run(sold.next(), inv, new Buy(GUN, 2)));
        denied(NO_SPACE, () -> run(sold.next(), inv, new Buy(AMMO, 1)));
        check(sold.next().credits() == 300 && sold.next().revision() == 1);
        var bought = run(sold.next(), inv, new Buy(GUN, 1));
        check(bought.next().credits() == 275 && bought.give().equals(Map.of(GUN, 1L)));
        var ammo = run(bought.next(), new Inventory(Map.of(), Map.of(AMMO, 200L)), new Buy(AMMO, 2));
        check(ammo.next().credits() == 273 && ammo.give().equals(Map.of(AMMO, 200L)));
        var issued = run(run(wallet(600, 0), EMPTY, new Permit()).next(), EMPTY, new Permit());
        check(issued.next().permits() == 2 && issued.next().credits() == 0);
    }

    private void redemption() {
        var purple = finds.get(18);
        var gold = finds.get(24);
        var red = finds.get(30);
        var p = new Pouch(PLAYER, 4, Map.of(red, 1L), Map.of(purple, 2L, gold, 3L, red, 1L),
                Set.of(purple.id(), gold.id(), red.id()));
        var initial = Account.initial(PLAYER);
        var one = new RedeemOne(4, red.id(), red.version());
        var fake = new Inventory(Map.of(red.id(), 64L), Map.of());
        denied(MISSING_ITEMS, () -> run(initial, BLANK, fake, new RedeemAll(0)));
        denied(WRONG_OWNER, () -> run(initial, Pouch.empty(new UUID(0, 2)), EMPTY, new RedeemAll(0)));
        denied(MISSING_ITEMS, () -> run(initial, p, EMPTY, new RedeemOne(4, red.id(), "old")));
        denied(OVERFLOW, () -> run(wallet(MAX, 0), p, EMPTY, one));
        denied(OVERFLOW, () -> run(funded(0, 0, new Memory(0, 0, MAX)), p, EMPTY, one));
        denied(OVERFLOW, () -> run(funded(0, 0, new Memory(MAX, 0, 0)), p, EMPTY, new RedeemAll(4)));
        var sold = run(initial, p, EMPTY, one);
        check(sold.next().memory().equals(new Memory(0, 0, 1)) && sold.next().credits() == red.credits());
        check(sold.nextPouch().pending().equals(p.pending()) && sold.nextPouch().revision() == 5);
        denied(MISSING_ITEMS, () -> run(sold.next(), sold.nextPouch(), EMPTY, new RedeemOne(5, red.id(), red.version())));
        denied(STALE_POUCH, () -> run(sold.next(), sold.nextPouch(), EMPTY, one));
        denied(STALE_POUCH, () -> run(sold.next(), sold.nextPouch(), EMPTY, new RedeemAll(4)));
        var rest = run(sold.next(), sold.nextPouch(), EMPTY, new RedeemAll(5));
        var together = run(initial, p, EMPTY, new RedeemAll(4));
        check(rest.next().credits() == together.next().credits() && rest.next().memory().equals(together.next().memory()));
        check(rest.next().revision() == 2 && together.next().revision() == 1);
        check(rest.next().memory().equals(new Memory(2, 3, 1)));
        check(rest.next().credits() == 2L * purple.credits() + 3L * gold.credits() + red.credits());
        check(rest.nextPouch().pending().equals(p.pending()) && rest.nextPouch().discovered().equals(p.discovered()));
        check(rest.take().isEmpty() && rest.give().isEmpty());
        denied(MISSING_ITEMS, () -> run(rest.next(), rest.nextPouch(), EMPTY, new RedeemAll(6)));
        // 回收所得可直接下单；其他店的许可、会员和商品交易均保留记忆余额。
        var permit = run(rest.next(), rest.nextPouch(), EMPTY, new Permit());
        var upgrade = run(permit.next(), permit.nextPouch(), FULL, new Upgrade(new Level(PISTOL, 2)));
        var bought = run(upgrade.next(), upgrade.nextPouch(), new Inventory(Map.of(), Map.of(GUN, 1L)), new Buy(GUN, 1));
        check(bought.next().memory().equals(rest.next().memory()) && bought.nextPouch().equals(rest.nextPouch()));
        var part = shop.attachments().entrySet().stream().filter(e -> e.getValue().tier() == 0)
                .min(java.util.Comparator.comparingLong(e -> e.getValue().credits())).orElseThrow();
        var result = run(rest.next(), rest.nextPouch(), new Inventory(Map.of(), Map.of(part.getKey(), 1L)),
                new Buy(part.getKey(), 1));
        check(result.next().memory().equals(new Memory(2, 3, 0)));
        check(result.next().credits() == rest.next().credits() - part.getValue().credits());
        check(result.nextPouch().equals(rest.nextPouch()));
    }

    private void threeColors() {
        var spindle = finds.get(18);
        var recorder = finds.get(26);
        var dossier = finds.get(35);
        var trip = new Pouch(PLAYER, 3, Map.of(spindle, 1L, recorder, 1L, dossier, 1L), Map.of(),
                Set.of("greytrade:find/spindle", "greytrade:find/recorder", "greytrade:find/dossier"));
        var initial = Account.initial(PLAYER);
        denied(MISSING_ITEMS, () -> run(initial, trip, EMPTY, new RedeemAll(3)));
        for (var outcome : FindRules.Outcome.values()) {
            var settled = FindRules.settle(trip, PLAYER, 3, outcome);
            var sale = new RedeemAll(4);
            var sold = run(initial, settled, EMPTY, sale);
            check(sold.next().credits() == 1136 && sold.next().memory().equals(new Memory(1, 1, 1)));
            check(sold.nextPouch().settled().isEmpty() && sold.nextPouch().discovered().equals(trip.discovered()));
            denied(STALE_POUCH, () -> run(sold.next(), sold.nextPouch(), EMPTY, sale));
            denied(MISSING_ITEMS, () -> run(sold.next(), sold.nextPouch(), EMPTY, new RedeemAll(5)));
            var account = sold.next();
            for (String id : List.of("tacz:sight_coyote", "tacz:laser_compact",
                    "tacz:extended_mag_3", "tacz:stock_militech_b5")) {
                var result = run(account, sold.nextPouch(), new Inventory(Map.of(), Map.of(id, 1L)), new Buy(id, 1));
                check(result.give().equals(Map.of(id, 1L)) && result.nextPouch().equals(sold.nextPouch()));
                account = result.next();
            }
            check(account.credits() == 716 && account.memory().equals(Memory.ZERO));
            check(account.permits() == 0 && account.tiers().equals(initial.tiers()));
        }
    }

    private void historicalPrices() {
        var current = finds.get(18);
        var old = new FindRules.Find(current.id(), "old", 123, "金");
        var trip = new Pouch(PLAYER, 3, Map.of(old, 1L), Map.of(current, 1L), Set.of(current.id()));
        var settled = FindRules.settle(trip, PLAYER, 3, FindRules.Outcome.DIED);
        var initial = new Account(PLAYER, 11, 50, 3, Map.of(PISTOL, 1, RIFLE, 2), new Memory(10, 9, 8));
        var sold = run(initial, settled, EMPTY, new RedeemOne(4, current.id(), "old"));
        check(sold.nextPouch().settled().equals(Map.of(current, 1L)));
        check(sold.next().credits() == 173 && sold.next().memory().equals(new Memory(10, 10, 8)));
        var rest = run(sold.next(), sold.nextPouch(), EMPTY, new RedeemAll(5));
        check(rest.next().credits() == 269 && rest.next().memory().equals(new Memory(11, 10, 8)));
        check(rest.next().permits() == initial.permits() && rest.next().tiers().equals(initial.tiers()));
    }

    private void attachments() {
        for (var entry : shop.attachments().entrySet()) {
            String id = entry.getKey();
            int tier = entry.getValue().tier();
            long total = entry.getValue().credits() * 2;
            var inv = new Inventory(Map.of(), Map.of(id, 2L));
            var buy = new Buy(id, 2);
            var cost = new Memory(tier == 2 ? 2 : 0, tier == 1 ? 2 : 0, tier == 0 ? 2 : 0);
            var a = funded(total, 1, cost);
            denied(NO_CREDITS, () -> run(funded(total - 1, 1, cost), inv, buy));
            denied(NO_SPACE, () -> run(a, new Inventory(Map.of(), Map.of(id, 1L)), buy));
            if (tier < 3) {
                // 其他两色再多也无法替代缺少的那一点。
                var shortByOne = new Memory(tier == 2 ? 1 : 64, tier == 1 ? 1 : 64, tier == 0 ? 1 : 64);
                denied(NO_MEMORY, () -> run(funded(total, 1, shortByOne), inv, buy));
                denied(NO_MEMORY, () -> run(wallet(total, 1), inv, new Buy(id, 1)));
            }
            check(a.memory().equals(cost) && a.credits() == total && a.revision() == 0);
            var result = run(a, inv, buy);
            check(result.next().credits() == 0 && result.next().memory().equals(Memory.ZERO));
            check(result.next().tiers().equals(a.tiers()) && result.next().permits() == 1);
            check(result.give().equals(Map.of(id, 2L)) && result.take().isEmpty());
            check(result.next().revision() == 1 && result.nextPouch().equals(BLANK));
            denied(STALE_ACCOUNT, () -> plan(PLAYER, result.next(), BLANK, inv, shop, new Request(0, 7, buy)));
            denied(STALE_PRICE, () -> plan(PLAYER, a, BLANK, inv, shop, new Request(0, 6, buy)));
            var full = funded(total * 32, 0, new Memory(64, 64, 64));
            var batch = run(full, new Inventory(Map.of(), Map.of(id, 64L)), new Buy(id, 64));
            check(batch.give().equals(Map.of(id, 64L)) && batch.next().credits() == 0);
            check(batch.next().memory().equals(new Memory(tier == 2 ? 0 : 64, tier == 1 ? 0 : 64, tier == 0 ? 0 : 64)));
        }
    }

    private void boundaries(Path data) throws IOException {
        invalid(() -> new Buy(GUN, 0));
        invalid(() -> new Buy(GUN, 65));
        invalid(() -> new RedeemAll(-1));
        invalid(() -> new Memory(0, 0, -1));
        invalid(() -> new Level(PISTOL, 0));
        invalid(() -> new Level(RIFLE, 4));
        invalid(() -> new Request(-1, 7, new Permit()));
        invalid(() -> new Offer(-1, 1, null));
        invalid(() -> new Cost(0, -1, 1));
        invalid(() -> wallet(-1, 0));
        invalid(() -> wallet(0, -1));
        invalid(() -> stock(-1, 0));
        invalid(() -> new Catalog(7, Map.of(), Map.of(), Map.of()));
        var bad = new HashMap<>(shop.costs());
        bad.put(new Level(MG, 2), new Cost(512, 22, 0));
        invalid(() -> new Catalog(7, bad, Map.of(), Map.of()));
        invalid(() -> new Catalog(7, shop.costs(), shop.offers(), Map.of(GUN, new Attachment(2, 1))));
        invalid(() -> new Attachment(-1, 100));
        invalid(() -> new Attachment(4, 100));
        invalid(() -> new Attachment(3, 0));
        var rows = Files.readAllLines(data.resolve("attachments.tsv"));
        rows.add(rows.get(1));
        invalid(() -> parseAttachments(rows));
        rows.set(rows.size() - 1, "bad\t0\t1");
        invalid(() -> parseAttachments(rows));
        rows.set(rows.size() - 1, "test:part\t0\t1\t0");
        invalid(() -> parseAttachments(rows));
        invalid(() -> parseAttachments(List.of("id\ttier\tprice", "test:part\t0\t1")));
        var expensive = new Catalog(7, shop.costs(), Map.of(GUN, new Offer(MAX, 1, null),
                AMMO, new Offer(1, MAX, null)), Map.of("test:part", new Attachment(0, MAX)));
        for (String id : List.of(GUN, AMMO, "test:part"))
            denied(OVERFLOW, () -> plan(PLAYER, wallet(MAX, 0), BLANK, EMPTY, expensive, new Request(0, 7, new Buy(id, 2))));
        denied(OVERFLOW, () -> run(wallet(300, MAX), EMPTY, new Permit()));
        var exhausted = new Account(PLAYER, MAX, 300, 0, Map.of(PISTOL, 3), Memory.ZERO);
        denied(OVERFLOW, () -> run(exhausted, EMPTY, new Permit()));
        var src = new HashMap<>(Map.of(PISTOL, 3));
        var frozen = new Account(PLAYER, 0, 0, 0, src, Memory.ZERO);
        src.put(PISTOL, 1);
        check(frozen.tier(PISTOL) == 3);
    }

    public static void main(String[] args) throws Exception {
        var costs = Path.of(args.length == 0 ? "outputs/steam-181/grey-trade/data/membership.tsv" : args[0]);
        var suite = new TradeRulesTest(costs);
        suite.membership();
        suite.rejectedUpgrades();
        suite.trades();
        suite.redemption();
        suite.threeColors();
        suite.historicalPrices();
        suite.attachments();
        suite.boundaries(costs.toAbsolutePath().getParent());
        System.out.println("Passed " + checks + " assertions, 21 levels / 20 upgrades / "
                + suite.shop.attachments().size() + " attachments");
    }
}
