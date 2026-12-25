package greytrade;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 开始时只给动画档位。名称、图标和回收价在服务端确认后才按物品 ID 查表。 */
record Reveal(UUID request, int menuId, int tier, Status status, String itemId) {
    enum Status {
        SEARCHING("搜寻中"), STORED("已放入背包"), WAITING("待入包"), CHECK("待重登核对");
        final String label;
        Status(String label) { this.label=label; }
    }

    private record Grade(String color, String key, int ticks) {}
    private static final List<Grade> GRADES=List.of(
            new Grade("灰","gray",16), new Grade("绿","green",20), new Grade("蓝","blue",25),
            new Grade("紫","purple",32), new Grade("金","gold",40), new Grade("红","red",48));

    Reveal {
        Objects.requireNonNull(request);
        Objects.requireNonNull(status);
        if (menuId<=0 || tier<0 || tier>=GRADES.size() ||
                (status==Status.SEARCHING ? !itemId.isEmpty() : !itemId.matches("greytrade:find/[a-z0-9_]+")))
            throw new IllegalArgumentException("搜获通知无效");
    }

    static int tier(String color) {
        for (int i=0;i<GRADES.size();i++) if (color(i).equals(color)) return i;
        throw new IllegalArgumentException("未知搜获品质");
    }
    static int ticks(String color) { return ticks(tier(color)); }
    static int ticks(int tier) { return GRADES.get(tier).ticks(); }
    static String color(int tier) { return GRADES.get(tier).color(); }
    static String sound(int tier, boolean result) {
        return (result ? "reveal_" : "search_")+GRADES.get(tier).key();
    }
    boolean completes(Reveal start) {
        return start!=null && start.status==Status.SEARCHING && status!=Status.SEARCHING
                && menuId==start.menuId && request.equals(start.request) && tier==start.tier;
    }
}
