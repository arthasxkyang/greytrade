package greytrade;

import java.util.*;
import static greytrade.TradeRules.*;
import static greytrade.WorldLedger.check;

/** 只记录普通商品的数量。其他组件栈以摘要占位，不可用作材料或合并目标。 */
final class Market {
    static final String PERMIT = "greytrade:northern_permit";
    static final long PRICE = 4;
    static Catalog catalog(BundledCatalog data) {
        var offers = new TreeMap<String,Offer>();
        data.quotes().forEach((id,q) -> {
            if (q.kind()==BundledCatalog.Kind.GOODS && !id.equals(PERMIT))
                offers.put(id,new Offer(q.price(),q.count(),null));
        });
        return new Catalog(PRICE,data.membership(),offers,Map.of());
    }

    record Intent(long price, String key, int quantity) {
        TradeRules.Order operation() {
            if (key.equals(PERMIT)) {
                check(quantity==1);
                return new Permit();
            }
            if (!key.contains(":")) return new Upgrade(new Level(Weapon.valueOf(key),quantity));
            return new Buy(key,quantity);
        }
    }

    record Trade(Intent intent, String before, String after) implements WorldLedger.Action {}
    enum Result { COMMIT, CANCEL, CONFLICT }
    record Resolve(UUID ref, Result result) implements WorldLedger.Action {}

    static Map<String,Long> counts(String snapshot) {
        var result = new HashMap<String,Long>();
        var slots = snapshot.split(",",-1);
        check(slots.length==36);
        for (String slot : slots) {
            if (slot.equals("-") || slot.matches("#[a-f0-9]{64}")) continue;
            String[] pair = slot.split("=", -1);
            check(pair.length==2 && pair[0].matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            long count = Long.parseLong(pair[1]);
            check(count>0 && count<=99);
            result.merge(pair[0],count,Math::addExact);
        }
        return result;
    }

    static Plan quote(WorldLedger.State state, Catalog shop, Intent intent, String snapshot) {
        var a = state.account();
        // 容量由服务端在同一个逐槽副本中统一验证。
        var inv = new Inventory(snapshot.equals("-") ? Map.of() : counts(snapshot),Map.of(intent.key,Long.MAX_VALUE));
        return plan(a.owner(),a,state.pouch(),inv,shop,new Request(a.revision(),intent.price,intent.operation()));
    }

    static Account reserve(WorldLedger.State state, Catalog shop, Trade t) {
        var plan = quote(state,shop,t.intent,t.before);
        var next = plan.next();
        if (t.intent.operation() instanceof Permit) {
            check(t.before.equals("-") && t.after.equals("-"));
            return next;
        }
        check(next.revision()<Long.MAX_VALUE);
        var expected = counts(t.before);
        plan.take().forEach((id,n)->expected.merge(id,-n,Math::addExact));
        expected.values().removeIf(n->n==0);
        plan.give().forEach((id,n)->expected.merge(id,n,Math::addExact));
        check(expected.equals(counts(t.after)));
        var b = t.before.split(",");
        var a = t.after.split(",");
        for (int i=0;i<36;i++) {
            if (b[i].equals(a[i])) continue;
            String id = (b[i].equals("-") ? a[i] : b[i]).split("=")[0];
            check(plan.take().containsKey(id) || plan.give().containsKey(id));
            int from = b[i].equals("-") ? 0 : Integer.parseInt(b[i].split("=")[1]);
            int to = a[i].equals("-") ? 0 : Integer.parseInt(a[i].split("=")[1]);
            check(plan.take().containsKey(id) ? from>to : from<to);
            check((a[i].equals("-") || a[i].startsWith(id+"=")) && (b[i].equals("-") || b[i].startsWith(id+"=")));
        }
        return new Account(next.owner(),next.revision(),next.credits(),next.permits(),state.account().tiers(),next.memory());
    }

    static Account resolve(Account a, WorldLedger.Receipt held, Result result) {
        long g = a.credits(), permits = a.permits();
        var tiers = new EnumMap<>(a.tiers());
        var t = (Trade)held.order().action();
        if (result==Result.CANCEL) {
            g = Math.addExact(g,held.before().credits()-held.after().credits());
            permits = Math.addExact(permits,held.before().permits()-held.after().permits());
        } else if (result==Result.COMMIT && t.intent.operation() instanceof Upgrade(Level level)) {
            tiers.put(level.type(),level.tier());
        }
        return new Account(a.owner(),Math.incrementExact(a.revision()),g,permits,tiers,a.memory());
    }
}
