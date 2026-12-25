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
    sealed interface Action permits Reserve, Confirm, Finish, Deliver, Sell, Dispatch, Land, Recall, Expire, InventoryChange, Market.Resolve {}
    sealed interface InventoryChange extends Action permits Market.Trade, PickupAction, FindTransfer {
        String before();
        String after();
    }
    record Reserve(Box box, boolean witnessed) implements Action {
        Reserve(Box box) { this(box, false); }
    }
    record Confirm(UUID reservation) implements Action {}
    record Finish(Outcome outcome) implements Action {}
    record Deliver() implements Action {}
    record Sell(Optional<Find> one) implements Action {}
    record Dispatch(String dimension,int x,int y,int z,long start,int duration,String style) implements Action {
        Dispatch {
            check(dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && dimension.length()<=256);
            check(start>=0 && duration>0 && start<=Long.MAX_VALUE-duration);
            check("terrain".equals(style) ? duration==DropPath.DURATION : Set.of("chute","plane","beacon").contains(style));
        }
    }
    record Land(UUID flightId,double actualY,long touchdownTick) implements Action {}
    record Recall(UUID flightId,long now) implements Action {}
    record Expire(UUID flightId,long now) implements Action {}
    /** 旧 collect 行只记录购买者本人的背包。新 pickup 行另存购买者和实际领取时刻。 */
    record Collect(UUID flightId,String before,String after) implements PickupAction {}
    record Pickup(UUID owner,UUID flightId,long now,String before,String after) implements PickupAction {}
    sealed interface PickupAction extends InventoryChange permits Collect, Pickup {
        UUID flightId();
        default UUID buyer(UUID actor) { return this instanceof Pickup p ? p.owner : actor; }

        default Map<String,Long> received() {
            check(!before().equals(after()));
            // 先逐槽验证物品 ID、组件摘要、数量及堆叠上限，包括没有发生变化的槽。
            Market.counts(before());
            Market.counts(after());
            String[] from=before().split(","), to=after().split(",");
            var moved=new HashMap<String,Long>();
            for (int i=0;i<36;i++) {
                if (from[i].equals(to[i])) continue;
                check(to[i].startsWith("@"));
                String key=to[i].substring(1,to[i].indexOf('~'));
                int split=to[i].indexOf('=')+1;
                check(from[i].equals("-") || from[i].startsWith(to[i].substring(0,split)));
                int previous=from[i].equals("-") ? 0 : Integer.parseInt(from[i].substring(split));
                long added=Long.parseLong(to[i].substring(split))-previous;
                check(added>0);
                moved.merge(key,added,Math::addExact);
            }
            return Map.copyOf(moved);
        }
    }

    /** y 始终为呼叫时高度。旧箱按固定时长落地，新箱只认地形碰撞写入的落点与游戏刻。 */
    record Flight(UUID id,String dimension,int x,int y,int z,long start,int duration,String style,Map<String,Long> items,
                  double groundY,long landedAt) {
        Flight(UUID id,String dimension,int x,int y,int z,long start,int duration,String style,Map<String,Long> items) {
            this(id,dimension,x,y,z,start,duration,style,items,y,"terrain".equals(style) ? -1 : start+duration);
        }
        Flight {
            check(!items.isEmpty());
            items=Map.copyOf(items);
        }
        boolean terrain() { return "terrain".equals(style); }
        boolean landed(long now) { return landedAt>=0 && now>=landedAt; }
        long expiresAt() { return landedAt<0 ? Long.MAX_VALUE : Math.min(landedAt,Long.MAX_VALUE-6000)+6000; }
        boolean expired(long now) { return landedAt>=0 && now>=expiresAt(); }
        private boolean airborne(UUID flightId,long now) {
            return terrain() && id.equals(flightId) && landedAt<0 && now>=start;
        }
        private boolean canLand(Land l) {
            if (!airborne(l.flightId,l.touchdownTick) || !Double.isFinite(l.actualY)) return false;
            double top=(double)y+DropPath.HEIGHT;
            double lowest=DropPath.bottom(y,l.touchdownTick-start);
            return l.actualY<=top && l.actualY>=Integer.MIN_VALUE && l.actualY>=lowest;
        }
        private Flight touchdown(Land l) {
            check(canLand(l));
            return new Flight(id,dimension,x,y,z,start,duration,style,items,l.actualY,l.touchdownTick);
        }
        Flight remainder(PickupAction claim) {
            check(id.equals(claim.flightId()));
            var left=new HashMap<>(items);
            claim.received().forEach((key,added)->{
                long available=left.getOrDefault(key,0L);
                check(added<=available);
                if (added==available) left.remove(key);
                else left.put(key,available-added);
            });
            return left.isEmpty() ? null : new Flight(id,dimension,x,y,z,start,duration,style,left,groundY,landedAt);
        }
    }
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
    // 仅追踪已交货行程中尚待确认的预记。重启随日志重建，确认后移除。
    private final Set<Ticket> deferredPayments = new HashSet<>();
    private boolean failed;
    final TradeRules.Catalog shop;
    final SupplyPrices prices;
    private final BundledCatalog base;
    private record Edition(SupplyPrices prices, TradeRules.Catalog shop) {}
    private final Map<Long,Edition> history = new HashMap<>();
    private final Map<UUID,Receipt> orders = new HashMap<>();
    private final Map<Ticket,Receipt> results = new HashMap<>();
    private final Map<UUID,Map<String,Long>> cargoHeld = new HashMap<>();
    private final Map<UUID,Map<String,Long>> crates = new HashMap<>();
    private final Map<UUID,Flight> flights = new HashMap<>();
    // 锁按原箱的购买者索引，值是领取者的存档订单。同一人可同时有自有箱和另一箱的领取单。
    private final Map<UUID,Ticket> pickupLocks = new HashMap<>();
    private final Set<Ticket> expiredPickups = new HashSet<>();
    synchronized Map<String,Long> crate(UUID id) { return crates.getOrDefault(id,Map.of()); }
    synchronized Flight flight(UUID player) { return flights.get(player); }
    synchronized Map<UUID,Flight> flights() { return Map.copyOf(flights); }
    synchronized boolean flightLocked(UUID owner) { return pickupLocks.containsKey(owner); }
    synchronized boolean land(UUID owner,UUID flightId,double actualY,long touchdownTick) throws IOException {
        var current=flight(owner);
        var landing=new Land(flightId,actualY,touchdownTick);
        if (current==null || !current.canLand(landing)) return false;
        submit(new Order(owner,UUID.randomUUID(),state(owner).account.revision(),landing));
        return true;
    }
    synchronized boolean recall(UUID owner,UUID flightId,long now) throws IOException {
        var current=flight(owner);
        if (current==null || !current.airborne(flightId,now)) return false;
        submit(new Order(owner,UUID.randomUUID(),state(owner).account.revision(),new Recall(flightId,now)));
        return true;
    }
    synchronized boolean expire(UUID owner,UUID flightId,long now) throws IOException {
        var current=flight(owner);
        if (current==null || !current.id.equals(flightId) || !current.expired(now)) return false;
        submit(new Order(owner,UUID.randomUUID(),state(owner).account.revision(),new Expire(flightId,now)));
        return true;
    }
    synchronized Receipt dispatch(UUID player,UUID request,long revision,String dimension,
                                  int x,int y,int z,long start,int duration,String style) throws IOException {
        return submit(new Order(player,request,revision,new Dispatch(dimension,x,y,z,start,duration,style)));
    }
    synchronized Receipt outstanding(UUID id) { return orders.get(id); }
    synchronized Receipt result(Ticket key) { return results.get(key); }

    WorldLedger(Path world, Catalog catalog) throws IOException {
        this(world,catalog,null);
    }

    WorldLedger(Path world, Catalog catalog, SupplyPrices prices) throws IOException {
        this.catalog = catalog;
        this.prices = prices;
        base = BundledCatalog.load();
        var legacy = Market.catalog(base);
        history.put(Market.PRICE,new Edition(null,legacy));
        shop = prices==null ? legacy : Market.catalog(prices);
        check(prices==null || prices.version()>Market.PRICE);
        journal = new Journal(world);
        for (String line : journal.rows()) {
            var order = Journal.parse(line);
            check(!receipts.containsKey(new Ticket(order.player, order.request)));
            apply(order, line);
        }
        // 有新版记录后拒绝退回旧写入模式。同一版本也必须对应完全一致的价表。
        check(prices!=null || history.size()==1);
        if (prices!=null && history.containsKey(prices.version()))
            check(history.get(prices.version()).prices.wire().equals(prices.wire()));
    }

    static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("账本记录、身份或修订无效");
    }

    synchronized State state(UUID player) {
        State current=players.get(player);
        return current==null ? new State(Account.initial(player), Pouch.empty(player), 1) : current;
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
            if (t.intent().price()!=shop.version()) throw new IllegalArgumentException("报价已过期，请刷新");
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
        Edition firstUse = null;
        Map<String,Long> incoming = Map.of();
        UUID owner=player;
        Flight flight = flights.get(owner);
        boolean unlock=false;
        Ticket carryOver=null;
        boolean save = false;
        switch (order.action) {
            case Reserve(Box box, boolean witnessed) -> {
                check(available(player, box));
                award = Objects.requireNonNull(catalog.rules().get(box.source)).draw(box.roll);
            }
            case Confirm(UUID ref) -> {
                var reservation = new Ticket(player,ref);
                var held = unresolved.get(reservation);
                check(held != null && held.trip <= trip);
                award = held.award;
                var discovered = new HashSet<>(pouch.discovered());
                discovered.add(award.id());
                if (deferredPayments.contains(reservation)) {
                    check(held.trip < trip);
                    credits = Math.addExact(credits,award.credits());
                    memory = memory.plus(award.reward(1));
                    pouch = new Pouch(player,Math.incrementExact(pouch.revision()),pouch.pending(),pouch.settled(),discovered);
                } else {
                    boolean ended = held.trip < trip;
                    var items = new HashMap<>(ended ? pouch.settled() : pouch.pending());
                    items.merge(award, 1L, Math::addExact);
                    pouch = new Pouch(player, Math.incrementExact(pouch.revision()),
                            ended ? pouch.pending() : items, ended ? items : pouch.settled(), discovered);
                }
            }
            case Deliver() -> {
                var paid = deliver(pouch,player,pouch.revision());
                credits = Math.addExact(credits,paid.credits());
                memory = memory.plus(paid.memory());
                pouch = paid.next();
                trip = Math.incrementExact(trip);
            }
            case Finish(Outcome outcome) -> {
                boolean hasReservation = unresolved.values().stream().anyMatch(r ->
                        r.order.player.equals(player) && r.trip == old.trip);
                pouch = settle(pouch, player, pouch.revision(), outcome);
                check(pouch != old.pouch || hasReservation);
                trip = Math.incrementExact(trip);
            }
            case Dispatch d -> {
                check(!orders.containsKey(player) && flight==null);
                flight=new Flight(order.request,d.dimension,d.x,d.y,d.z,d.start,d.duration,d.style,crate(player));
            }
            case Land l -> {
                check(flight!=null);
                flight=flight.touchdown(l);
            }
            case Recall r -> {
                check(flight!=null && flight.airborne(r.flightId,r.now) && !flightLocked(owner));
                incoming=flight.items;
                flight=null;
            }
            case Expire e -> {
                check(flight!=null && flight.id.equals(e.flightId) && flight.expired(e.now));
                var locked=pickupLocks.get(owner);
                if (locked!=null) {
                    var held=orders.get(locked.player);
                    check(held!=null && held.order.request.equals(locked.request));
                    var pending=(PickupAction)held.order.action;
                    check(owner.equals(pending.buyer(locked.player)));
                    // 只退无争议余货。尚未核实的背包增量等领取者重登，冲突单继续冻结。
                    flight=flight.remainder(pending);
                    if (!results.containsKey(locked)) carryOver=locked;
                    unlock=true;
                }
                if (flight!=null) incoming=flight.items;
                flight=null;
            }
            case PickupAction claim -> {
                owner=claim.buyer(player);
                flight=flights.get(owner);
                check(!orders.containsKey(player) && flight!=null && !flightLocked(owner) && a.revision()<Long.MAX_VALUE-1);
                if (claim instanceof Pickup p) check(flight.landed(p.now) && !flight.expired(p.now));
                else check(replay!=null && !flight.terrain());
                flight.remainder(claim);
                save=true;
            }
            case FindTransfer transfer -> {
                check(!orders.containsKey(player) && a.revision()<Long.MAX_VALUE-1);
                var moved = transfer.moved(catalog);
                // 写入玩家档前先验证余量及金额，实际扣减或付款只在存档确认后执行。
                if (transfer.grant()) pouch.granted(moved);
                else {
                    var sale = payout(pouch,moved);
                    Math.addExact(credits,sale.credits());
                    memory.plus(sale.memory());
                }
                save=true;
            }
            case Market.Trade t -> {
                check(!orders.containsKey(player));
                long version = t.intent().price();
                Edition edition = history.get(version);
                if (edition==null) {
                    var rates = replay==null ? prices : Journal.prices(replay,base);
                    check(rates!=null && rates.version()==version && version>Market.PRICE);
                    edition = new Edition(rates,replay==null ? shop : Market.catalog(rates));
                    firstUse = edition;
                }
                var reservation = Market.reserve(old,edition.shop,t,edition.prices);
                market = reservation.account();
                incoming = reservation.cargo();
                save = t.needsSave();
            }
            case Market.Resolve(UUID ref, Market.Result result) -> {
                var held = orders.get(player);
                check(held!=null && held.order.request.equals(ref) && !results.containsKey(new Ticket(player,ref)));
                if (held.order.action instanceof FindTransfer transfer) {
                    if (result==Market.Result.COMMIT) {
                        var moved = transfer.moved(catalog);
                        if (transfer.grant()) pouch = pouch.granted(moved);
                        else {
                            var sale = payout(pouch,moved);
                            credits = Math.addExact(credits,sale.credits());
                            memory = memory.plus(sale.memory());
                        }
                    }
                } else if (held.order.action instanceof PickupAction claim) {
                    owner=claim.buyer(player);
                    flight=flights.get(owner);
                    var key=new Ticket(player,ref);
                    if (expiredPickups.contains(key)) {
                        // 旧箱已消失，不能再动购买者新呼叫的箱子。撤销才补退原扣留部分。
                        if (result==Market.Result.CANCEL) incoming=claim.received();
                    } else {
                        check(key.equals(pickupLocks.get(owner)) && flight!=null && flight.id.equals(claim.flightId()));
                        if (result==Market.Result.COMMIT) flight=flight.remainder(claim);
                        unlock=result!=Market.Result.CONFLICT;
                    }
                } else {
                    market = Market.resolve(a,held,result);
                    if (result==Market.Result.COMMIT) incoming = cargoHeld.getOrDefault(player,Map.of());
                }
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
        Map<String,Long> nextCrate = null;
        if (!save && !incoming.isEmpty()) {
            var merged = new HashMap<>(crate(owner));
            incoming.forEach((key,n)->merged.merge(key,n,Math::addExact));
            nextCrate = Map.copyOf(merged);
        }
        String row = Journal.encode(receipt,firstUse==null ? null : firstUse.prices);
        if (replay != null) check(row.equals(replay));
        else {
            int outstanding = 0;
            for (var held : orders.values()) {
                var open = held.order();
                if (!results.containsKey(new Ticket(open.player(),open.request()))) outstanding++;
            }
            if (save) outstanding++;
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
            var reservation = new Ticket(player,ref);
            unresolved.remove(reservation);
            deferredPayments.remove(reservation);
        } else if (order.action instanceof Deliver) {
            unresolved.forEach((key,held)->{
                if (key.player.equals(player) && held.trip==old.trip) deferredPayments.add(key);
            });
        }
        if (firstUse!=null) history.put(firstUse.shop.version(),firstUse);
        if (order.action instanceof Dispatch) crates.remove(player);
        if (flight==null) flights.remove(owner);
        else flights.put(owner,flight);
        if (nextCrate!=null) crates.put(owner,nextCrate);
        if (unlock) pickupLocks.remove(owner);
        if (carryOver!=null) expiredPickups.add(carryOver);
        if (save) {
            orders.put(player,receipt);
            if (order.action instanceof PickupAction) pickupLocks.put(owner,ticket);
            if (!incoming.isEmpty()) cargoHeld.put(player,incoming);
        }
        if (order.action instanceof Market.Resolve(UUID ref, Market.Result result)) {
            cargoHeld.remove(player);
            var key=new Ticket(player,ref);
            expiredPickups.remove(key);
            results.put(key,receipt);
            if (result!=Market.Result.CONFLICT) orders.remove(player);
        }
        players.put(player, new State(next, pouch, trip));
        receipts.put(ticket, receipt);
        return receipt;
    }
}
