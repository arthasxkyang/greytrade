package greytrade;

import static greytrade.FindRules.*;
import static greytrade.FindRules.Outcome.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 内存账本只演示单键判重与顺序提交。 */
public final class FindRulesTest {
    private static final UUID A = new UUID(1, 1), B = new UUID(1, 2), BOX = new UUID(2, 1);
    private static final Key KEY = new Key(DIMENSION, BOX, A);
    private static final String BLIMP = "dungeons_arise:chests/small_blimp/small_blimp_treasure";
    private static final String SMITH = "minecraft:chests/village/village_weaponsmith";
    private static final String CAMP = "nova_structures:deepslate_camp";
    private static int checks;
    private final Catalog catalog;

    private FindRulesTest(Path data) throws IOException {
        catalog = new Catalog(data);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError("搜获规则校验失败");
        checks++;
    }

    private static void rejects(Class<? extends RuntimeException> kind, Runnable code) {
        try {
            code.run();
            throw new AssertionError("应拒绝无效输入");
        } catch (RuntimeException e) {
            check(kind.isInstance(e));
        }
    }

    private void distribution() {
        check(catalog.items().size() == 36 && catalog.rules().size() == 125);
        int defaults = 0;
        for (var entry : catalog.rules().entrySet()) {
            Source s = entry.getKey();
            Profile profile = entry.getValue();
            var fallback = catalog.select(s.table(), List.of()).orElseThrow();
            if (s.structure().isEmpty()) {
                defaults++;
                check(profile == fallback);
            } else {
                check(catalog.select(s.table(), List.of(s.structure())).orElseThrow() == profile);
                check(catalog.select(s.table(), List.of(s.structure(), s.structure())).orElseThrow() == fallback);
                check(catalog.select(s.table(), List.of(s.structure(), "test:other")).orElseThrow() == fallback);
            }
            // 按原始权重逐段枚举，覆盖二分查找的全部 125,000,000 个输入。
            int roll = 0;
            for (int i = 0; i < 36; i++) {
                int end = roll + profile.weight(i);
                Find expected = catalog.items().get(i);
                for (; roll < end; roll++) {
                    if (profile.draw(roll) != expected) throw new AssertionError(s + " " + roll);
                }
            }
            check(roll == PPM);
        }
        check(defaults == 119);
        var blimp = catalog.select(BLIMP, List.of()).orElseThrow();
        check(blimp.weight(14) == 214500 && blimp.weight(26) == 35750 && blimp.weight(32) == 3250);
        long sum = 0;
        for (int i = 0; i < 36; i++) sum += (long) blimp.weight(i) * catalog.items().get(i).credits();
        check(sum == 67_124_000);
        rejects(IllegalArgumentException.class, () -> blimp.draw(-1));
        rejects(IllegalArgumentException.class, () -> blimp.draw(PPM));
        check(catalog.select(SMITH, List.of(CAMP)).orElseThrow().weight(35) == 1200);
        check(catalog.select(SMITH, List.of("test:other")).orElseThrow().weight(35) == 0);
    }

    private void claims() {
        var world = new HashMap<Key, Claim>();
        var a = Pouch.empty(A);
        var blank = new Claim(KEY, false);
        for (String table : List.of("", "test:unknown", "idas:chests/brickhouse_windmill",
                "kaisyn:village/village_forest_ruins/forest_ruins_temple")) {
            var unknown = catalog.open(a, blank, true, table, List.of(), 0);
            check(unknown.received().isEmpty() && !unknown.claim().claimed() && unknown.next().equals(a));
        }
        var denied = catalog.open(a, blank, false, BLIMP, List.of(), 0);
        check(denied.received().isEmpty() && !denied.claim().claimed());
        var first = catalog.open(a, blank, true, SMITH, List.of(CAMP), PPM - 1);
        check(first.received().orElseThrow().id().equals("greytrade:find/dossier"));
        check(first.next().pending().equals(Map.of(first.received().get(), 1L)));
        check(world.putIfAbsent(KEY, first.claim()) == null);
        var repeat = catalog.open(first.next(), world.get(KEY), true, BLIMP, List.of(), 0);
        check(repeat.received().isEmpty() && repeat.next().equals(first.next()));
        var secondKey = new Key(KEY.dimension(), BOX, B);
        var second = catalog.open(Pouch.empty(B), world.getOrDefault(secondKey, new Claim(secondKey, false)),
                                  true, SMITH, List.of(CAMP, CAMP), PPM - 1);
        check(second.received().orElseThrow().id().equals("greytrade:find/sight"));
        check(world.putIfAbsent(secondKey, second.claim()) == null);
        var other = new Key("minecraft:the_nether", BOX, A);
        check(!world.containsKey(other) && world.size() == 2);
        check(catalog.open(a, new Claim(other, false), true, BLIMP, List.of(), 0).received().isEmpty());
        rejects(IllegalArgumentException.class, () -> catalog.open(a, second.claim(), true, BLIMP, List.of(), 0));
        rejects(IllegalArgumentException.class, () -> settle(first.next(), B, 1, EXTRACTED));
        rejects(IllegalArgumentException.class, () -> redeem(first.next(), B, 1));
        var stale = catalog.open(a, blank, true, BLIMP, List.of(), 0);
        check(world.putIfAbsent(KEY, stale.claim()) != null);
    }

