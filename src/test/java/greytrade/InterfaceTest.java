package greytrade;

import java.util.*;
import static greytrade.Counter.*;

public class InterfaceTest {
    public static void main(String[] args) throws Exception {
        var data=BundledCatalog.load();
        var id=UUID.randomUUID();
        var a=TradeRules.Account.initial(id);
        var rows=list(data,descriptions(),new WorldLedger.State(a,FindRules.Pouch.empty(id),0));
        assert rows.size()==421 : rows.size();
        assert rows.stream().filter(r->r.matches("配件","",a,false)).count()==126;
        assert rows.stream().filter(r->r.matches("枪械","起装 手枪",a,false)).count()>0;
        assert rows.stream().noneMatch(r->r.matches("配件","",a,true));
        var c=new Counter();
        var o=new Offer(rows.getFirst(),3,4,"","test");
        assert c.consume(c.issue(o,0),1,3,4)==null;
        c.ready=true;
        var token=c.issue(o,0);
        assert c.consume(token+"|1|0",1,3,4)==null;
        assert c.consume(token,2,3,4)==o;
        assert c.consume(token,3,3,4)==null;
        assert c.consume(c.issue(o,0),1,4,4)==null;
        assert c.consume(c.issue(o,0),1,3,5)==null;
        assert c.consume(c.issue(o,0),30001,3,4)==null;
        for (int i=0;i<10;i++) assert c.allow(50);
        assert !c.allow(60) && c.allow(1050);
        for (int scale : List.of(2,3,4)) {
            int h=960/scale;
            assert 90+capacity(h)*21<=h-33;
        }
        for (int target : List.of(9,10,6)) {
            var used=new HashSet<>(Set.of(4,5,8));
            assert location(used,target)==target;
            used.add(target);
            assert !used.contains(location(used,target));
        }
        System.out.println("S08 目录、查询、限流、确认号、布局计算通过");
    }
}
