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
        return snapshot(p,slots,true);
    }

    private static String snapshot(ServerPlayer p, List<ItemStack> slots, boolean recognizeProducts) {
        var text = new StringJoiner(",");
        for (var stack : slots) {
            if (stack.isEmpty()) text.add("-");
            else if (stack.getComponentsPatch().isEmpty())
                text.add(BuiltInRegistries.ITEM.getKey(stack.getItem())+"="+stack.getCount());
            else {
                // 只将与标准样本完全一致的栈计入可合并数量，手改或已装弹的枪保留整栈摘要。
                String hash = digest(p,stack.copyWithCount(1));
                String key = recognizeProducts ? SAMPLE_IDS.get(hash) : null;
                if (key!=null && stack.getCount()<=SAMPLES.get(key).limit())
                    text.add("@"+key+"~"+hash+"="+stack.getCount());
                else text.add("#"+(stack.getCount()==1 ? hash : digest(p,stack)));
            }
        }
        return text.toString();
    }

    static void change(List<ItemStack> slots, ItemStack sample, long amount, boolean insert) {
        for (int pass=0;pass<2 && amount>0;pass++) {
            for (int i=0;i<slots.size() && amount>0;i++) {
                var stack = slots.get(i);
                boolean empty = stack.isEmpty();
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
        if (amount!=0) throw new IllegalArgumentException(insert ? "主背包空间不足" : "普通材料不足");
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
            var trade = (Trade)held.order().action();
            var marker = p.getPersistentData().getString(MARK);
            // S05 的未决交易把所有额外组件都按整栈记录，按原订单格式核对。
            boolean tagged = trade.before().contains("@") || trade.after().contains("@");
            var slots = snapshot(p,copy(p),tagged);
            // 旧版订单可能同时包含带标签的枪和仅以摘要记录的配件。
            if (tagged) {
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

    static int submit(WorldLedger book, ServerPlayer p, long rev, Intent intent) {
        UUID id = p.getUUID();
        if (!busy.add(id)) return 0;
        try {
            UUID ref = UUID.nameUUIDFromBytes(("trade/"+id+"/"+rev+"/"+intent).getBytes(UTF_8));
            var ticket = new Ticket(id,ref);
            var prior = book.receipt(ticket);
            if (prior!=null) {
                check(prior.order().action() instanceof Trade t && t.intent().equals(intent));
                if (intent.key().equals(PERMIT)) return report(p,prior);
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
            var plan = quote(state,book.shop,intent,before);
            plan.take().forEach((key,n)->change(slots,sample(key),n,false));
            plan.give().forEach((key,n)->change(slots,product(p,key),n,true));
            String after = snapshot(p,slots);
            save(p,"before/"+ref);
            if (!Trips.trading(p) || !before.equals(snapshot(p,copy(p)))) {
                tell(p,"背包或交易状态变化"); return 0;
            }
            book.submit(new Order(id,ref,rev,new Trade(intent,before,after)));
            var live = p.getInventory().items;
            var originals = new HashMap<Integer,ItemStack>();
            try {
                for (int i=0;i<36;i++) {
                    if (!ItemStack.matches(live.get(i),slots.get(i))) originals.put(i,live.set(i,slots.get(i)));
                }
                p.getInventory().setChanged();
                save(p,"after/"+ref);
                check(after.equals(snapshot(p,copy(p))));
            } catch (IOException | RuntimeException ex) {
                // 存档未验证时，不允许未确认的物品留在在线背包中。
                originals.forEach(live::set);
                p.getPersistentData().putString(MARK,"conflict/"+ref);
                p.getInventory().setChanged();
                finish(book,id,ref,Result.CONFLICT);
                p.inventoryMenu.broadcastChanges();
                throw ex;
            }
            var receipt = finish(book,id,ref,Result.COMMIT);
            p.inventoryMenu.broadcastChanges();
            return report(p,receipt);
        } catch (TradeRules.Denied ex) {
            tell(p,switch (ex.reason) {
                case STALE_PRICE -> "报价已过期";
                case LOCKED -> "尚未解锁该枪械档位";
                case WRONG_TIER -> "仅可升级本线下一档";
                case NO_PERMIT -> "缺少绑定许可";
                case NO_MEMORY -> "指定颜色的外部记忆不足";
                case NO_CREDITS -> "G 不足";
                case MISSING_ITEMS -> "主背包普通铁锭或钻石不足";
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