    private Pouch collect(Pouch p, int box, int roll) {
        Key key = new Key(DIMENSION, new UUID(3, box), A);
        return catalog.open(p, new Claim(key, false), true, BLIMP, List.of(), roll).next();
    }

    private void settlement() {
        Find bearing = catalog.items().getFirst(), board = catalog.items().get(1);
        var first = collect(Pouch.empty(A), 1, 0);
        check(first.discovered().equals(Set.of(bearing.id())));
        check(redeem(first, A, first.revision()).equals(new Redemption(first, 0, Memory.ZERO)));
        check(redeemOne(first, A, first.revision(), bearing).credits() == 0);
        var safe = settle(first, A, first.revision(), EXTRACTED);
        check(safe.settled().equals(Map.of(bearing, 1L)) && safe.pending().isEmpty());
        check(settle(safe, A, safe.revision(), DIED).equals(safe));
        var mixed = collect(collect(safe, 2, 0), 3, 0);
        var died = settle(mixed, A, mixed.revision(), DIED);
        check(died.settled().equals(Map.of(bearing, 3L)) && died.pending().isEmpty());
        check(died.equals(settle(mixed, A, mixed.revision(), EXTRACTED)));
        check(settle(died, A, mixed.revision(), DIED).equals(died));
        check(settle(died, A, mixed.revision(), EXTRACTED).equals(died));
        check(settle(died, A, died.revision(), DIED).equals(died));
        var nextTrip = collect(died, 4, 12000);
        check(settle(nextTrip, A, mixed.revision(), DIED).equals(nextTrip));
        rejects(IllegalArgumentException.class, () -> redeemOne(nextTrip, B, nextTrip.revision(), bearing));
        check(redeemOne(nextTrip, A, nextTrip.revision(), board).credits() == 0);
        var once = redeemOne(nextTrip, A, nextTrip.revision(), bearing);
        check(once.credits() == 10 && once.next().settled().equals(Map.of(bearing, 2L)));
        check(once.next().pending().equals(Map.of(board, 1L)));
        check(redeemOne(once.next(), A, nextTrip.revision(), bearing).credits() == 0);
        var cash = redeem(once.next(), A, once.next().revision());
        check(cash.credits() == 20 && cash.next().pending().equals(Map.of(board, 1L)));
        check(cash.next().settled().isEmpty());
        check(redeem(cash.next(), A, cash.next().revision()).credits() == 0);
        var back = settle(cash.next(), A, cash.next().revision(), EXTRACTED);
        check(redeem(back, A, nextTrip.revision()).credits() == 0);
        var sold = redeem(back, A, back.revision());
        check(sold.credits() == 12 && sold.next().discovered().equals(Set.of(bearing.id(), board.id())));
        var old = new Find(bearing.id(), "test", 21, bearing.color());
        var oldStock = new Pouch(A, 8, Map.of(old, 1L), Map.of(), Set.of(old.id()));
        var historical = settle(oldStock, A, 8, DIED);
        check(redeemOne(historical, A, 9, bearing).credits() == 0);
        check(redeemOne(historical, A, 9, old).credits() == 21);
        check(redeem(historical, A, 9).credits() == 21);
    }

