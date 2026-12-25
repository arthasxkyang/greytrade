package greytrade;

import greytrade.mixin.PlayerSave;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import static greytrade.Market.*;
import static greytrade.WorldLedger.*;
import static greytrade.Trips.tell;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Checkout {
    private static final String MARK = "greytradeDelivery";
    private static final Set<UUID> busy = new HashSet<>();
    private static final Set<UUID> grantPaused = new HashSet<>();

    static void forget(UUID id) { grantPaused.remove(id); }
    static void clear() { grantPaused.clear(); }
    static boolean grantBlocked(WorldLedger book,UUID id) {
        return grantPaused.contains(id) || book.outstanding(id)!=null;
    }

    static ItemStack sample(String id) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                .orElseThrow(()->new IllegalArgumentException("当前未注册该商品"));
        var stack = new ItemStack(item);
        check(!stack.isEmpty() && id.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
        return stack;
    }

    private static boolean loaded() {
        return net.neoforged.fml.ModList.get().isLoaded("tacz");
    }

    static ItemStack product(ServerPlayer p, String key) {
        var quote = NORTH.get(key);
        if (quote==null && !TECH.containsKey(key)) return sample(key);
        if (loaded()) {
            try {
                var stack = quote==null ? North.attachment(key) : North.make(p,key,quote);
                check(SAMPLES.get(key).digest().equals(digest(p,stack)));
                return stack;
            }
            catch (RuntimeException | LinkageError ex) {
                throw new IllegalArgumentException("枪包未通过核验 "+key,ex);
            }
        }
        throw new IllegalArgumentException("未加载 TaCZ");
    }

    static boolean available(String id) {
        return id.equals(PERMIT) || BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id));
    }

    static List<ItemStack> copy(ServerPlayer p) {
        var list = p.getInventory().items.stream().map(ItemStack::copy).toList();
        check(list.size()==36);
        return new ArrayList<>(list);
    }

    private static String digest(ServerPlayer p, ItemStack stack) {
        return Journal.digest(stack.save(p.registryAccess()).toString().getBytes(UTF_8));
    }

    static String snapshot(ServerPlayer p, List<ItemStack> slots) {
        return snapshot(p,slots,true,false);
    }

    private static String snapshot(ServerPlayer p, List<ItemStack> slots, boolean recognizeProducts, boolean finds) {
        var text = new StringJoiner(",");
        for (var stack : slots) {
            if (stack.isEmpty()) text.add("-");
            else if (stack.getComponentsPatch().isEmpty())
                text.add(BuiltInRegistries.ITEM.getKey(stack.getItem())+"="+stack.getCount());
            else {
                // 只将与标准样本完全一致的栈计入可合并数量，手改或已装弹的枪保留整栈摘要。
                String hash = digest(p,stack.copyWithCount(1));
                String key = recognizeProducts ? SAMPLE_IDS.get(hash) : null;
                if (finds && FindItems.find(stack)!=null)
                    text.add("!"+FindItems.find(stack).id()+"~"+hash+"="+stack.getCount());
                else if (key!=null && stack.getCount()<=SAMPLES.get(key).limit())
                    text.add("@"+key+"~"+hash+"="+stack.getCount());
                else text.add("#"+(stack.getCount()==1 ? hash : digest(p,stack)));
            }
        }
        return text.toString();
    }

    static void change(List<ItemStack> slots, ItemStack sample, long amount, boolean insert) {
        if (move(slots,sample,amount,insert)!=0)
            throw new IllegalArgumentException(insert ? "主背包空间不足" : "普通材料不足");
    }

    private static long move(List<ItemStack> slots, ItemStack sample, long amount, boolean insert) {
        for (int pass=0;pass<2 && amount>0;pass++) {
            for (int i=0;i<slots.size() && amount>0;i++) {
                var stack = slots.get(i);
                boolean empty = stack.isEmpty();
                if (!insert && !empty && !stack.getComponentsPatch().isEmpty()) continue;
                if (empty!=(pass==1) || (empty && !insert)
                        || (!empty && !ItemStack.isSameItemSameComponents(stack,sample))) continue;
                int count = stack.getCount();
                int room = insert ? sample.getMaxStackSize()-count : count;
                check(room>=0);
                int n = (int)Math.min(room,amount);
                if (n>0) slots.set(i,sample.copyWithCount(insert ? count+n : count-n));
                amount -= n;
            }
        }
        return amount;
    }

    private static boolean diskMatches(ServerPlayer p, String marker) throws IOException {
        var path = p.getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(p.getUUID()+".dat");
        var nbt = NbtIo.readCompressed(path,NbtAccounter.create(64L<<20));
        return p.getUUID().equals(nbt.getUUID("UUID"))
                && marker.equals(nbt.getCompound("NeoForgeData").getString(MARK))
                && p.getInventory().save(new ListTag()).equals(nbt.get("Inventory"));
    }

    private static void save(ServerPlayer p, String marker) throws IOException {
        p.getPersistentData().putString(MARK,marker);
        ((PlayerSave)p.getServer().getPlayerList()).greytrade$save(p);
        if (!marker.equals(p.getPersistentData().getString(MARK)) || !diskMatches(p,marker)) throw new IOException("未能验证玩家存档");
    }

    private static Receipt finish(WorldLedger book, UUID player, UUID ref, Result result) throws IOException {
        return book.submit(new Order(player,UUID.randomUUID(),book.state(player).account().revision(),new Resolve(ref,result)));
    }

    static void recover(WorldLedger book, ServerPlayer p) {
        var id = p.getUUID();
        var held = book.outstanding(id);
        if (held==null || !busy.add(id)) return;
        var ref = held.order().request();
        try {
            if (book.result(new Ticket(id,ref))!=null) {
                tell(p,"交易证据冲突，已冻结待核 "+ref);
                return;
            }
            var trade = (InventoryChange)held.order().action();
            var marker = p.getPersistentData().getString(MARK);
            // S05 的未决交易把所有额外组件都按整栈记录，按原订单格式核对。
            boolean tagged = trade.before().contains("@") || trade.after().contains("@");
            var slots = snapshot(p,copy(p),tagged,trade instanceof FindTransfer);
            // 旧版订单可能同时包含带标签的枪和仅以摘要记录的配件。
            if (tagged && trade instanceof Trade old && old.intent().price()==PRICE) {
                var tokens = slots.split(",");
                var expected = (marker.equals("before/"+ref) ? trade.before() : trade.after()).split(",");
                for (int i=0;i<tokens.length;i++) {
                    if (tokens[i].startsWith("@") && expected[i].startsWith("#")) {
                        String key = tokens[i].substring(1,tokens[i].indexOf('~'));
                        if (TECH.containsKey(key)) tokens[i] = "#"+SAMPLES.get(key).digest();
                    }
                }
                slots = String.join(",",tokens);
            }
            Result result = Result.CONFLICT;
            if (diskMatches(p,marker)) {
                if (marker.equals("before/"+ref) && slots.equals(trade.before())) result = Result.CANCEL;
                if (marker.equals("after/"+ref) && slots.equals(trade.after())) result = Result.COMMIT;
            }
            report(p,finish(book,id,ref,result));
        } catch (IOException | RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("交易恢复失败",ex);
            tell(p,"无法核实存档，交易待核 "+ref);
        } finally { busy.remove(id); }
    }

    private static int report(ServerPlayer p, Receipt receipt) {
        var a = receipt.after();
        Result result = receipt.order().action() instanceof Resolve r ? r.result() : Result.COMMIT;
        String status = switch (result) {
            case CANCEL -> "已撤销预扣";
            case CONFLICT -> "证据冲突，冻结待核";
            case COMMIT -> "已成交";
        };
        tell(p,status+" · 当时修订 "+a.revision()+" · "+a.credits()+" G · 紫 "+a.memory().purple()+" 金 "+a.memory().gold()+" 红 "+a.memory().red()+" · 许可 "+a.permits()+" · "+a.tiers());
        return result==Result.COMMIT ? 1 : 0;
    }

    private static Flight landed(WorldLedger book,ServerPlayer p,UUID owner,UUID flightId) {
        var flight=book.flight(owner);
        var level=p.serverLevel();
        if (flight==null || !flight.id().equals(flightId))
            throw new IllegalArgumentException("空投箱已变更，请刷新清单");
        long now=level.getGameTime();
        if (flight.expired(now)) throw new IllegalArgumentException("空投箱已过期");
        if (book.flightLocked(owner)) throw new IllegalArgumentException("该空投箱有待核实的领取记录");
        if (!level.dimension().location().toString().equals(flight.dimension()) || !flight.landed(now))
            throw new IllegalArgumentException("请在空投箱落地后前往投放点领取");
        return flight;
    }

    static int collect(WorldLedger book,ServerPlayer p,UUID owner,UUID flightId) {
        UUID id=p.getUUID();
        if (!busy.add(id)) return 0;
        try {
            if (!Trips.trading(p)) { tell(p,"请脱战并关闭容器后再领取"); return 0; }
            if (book.outstanding(id)!=null) { tell(p,"有未决交易，请重登核对"); return 0; }
            var flight=landed(book,p,owner,flightId);
            long rev=book.state(id).account().revision();
            var ref=UUID.nameUUIDFromBytes(("pickup/"+id+"/"+owner+"/"+flightId+"/"+rev).getBytes(UTF_8));
            var slots=copy(p);
            var before=snapshot(p,slots);
            boolean unavailable=false;
            long granted=0;
            for (var entry:new TreeMap<>(flight.items()).entrySet()) {
                ItemStack stack;
                try { stack=product(p,entry.getKey()); }
                catch (IllegalArgumentException ex) {
                    // 枪包临时不可用时仍可领取其余通过核验的货物。
                    unavailable=true;
                    continue;
                }
                long count=entry.getValue();
                granted=Math.addExact(granted,count-move(slots,stack,count,true));
            }
            if (granted==0) {
                tell(p,unavailable ? "当前物品无法装入，请检查枪包和背包空间。货物仍在箱中。"
                        : "背包空间不足，货物仍在箱中。");
                return 0;
            }
            var claim=new Pickup(owner,flightId,p.serverLevel().getGameTime(),before,snapshot(p,slots));
            int done=transfer(book,p,new Order(id,ref,rev,claim),slots);
            if (done==1) tell(p,"已领取 "+granted+" 件，"+(book.flight(owner)==null ? "本箱已领完。" : "剩余货物保留在原箱中。"));
            return done;
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof IllegalArgumentException && book.outstanding(id)==null) tell(p,"未领取 · "+ex.getMessage());
            else {
                com.mojang.logging.LogUtils.getLogger().warn("空投领取中断",ex);
                tell(p,"领取中断，请重登核对");
            }
        } finally { busy.remove(id); }
        return 0;
    }

    static Map<FindRules.Find,Long> carried(List<ItemStack> slots) {
        var goods = new LinkedHashMap<FindRules.Find,Long>();
        for (var stack : slots) {
            var item = FindItems.find(stack);
            if (item!=null) goods.merge(item,(long)stack.getCount(),Math::addExact);
        }
        return goods;
    }

    private static boolean canGrant(ServerPlayer p) {
        return Trips.survival(p) && p.containerMenu.getCarried().isEmpty()
                && (p.containerMenu==p.inventoryMenu || p.containerMenu instanceof net.minecraft.world.inventory.ChestMenu);
    }

    /** 首开可以在箱子仍打开时入包。只修改玩家的 36 格，满包部分仍在原账本。 */
    static int grant(WorldLedger book,ServerPlayer p) {
        var id = p.getUUID();
        if (!canGrant(p) || grantBlocked(book,id) || !busy.add(id)) return 0;
        try {
            var state = book.state(id);
            var waiting = state.pouch().waiting();
            if (waiting.isEmpty()) return 0;
            var slots = copy(p);
            int added = 0;
            for (var item : book.prices.data().loot().items()) {
                long count = waiting.getOrDefault(item,0L);
                if (count>0) added+=Math.toIntExact(count-move(slots,FindItems.stack(item,1),count,true));
            }
            if (added==0) return 0;
            var action = new FindTransfer(true,snapshot(p,copy(p),true,true),snapshot(p,slots,true,true));
            var order = new Order(id,UUID.randomUUID(),state.account().revision(),action);
            return transfer(book,p,order,slots)==1 ? added : 0;
        } catch (IOException | RuntimeException ex) {
            // 持久化错误和正常满包区分处理，避免每秒重写问题存档。
            grantPaused.add(id);
            com.mojang.logging.LogUtils.getLogger().error("搜获物入包中断",ex);
            tell(p,"搜获物入包未确认，请重登核对背包与 /cargo");
            return 0;
        } finally { busy.remove(id); }
    }

    /** 预览与成交按同一顺序取货。物品的来源、原主人和显示名均不决定回收价。 */
    static FindTransfer removeFinds(ServerPlayer p, List<ItemStack> slots, String key) {
        String before = snapshot(p,slots,true,true);
        boolean all = key.equals("all");
        boolean found = false;
        for (int i=0;i<slots.size();i++) {
            var stack = slots.get(i);
            var item = FindItems.find(stack);
            if (item==null || !all && !item.id().equals(key)) continue;
            found = true;
            slots.set(i,all || stack.getCount()==1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount()-1));
            if (!all) break;
        }
        if (!found) throw new IllegalArgumentException("背包里没有可回收的搜获物");
        return new FindTransfer(false,before,snapshot(p,slots,true,true));
    }

    static int salvage(WorldLedger book,ServerPlayer p,long revision,String key) {
        var id=p.getUUID();
        if (!busy.add(id)) return 0;
        try {
            var ref=UUID.nameUUIDFromBytes(("sell/"+id+"/"+revision+"/"+key).getBytes(UTF_8));
            var ticket=new Ticket(id,ref);
            var prior=book.receipt(ticket);
            if (prior!=null) {
                if (prior.order().action() instanceof Sell) return report(p,prior);
                check(prior.order().action() instanceof FindTransfer t && !t.grant());
                var result=book.result(ticket);
                if (result==null) { tell(p,"回收待核，请重登核对"); return 0; }
                return report(p,result);
            }
            if (!Trips.trading(p)) { tell(p,"请脱战 15 秒，关闭容器并清空鼠标持物后回收"); return 0; }
            if (book.outstanding(id)!=null) { tell(p,"有未决交易，请重登核对"); return 0; }
            if (book.state(id).account().revision()!=revision) { tell(p,"货单已变化，请查看 /cargo"); return 0; }
            var slots=copy(p);
            var action=removeFinds(p,slots,key.equals("all") ? key : "greytrade:find/"+key);
            return transfer(book,p,new Order(id,ref,revision,action),slots);
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof IllegalArgumentException && book.outstanding(id)==null) tell(p,"未回收 · "+ex.getMessage());
            else {
                com.mojang.logging.LogUtils.getLogger().warn("搜获物回收中断",ex);
                tell(p,"回收未确认，请重登核对");
            }
            return 0;
        } finally { busy.remove(id); }
    }

    /** 领取和交易共用存档核验流程。落盘前不动在线背包，提交成功前不减少箱内物品。 */
    private static int transfer(WorldLedger book,ServerPlayer p,Order order,List<ItemStack> slots) throws IOException {
        var id=p.getUUID();
        var ref=order.request();
        var action=(InventoryChange)order.action();
        boolean finds=action instanceof FindTransfer;
        boolean grant=action instanceof FindTransfer t && t.grant();
        check(order.player().equals(id) && book.receipt(new Ticket(id,ref))==null);
        save(p,"before/"+ref);
        if (!(grant ? canGrant(p) : Trips.trading(p)) || !action.before().equals(snapshot(p,copy(p),true,finds))) {
            tell(p,"背包或交易状态变化"); return 0;
        }
        if (action instanceof Pickup claim) landed(book,p,claim.owner(),claim.flightId());
        book.submit(order);
        var live = p.getInventory().items;
        var originals = new HashMap<Integer,ItemStack>();
        try {
            for (int i=0;i<36;i++) {
                if (!ItemStack.matches(live.get(i),slots.get(i))) originals.put(i,live.set(i,slots.get(i)));
            }
            p.getInventory().setChanged();
            save(p,"after/"+ref);
            check(action.after().equals(snapshot(p,copy(p),true,finds)));
        } catch (IOException | RuntimeException ex) {
            // 存档未验证时，不允许未确认的物品留在在线背包中。
            originals.forEach(live::set);
            p.getPersistentData().putString(MARK,"conflict/"+ref);
            p.getInventory().setChanged();
            finish(book,id,ref,Result.CONFLICT);
            p.containerMenu.broadcastChanges();
            throw ex;
        }
        var receipt=finish(book,id,ref,Result.COMMIT);
        p.containerMenu.broadcastChanges();
        if (grant) return 1;
        if (finds) {
            tell(p,"格雷回收 · +"+(receipt.after().credits()-receipt.before().credits())+" G · 余额 "+Trips.wallet(receipt.after()));
            return 1;
        }
        return report(p,receipt);
    }

    static int submit(WorldLedger book, ServerPlayer p, long rev, Intent intent) {
        UUID id = p.getUUID();
        if (!busy.add(id)) return 0;
        try {
            UUID ref = UUID.nameUUIDFromBytes(("trade/"+id+"/"+rev+"/"+intent.fingerprint()).getBytes(UTF_8));
            var ticket = new Ticket(id,ref);
            var prior = book.receipt(ticket);
            if (prior!=null) {
                check(prior.order().action() instanceof Trade t && t.intent().equals(intent));
                if (!((Trade)prior.order().action()).needsSave()) return report(p,prior);
                var result = book.result(ticket);
                if (result==null) { tell(p,"原单待核 "+ref); return 0; }
                return report(p,result);
            }
            if (!Trips.trading(p)) { tell(p,"请脱战并关闭容器后再交易"); return 0; }
            if (book.outstanding(id)!=null) { tell(p,"有未决交易，请重登核对"); return 0; }
            var state = book.state(id);
            if (state.account().revision()!=rev) { tell(p,"账户已变化，请查看 /cargo"); return 0; }
            if (intent.key().equals(PERMIT))
                return report(p,book.submit(new Order(id,ref,rev,new Trade(intent,"-","-"))));
            var part = TECH.get(intent.key());
            if (part!=null && part.status()!=Status.OPEN) throw new IllegalArgumentException("该配件暂停供应");
            var slots = copy(p);
            String before = snapshot(p,slots);
            var plan = quote(state,book.shop,intent,before,book.prices);
            plan.take().forEach((key,n)->change(slots,sample(key),n,false));
            boolean ship = airdrop(intent);
            plan.give().forEach((key,n)->{
                var stack = product(p,key);
                if (!ship) change(slots,stack,n,true);
            });
            if (ship && plan.take().isEmpty()) {
                // 不改背包时余额和待投放物品同单落盘。混合支付仍保留缺料快照供重放。
                String evidence = intent.payment().equals("g") ? "-" : before;
                return report(p,book.submit(new Order(id,ref,rev,new Trade(intent,evidence,evidence))));
            }
            String after = snapshot(p,slots);
            return transfer(book,p,new Order(id,ref,rev,new Trade(intent,before,after)),slots);
        } catch (TradeRules.Denied ex) {
            tell(p,switch (ex.reason) {
                case STALE_PRICE -> "报价已过期";
                case LOCKED -> "尚未解锁该枪械档位";
                case WRONG_TIER -> "仅可升级本线下一档";
                case NO_PERMIT -> "缺少绑定许可";
                case NO_MEMORY -> "指定颜色的外部记忆不足";
                case NO_CREDITS -> "G 不足";
                case MISSING_ITEMS -> "主背包中的普通材料不足";
                default -> "交易条件不符 "+ex.reason;
            });
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof IllegalArgumentException && book.outstanding(id)==null) tell(p,"未成交 · "+ex.getMessage());
            else {
                com.mojang.logging.LogUtils.getLogger().warn("交易中断",ex);
                tell(p,"交易中断，请重登核对");
            }
        } finally { busy.remove(id); }
        return 0;
    }
}
