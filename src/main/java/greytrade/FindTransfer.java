package greytrade;

import java.util.*;
import static greytrade.FindRules.*;
import static greytrade.WorldLedger.check;

/** 从两份背包快照逐槽还原实物增减。改名物保留单件组件摘要，成交价格只认注册 ID。 */
record FindTransfer(boolean grant, String before, String after) implements WorldLedger.InventoryChange {
    private static String[] slots(String snapshot) {
        String[] tokens = snapshot.split(",",-1);
        var plain = new StringJoiner(",");
        for (String token : tokens) {
            if (token.startsWith("!")) {
                check(token.matches("!greytrade:find/[a-z0-9_./-]+~[a-f0-9]{64}=[1-9][0-9]?"));
                plain.add(token.substring(1,token.indexOf('~'))+token.substring(token.indexOf('=')));
            } else plain.add(token);
        }
        Market.counts(plain.toString());
        return tokens;
    }

    private static int quantity(String token) {
        var number = token.substring(token.indexOf('=')+1);
        int count = Integer.parseInt(number);
        check(count>0 && count<=64 && number.equals(Integer.toString(count)));
        return count;
    }

    Map<Find,Long> moved(Catalog catalog) {
        var smaller = slots(grant ? before : after);
        var larger = slots(grant ? after : before);
        var result = new HashMap<Find,Long>();
        for (int i=0;i<36;i++) {
            String high=larger[i], low=smaller[i];
            if (high.equals(low)) continue;
            check(high.startsWith("greytrade:find/") || !grant && high.startsWith("!greytrade:find/"));
            int sep=high.indexOf('=');
            String id=high.startsWith("!") ? high.substring(1,high.indexOf('~')) : high.substring(0,sep);
            var find=catalog.items().stream().filter(f->f.id().equals(id)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("未知搜获物"));
            check(low.equals("-") || low.startsWith(high.substring(0,sep+1)));
            long count=quantity(high)-(low.equals("-") ? 0 : quantity(low));
            check(count>0);
            result.merge(find,count,Math::addExact);
        }
        check(!result.isEmpty());
        return Map.copyOf(result);
    }
}