    private void memories() {
        // 对照两种行程结果。之前已结算两件，本次再带回两件。
        for (int i = 0; i < catalog.items().size(); i++) {
            Find item = catalog.items().get(i);
            check(item.color().equals(List.of("灰", "绿", "蓝", "紫", "金", "红").get(i / 6)));
            var onePoint = new Memory(i / 6 == 3 ? 1 : 0, i / 6 == 4 ? 1 : 0, i / 6 == 5 ? 1 : 0);
            var stock = Map.of(item, 2L);
            var trip = new Pouch(A, 7, stock, stock, Set.of(item.id()));
            check(settle(trip, A, 7, EXTRACTED).equals(settle(trip, A, 7, DIED)));
            for (var outcome : Outcome.values()) {
                var p = settle(trip, A, 7, outcome);
                check(p.settled().equals(Map.of(item, 4L)) && p.pending().isEmpty() && p.revision() == 8);
                check(settle(p, A, 8, outcome).equals(p));
                var one = redeemOne(p, A, 8, item);
                check(one.memory().equals(onePoint) && one.credits() == item.credits());
                check(redeemOne(one.next(), A, 8, item).equals(new Redemption(one.next(), 0, Memory.ZERO)));
                check(redeem(one.next(), A, 8).equals(new Redemption(one.next(), 0, Memory.ZERO)));
                var rest = redeem(one.next(), A, 9);
                check(rest.memory().equals(onePoint.plus(onePoint).plus(onePoint)));
                check(rest.credits() == 3L * item.credits());
                var all = redeem(p, A, 8);
                check(all.credits() == rest.credits() + one.credits());
                check(all.memory().equals(rest.memory().plus(one.memory())));
                check(all.next().settled().isEmpty() && all.next().discovered().equals(trip.discovered()));
                check(rest.next().settled().isEmpty() && rest.next().discovered().equals(trip.discovered()));
                check(redeem(rest.next(), A, 10).equals(new Redemption(rest.next(), 0, Memory.ZERO)));
                check(redeemOne(all.next(), A, 9, item).equals(new Redemption(all.next(), 0, Memory.ZERO)));
            }
        }
        // 单价相同的历史条目仍按发放时记录的品质结算。
        var red = new Find("greytrade:find/model", "test", 10, "红");
        var grey = new Find("greytrade:find/model", "older", 10, "灰");
        var p = new Pouch(A, 5, Map.of(), Map.of(red, 1L, grey, 2L), Set.of(red.id()));
        check(redeem(p, A, 5).memory().equals(new Memory(0, 0, 1)));
        var fake = new Find(grey.id(), grey.version(), grey.credits(), "红");
        check(redeemOne(p, A, 5, fake).equals(new Redemption(p, 0, Memory.ZERO)));
        rejects(IllegalArgumentException.class, () -> new Pouch(A, 5, Map.of(fake, 1L), p.settled(), p.discovered()));
        var repriced = new Find(red.id(), red.version(), 100, red.color());
        rejects(IllegalArgumentException.class, () -> new Pouch(A, 5, Map.of(),
                Map.of(red, 1L, repriced, 1L), p.discovered()));
    }

    private void boundaries(Path data) throws IOException {
        var item = catalog.items().getFirst();
        var huge = Map.of(item, Long.MAX_VALUE);
        var tooMany = new Pouch(A, 4, huge, Map.of(), Set.of(item.id()));
        rejects(ArithmeticException.class, () -> collect(tooMany, 2, 0));
        var merged = new Pouch(A, 4, huge, Map.of(item, 1L), Set.of(item.id()));
        var exhausted = new Pouch(A, Long.MAX_VALUE, Map.of(item, 1L), Map.of(), Set.of(item.id()));
        for (var outcome : Outcome.values()) {
            rejects(ArithmeticException.class, () -> settle(merged, A, 4, outcome));
            rejects(ArithmeticException.class, () -> settle(exhausted, A, Long.MAX_VALUE, outcome));
            var tooMuch = settle(tooMany, A, 4, outcome);
            rejects(ArithmeticException.class, () -> redeem(tooMuch, A, 5));
            check(tooMuch.settled().equals(huge));
            rejects(UnsupportedOperationException.class, () -> tooMuch.settled().clear());
        }
        rejects(IllegalArgumentException.class, () -> new Pouch(A, 1, Map.of(item, -1L), Map.of(), Set.of(item.id())));
        rejects(IllegalArgumentException.class, () -> new Pouch(A, 1, Map.of(), huge, Set.of()));
        rejects(IllegalArgumentException.class, () -> new Find(item.id(), item.version(), 0, item.color()));
        rejects(UnsupportedOperationException.class, () -> tooMany.pending().clear());
        rejects(UnsupportedOperationException.class, () -> tooMany.discovered().clear());
        var finds = Files.readAllLines(data.resolve("finds.tsv"));
        var rolls = Files.readAllLines(data.resolve("rolls.tsv"));
        String first = rolls.get(1);
        rolls.set(1, first.replaceFirst("\t[0-9]+,", "\t-1,"));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        rolls.set(1, first.replaceFirst("\t[0-9]+,", "\t1,"));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        rolls.set(1, first.substring(0, first.lastIndexOf(',')));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        rolls.set(1, rolls.get(2));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        rolls.set(1, first);
        String original = finds.get(1);
        finds.set(1, original.replace("灰", "白"));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        finds.set(1, original.substring(0, original.lastIndexOf('\t')));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
        finds.set(1, finds.get(2));
        rejects(IllegalArgumentException.class, () -> new Catalog(finds, rolls));
    }

    public static void main(String[] args) throws Exception {
        Path data = Path.of(args.length == 0 ? "outputs/steam-181/grey-trade/data" : args[0]);
        var suite = new FindRulesTest(data);
        suite.distribution();
        suite.claims();
        suite.settlement();
        suite.memories();
        suite.boundaries(data);
        System.out.println("Passed " + checks + " assertions, 36 finds / 125 x 1000000 rolls");
    }
}
