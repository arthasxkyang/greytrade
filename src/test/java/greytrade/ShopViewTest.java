package greytrade;

import java.util.HashSet;
import java.util.List;
import static greytrade.ShopCatalog.get;

/** 在已同步和等待同步两种状态下验证本地筛选，浏览商品不应发出任何交易。 */
public final class ShopViewTest {
    private static ShopLink account() {
        return new ShopLink((id, body) -> { throw new AssertionError("浏览触发请求 " + body); });
    }

    private static void cargo() {
        var link = account();
        var view = new ShopView(link, 0);
        assert view.items.isEmpty() && view.selected == null && !view.back();
        var sold = get("greytrade:find/recorder");
        var pending = get("greytrade:find/flask");
        link.sell.put(sold.id(), 3L);
        link.trip.put(pending.id(), 2L);
        link.seen.add(sold.id());
        link.seen.add(pending.id());
        link.revision++;
        view.update();
        assert view.revision == link.revision && view.items.equals(List.of(pending,sold));
        assert view.tripSize==1 && !view.s.old && view.selected==pending && view.trip.count()==2 && view.old.credits()==960;
        assert view.price(sold) == 320 && view.orderKey(sold).equals(sold.id());
        view.choose(1);
        link.trip.put(sold.id(), 1L);
        view.update();
        assert view.s.old && view.index()==2 && view.old.count()==3 && view.trip.count()==3;
        view.s.query=sold.id();
        view.filter();
        assert view.items.equals(List.of(sold,sold)) && view.s.old && view.index()==1 && !view.hidden();
        view.choose(0);
        assert !view.s.old && view.hidden() && view.index()==0;
        view.clearCargoFilters();
        assert !view.hidden() && view.items.size()==3 && view.selected==sold && !view.s.old;
        assert List.of(ShopView.TABS[0]).equals(List.of("回收","供货","图鉴"));
        view.tab(2);
        assert view.items.size() == 36;
        view.s.afford = true;
        view.filter();
        assert view.items.size() == 2 && view.items.containsAll(List.of(sold, pending));
        view.tab(0);
        link.sell.clear();link.trip.clear();
        view.update();
        assert view.items.isEmpty() && view.selected == null;
        view.tab(1);
        assert view.categories().contains("许可");
        view.s.category = "许可";
        view.filter();
        assert view.items.equals(List.of(get(ShopView.PERMIT)));
        assert view.price(view.selected) == 300;
    }

    private static void weapons() {
        var link = account();
        var view = new ShopView(link, 1);
        var ak = get("tacz:ak47");
        var ammo = get(ak.ammo());
        assert view.selected == ak && view.items.size() == 25;
        assert ShopView.search(ak, "ak-M 7.62x39mm T2") && !ShopView.search(ak, "AKM T3");
        assert ShopView.search(ammo, "AKM") && ShopView.key("重型武器").equals("RPG");
        link.balance = 300;
        assert view.level(ak) < 0 && !view.possible(ak) && !view.possible(ammo);
        link.levels.put("RIFLE", 0);
        link.levels.put("MG", 0);
        assert view.locked(ak) && view.locked(ammo);
        link.levels.put("RIFLE", 3);
        assert view.locked(ak) && !view.locked(ammo) && view.possible(ammo);
        link.levels.put("RIFLE", 2);
        assert view.possible(ak) && view.price(ak) == 296 && view.orderKey(ak).equals(ak.id());
        view.s.kit = true;
        view.s.afford = true;
        view.filter();
        assert !view.items.contains(ak) && view.price(ak) == 348 && view.orderKey(ak).equals("kit:tacz/ak47");
        link.balance = 348;
        view.s.sort = 1;
        view.filter();
        assert view.items.contains(ak) && view.items.stream().allMatch(i -> view.price(i) <= 348 && view.owns(i));
        for (int i = 1; i < view.items.size(); i++)
            assert view.price(view.items.get(i - 1)) <= view.price(view.items.get(i));
        view.tab(1);
        view.s.category = "机枪";
        view.filter();
        assert view.items.contains(ammo) && !view.s.kit && view.orderKey(ammo).equals("tacz:762x39");
        view.tab(3);
        assert view.items.size() == 9 && view.items.stream().noneMatch(view::possible);
    }

    private static void parts() {
        var link = account();
        link.balance = 10000;
        var view = new ShopView(link, 2);
        assert view.items.size() == 126;
        var scope = get("tacz:scope_acog_ta31");
        link.red = link.gold = 1;
        assert !view.possible(scope);
        link.purple = 1;
        assert view.possible(scope);
        view.s.afford = true;
        view.filter();
        assert view.items.size() == 112 && view.items.stream().allMatch(ShopCatalog.Item::available);
        view.tab(6);
        assert view.items.stream().filter(i -> i.category().equals("弹药改装")).count() == 5;
        var ak = get("tacz:ak47");
        view.tab(0);
        view.s.fit = ak.id();
        view.filter();
        assert view.items.size() == 55 && new HashSet<>(view.items).equals(new HashSet<>(ShopView.fitting(ak)));
        view.tab(1);
        view.s.category = "T2";
        view.s.query = "TA31 AKM";
        view.filter();
        assert view.s.fit.equals(ak.id()) && view.items.contains(scope);
        assert view.items.stream().allMatch(i -> i.slot().equals("瞄具") && i.tier().equals("T2"));
        view.star(scope);
        view.s.favorites = true;
        view.filter();
        view.store(1);
        view.store(2);
        assert view.items.equals(List.of(scope)) && view.s.query.equals("TA31 AKM");
        view.star(scope);
        assert view.items.isEmpty() && view.selected == null;
    }

    private static void history() {
        var link = account();
        link.levels.put("PISTOL", 2);
        var view = new ShopView(link, 1);
        var gun = get("tacz:deagle");
        view.s.category = "手枪";
        view.s.query = "T1";
        view.filter();
        assert view.items.contains(gun);
        view.choose(gun);
        view.s.scroll = 1;
        view.s.pin = gun.id();
        view.member(gun);
        var offer = get("PISTOL:1");
        assert view.selected == offer && view.backTitle().equals("返回枪械") && !view.possible(offer);
        link.iron = offer.iron();
        link.diamond = offer.diamond();
        assert !view.possible(offer);
        view.jump(0, 1, ShopView.PERMIT, "许可", "", "");
        assert view.selected.id().equals(ShopView.PERMIT) && view.backTitle().equals("返回北方兵器");
        link.permits = 1;
        assert view.back() && view.selected == offer && view.possible(offer);
        link.levels.put("PISTOL", 1);
        assert view.owns(offer) && !view.possible(offer);
        assert view.back() && view.selected == gun && view.s.category.equals("手枪") && view.s.query.equals("T1");
        assert view.s.scroll == 1 && view.s.pin.equals(gun.id()) && !view.locked(gun) && !view.back();
        view.store(0);
        assert view.s.tab == 0 && view.items.isEmpty();
    }

    public static void main(String[] args) {
        cargo();
        weapons();
        parts();
        history();
        System.out.println("三店货单、报价、适配、搜索收藏、会员与跨店返回通过");
    }
}
