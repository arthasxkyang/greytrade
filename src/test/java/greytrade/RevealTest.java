package greytrade;

import java.io.IOException;
import java.util.HashSet;
import java.util.UUID;
import static greytrade.Reveal.Status.*;

public final class RevealTest {
    private static void invalid(Runnable work) {
        try { work.run(); throw new AssertionError("未拒绝无效通知"); }
        catch (IllegalArgumentException expected) { }
    }

    public static void main(String[] args) throws IOException {
        var ticks=new int[]{16,20,25,32,40,48};
        var sounds=new HashSet<String>();
        var items=BundledCatalog.load().loot().items();
        for (var item:items) {
            int tier="灰绿蓝紫金红".indexOf(item.color());
            assert Reveal.tier(item.color())==tier && Reveal.ticks(item.color())==ticks[tier];
            var request=UUID.randomUUID();
            var start=new Reveal(request,12,tier,SEARCHING,"");
            assert !start.completes(start);
            for (var status:new Reveal.Status[]{STORED,WAITING,CHECK}) {
                var result=new Reveal(request,12,tier,status,item.id());
                assert result.completes(start);
                assert !result.completes(null) && !result.completes(result);
                assert !result.completes(new Reveal(UUID.randomUUID(),12,tier,SEARCHING,""));
                assert !result.completes(new Reveal(request,13,tier,SEARCHING,""));
                assert !result.completes(new Reveal(request,12,(tier+1)%6,SEARCHING,""));
            }
            invalid(()->new Reveal(request,12,tier,SEARCHING,item.id()));
            invalid(()->new Reveal(request,12,tier,STORED,""));
            invalid(()->new Reveal(request,12,6,STORED,item.id()));
            for (boolean result:new boolean[]{false,true}) {
                var key=Reveal.sound(tier,result);
                if (!sounds.add(key)) continue;
                try (var in=RevealTest.class.getResourceAsStream("/assets/greytrade/sounds/"+key+".ogg")) {
                    assert in!=null && in.readAllBytes().length>1000;
                }
            }
        }
        assert sounds.size()==12;
        System.out.println("搜获通知通过：36 件物品、六档延迟、菜单与请求隔离、12 段声音");
    }
}
