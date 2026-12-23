package greytrade;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import static greytrade.FindRules.*;
import static greytrade.TradeRules.Account;

/** 仅由服务端调用。每个成功操作先持久化，再发布不可变回执。 */
final class WorldLedger {
    record Box(String dimension, Set<UUID> ids, Set<Long> positions, Source source, int roll) {
        Box {
            ids = Set.copyOf(ids);
            positions = Set.copyOf(positions);
            check(DIMENSION.equals(dimension) && !ids.isEmpty() && ids.size() <= 2
                    && !positions.isEmpty() && positions.size() <= 2 && ids.size() <= positions.size());
            Objects.requireNonNull(source);
            check(roll >= 0 && roll < PPM);
        }
    }
    sealed interface Action permits Reserve, Confirm, Finish, Sell, Market.Trade, Market.Resolve {}
    record Reserve(Box box, boolean witnessed) implements Action {
        Reserve(Box box) { this(box, false); }
    }
    record Confirm(UUID reservation) implements Action {}
    record Finish(Outcome outcome) implements Action {}
    record Sell(Optional<Find> one) implements Action {}
    record Order(UUID player, UUID request, long revision, Action action) {
        Order {
            Objects.requireNonNull(player);
            Objects.requireNonNull(request);
            Objects.requireNonNull(action);
            check(revision >= 0);
        }
    }
    record State(Account account, Pouch pouch, long trip) {}
    record Receipt(Order order, Account before, Account after, long trip, Find award) {}
    record Ticket(UUID player, UUID request) {}
    private record Alias(UUID player, String dimension, Object value) {}

    private final Catalog catalog;
    private final Journal journal;
    private final Map<UUID, State> players = new HashMap<>();
    private final Map<Ticket, Receipt> receipts = new HashMap<>();
    private final Map<Alias, Ticket> aliases = new HashMap<>();
    private final Map<Ticket, Receipt> unresolved = new HashMap<>();
    private boolean failed;
    final TradeRules.Catalog shop;
    private final Map<UUID,Receipt> orders = new HashMap<>();
    private final Map<Ticket,Receipt> results = new HashMap<>();
    synchronized Receipt outstanding(UUID id) { return orders.get(id); }
    synchronized Receipt result(Ticket key) { return results.get(key); }

    WorldLedger(Path world, Catalog catalog) throws IOException {
        this.catalog = catalog;
        shop = Market.catalog(BundledCatalog.load());
        journal = new Journal(world);
        for (String line : journal.rows()) {
            var order = Journal.parse(line);
            check(!receipts.containsKey(new Ticket(order.player, order.request)));
            apply(order, line);
        }
    }

    static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("账本记录、身份或修订无效");
    }

    synchronized State state(UUID player) {
        return players.getOrDefault(player, new State(Account.initial(player), Pouch.empty(player), 1));
    }

    synchronized Map<Ticket, Receipt> pending() { return Map.copyOf(unresolved); }
    synchronized void recoverOpenings() throws IOException {
        for (var entry : pending().entrySet()) {
            if (entry.getValue().order.action instanceof Reserve r && r.witnessed) {
                Ticket key = entry.getKey();
                submit(new Order(key.player, UUID.randomUUID(), state(key.player).account.revision(),
                        new Confirm(key.request)));
            }
        }
    }

    synchronized Receipt receipt(Ticket ticket) { return receipts.get(ticket); }
    synchronized String status() {
        return failed ? "账本已停用，需核查" : "账本 " + journal.id + "，账户 " + players.size()
                + "，订单 " + receipts.size() + "，待核 " + (unresolved.size()+orders.size());
    }

    synchronized void verify() throws IOException {
        try {
            journal.verify();
        } catch (IOException | RuntimeException e) {
            failed = true;
            throw e;
        }
    }

    private static List<Alias> keys(UUID player, Box box) {
        var keys = new ArrayList<Alias>();
        box.ids.forEach(id -> keys.add(new Alias(player, box.dimension, id)));
        box.positions.forEach(pos -> keys.add(new Alias(player, box.dimension, pos)));
        return keys;
    }

    synchronized boolean available(UUID player, Box box) {
        return !failed && keys(player, box).stream().noneMatch(aliases::containsKey);
    }

    synchronized Receipt submit(Order order) throws IOException {
        check(!failed);
        var previous = receipts.get(new Ticket(order.player, order.request));
        if (previous != null) {
            check(previous.order.equals(order));
            return previous;
        }
        if (order.action instanceof Market.Trade t) {
            var part = Market.TECH.get(t.intent().key());
            check(part==null || part.status()==Market.Status.OPEN);
        }
        return apply(order, null);
    }

    private Receipt apply(Order order, String replay) throws IOException {
        var player = order.player;
        var ticket = new Ticket(player, order.request);
        State old = state(player);
        Account a = old.account;
        check(a.revision() == order.revision);
        if (orders.containsKey(player) && !(order.action instanceof Market.Resolve))
            check(a.revision()<Long.MAX_VALUE-1);
        Pouch pouch = old.pouch;
        long trip = old.trip;
        long credits = a.credits();
        Memory memory = a.memory();
        Find award = null;
        Account market = null;
        switch (order.action) {
            case Reserve(Box box, boolean witnessed) -> {
                check(available(player, box));
                award = Objects.requireNonNull(catalog.rules().get(box.source)).draw(box.roll);
            }
            case Confirm(UUID ref) -> {
                var held = unresolved.get(new Ticket(player, ref));
                check(held != null && held.trip <= trip);
                award = held.award;
                boolean ended = held.trip < trip;
                var items = new HashMap<>(ended ? pouch.settled() : pouch.pending());
                items.merge(award, 1L, Math::addExact);
                var discovered = new HashSet<>(pouch.discovered());
                discovered.add(award.id());
                pouch = new Pouch(player, Math.incrementExact(pouch.revision()),
                        ended ? pouch.pending() : items, ended ? items : pouch.settled(), discovered);
            }
            case Finish(Outcome outcome) -> {
                boolean hasReservation = unresolved.values().stream().anyMatch(r ->
                        r.order.player.equals(player) && r.trip == old.trip);
                pouch = settle(pouch, player, pouch.revision(), outcome);
                check(pouch != old.pouch || hasReservation);
                trip = Math.incrementExact(trip);
            }
            case Market.Trade t -> {
                check(!orders.containsKey(player));
                market = Market.reserve(old,shop,t);
            }
            case Market.Resolve(UUID ref, Market.Result result) -> {
                var held = orders.get(player);
                check(held!=null && held.order.request.equals(ref) && !results.containsKey(new Ticket(player,ref)));
                market = Market.resolve(a,held,result);
            }
            case Sell(Optional<Find> one) -> {
                var sale = one.isPresent() ? redeemOne(pouch, player, pouch.revision(), one.get())
                        : redeem(pouch, player, pouch.revision());
                check(sale.credits() > 0);
                credits = Math.addExact(credits, sale.credits());
                memory = memory.plus(sale.memory());
                pouch = sale.next();
            }
        }
        Account next = market!=null ? market : new Account(player, Math.incrementExact(a.revision()), credits, a.permits(), a.tiers(), memory);
        var receipt = new Receipt(order, a, next, old.trip, award);
        String row = Journal.encode(receipt);
        if (replay != null) check(row.equals(replay));
        else {
            int outstanding = 0;
            for (var held : orders.values()) {
                var open = held.order();
                if (!results.containsKey(new Ticket(open.player(),open.request()))) outstanding++;
            }
            if (order.action instanceof Market.Trade t && !t.before().equals("-")) outstanding++;
            if (order.action instanceof Market.Resolve) outstanding--;
            journal.requireSpace(row,outstanding);
            try {
                journal.append(row,outstanding);
            } catch (IOException | RuntimeException e) {
                failed = true;
                throw e;
            }
        }
        if (order.action instanceof Reserve(Box box, boolean witnessed)) {
            keys(player, box).forEach(key -> aliases.put(key, ticket));
            unresolved.put(ticket, receipt);
        } else if (order.action instanceof Confirm(UUID ref)) {
            unresolved.remove(new Ticket(player, ref));
        }
        if (order.action instanceof Market.Trade t && !t.before().equals("-")) orders.put(player,receipt);
        if (order.action instanceof Market.Resolve(UUID ref, Market.Result result)) {
            results.put(new Ticket(player,ref),receipt);
            if (result!=Market.Result.CONFLICT) orders.remove(player);
        }
        players.put(player, new State(next, pouch, trip));
        receipts.put(ticket, receipt);
        return receipt;
    }
}
