package greytrade;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import greytrade.Counter.Page;
import greytrade.WorldLedger.Flight;

/** 呼叫时只锁定水平位置，服务端检测触地后才允许领取。展示不影响库存。 */
final class DropService {
    private DropService() {}
    private static final Map<UUID,DropView> active=new HashMap<>();

    private static final int RANGE=96;
    private static final Map<UUID,Descent> descending=new HashMap<>();
    private static final class Descent {
        final UUID id;
        long checked, retryAt;
        Descent(UUID id) { this.id=id; }
    }
    private static void hide(UUID owner) {
        var scene=active.remove(owner);
        if (scene!=null) scene.close();
    }
    static void remove(ServerPlayer p) {
        active.values().removeIf(view->{
            view.remove(p);
            if (!view.empty()) return false;
            view.close();
            return true;
        });
    }
    static void clear() {
        active.values().forEach(DropView::close);
        active.clear();
        descending.clear();
    }
    private static void expire(MinecraftServer server,UUID owner,Flight f,long now) {
        hide(owner);
        try {
            if (!Trips.book.expire(owner,f.id(),now)) return;
            var buyer=server.getPlayerList().getPlayer(owner);
            if (buyer!=null) Trips.tell(buyer,"空投箱已超时，未领取的货物已退回待投放清单。");
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().error("空投超时退回未确认，原箱已停止领取，请核查账本",ex);
        }
    }

    static void tick(MinecraftServer server) {
        if (Trips.book!=null) update(server,server.getPlayerList().getPlayers());
    }
    // 没有观众也检查已加载区块。只持有上次检查的进度，不为投放加载或保留区块。
    private static Flight descend(MinecraftServer server,ServerLevel level,UUID owner,Flight f,long now) {
        var path=descending.get(owner);
        if (path==null || !path.id.equals(f.id())) {
            path=new Descent(f.id());
            descending.put(owner,path);
        }
        if (now<path.retryAt) return null;
        long elapsed=Math.max(0,now-f.start());
        int min=level.getMinBuildHeight();
        var chunk=level.getChunkSource().getChunkNow(f.x()>>4,f.z()>>4);
        try {
            if (chunk==null) {
                hide(owner);
                // 长期无人加载且早已越过世界底部时兜底退回。卸载本身不算落地。
                long bottomTick=(long)(f.y()+DropPath.HEIGHT-min)*DropPath.TICKS_PER_BLOCK;
                if (elapsed<bottomTick+6000) { path.retryAt=now+10; return null; }
            } else {
                if (elapsed==path.checked) return f;
                var touch=DropPath.sweep(f.y(),min,path.checked,elapsed,block->{
                    var at=new BlockPos(f.x(),block,f.z());
                    var state=chunk.getBlockState(at);
                    if (state.isAir()) return Double.NEGATIVE_INFINITY;
                    var shape=state.getCollisionShape(level,at);
                    return shape.isEmpty()?Double.NEGATIVE_INFINITY:block+shape.max(Direction.Axis.Y);
                });
                if (touch!=null) {
                    if (!Trips.book.land(owner,f.id(),touch.y(),f.start()+touch.elapsed()))
                        throw new IllegalStateException("空投落点未确认");
                    descending.remove(owner);
                    return Trips.book.flight(owner);
                }
                if (DropPath.bottom(f.y(),elapsed)>min) {
                    path.checked=elapsed;
                    return f;
                }
            }
            hide(owner);
            if (Trips.book.recall(owner,f.id(),now)) {
                descending.remove(owner);
                var buyer=server.getPlayerList().getPlayer(owner);
                if (buyer!=null) Trips.tell(buyer,"未找到可用落点，货物已退回待投放清单。");
            }
        } catch (IOException | RuntimeException ex) {
            hide(owner);
            path.retryAt=now+100;
            LogUtils.getLogger().error("空投落点未确认，暂停展示与领取，请核查地形与账本",ex);
        }
        return null;
    }
    static void update(MinecraftServer server,List<ServerPlayer> players) {
        var level=server.overworld();
        long now=level.getGameTime();
        var flights=Trips.book.flights();
        descending.keySet().retainAll(flights.keySet());
        active.entrySet().removeIf(e->{
            var flight=flights.get(e.getKey());
            if (flight!=null && flight.id().equals(e.getValue().id)) return false;
            e.getValue().close();
            return true;
        });
        for (var entry:flights.entrySet()) {
            var owner=entry.getKey();
            var original=entry.getValue();
            boolean falling=original.terrain() && original.landedAt()<0;
            var f=falling?descend(server,level,owner,original,now):original;
            if (f==null) continue;
            if (f.expired(now)) {
                // 磁盘故障时限制重试，禁止继续展示或领取。
                if (falling || now==f.expiresAt() || now%100==0 || active.containsKey(owner)) expire(server,owner,f,now);
                continue;
            }
            boolean arrival=f.landed(now) && (falling || now==f.landedAt());
            if (!arrival && (now-f.start())%(f.landed(now)?10:DropPath.FRAME_TICKS)!=0) continue;
            if (arrival) {
                var p=server.getPlayerList().getPlayer(owner);
                if (p!=null) Trips.tell(p,"公开空投已落地 · "+location(f)+" · 右键开箱，5 分钟后回收。");
            }
            if (!level.dimension().location().toString().equals(f.dimension()) ||
                    level.getChunkSource().getChunkNow(f.x()>>4,f.z()>>4)==null) { hide(owner); continue; }
            double center=f.landed(now)?f.groundY():Math.min(f.y(),DropPath.bottom(f.y(),now-f.start()));
            var nearby=players.stream().filter(p->p.serverLevel()==level && p.connection.isAcceptingMessages()
                    && p.distanceToSqr(f.x()+.5,center,f.z()+.5)<RANGE*RANGE).toList();
            if (nearby.isEmpty()) { hide(owner); continue; }
            try {
                active.computeIfAbsent(owner,k->new DropView(level,f)).frame(owner,f,now,nearby);
            } catch (RuntimeException ex) {
                hide(owner);
                LogUtils.getLogger().warn("空投展示失败，物品仍由账本保管",ex);
            }
        }
    }

    private static Page error(String text) { return Page.note("error",text); }
    private static long time(ServerPlayer p) { return p.getServer().overworld().getGameTime(); }
    private static String contents(Map<String,Long> items) {
        var lines=new StringJoiner("\n");
        new TreeMap<>(items).forEach((k,n)->lines.add(k+"="+n));
        return lines.toString();
    }
    private static String revision(ServerPlayer p) {
        return Long.toString(Trips.book.state(p.getUUID()).account().revision(),36);
    }
    private static String count(Map<String,Long> items) {
        return Long.toString(items.values().stream().reduce(0L,Math::addExact),36);
    }
    private static String pending(ServerPlayer p) {
        return revision(p)+"."+count(Trips.book.crate(p.getUUID()));
    }
    // 箱内数量只能减少。任一玩家取走部分货物后，其他人必须见到新清单再确认。
    private static String token(ServerPlayer p,UUID owner,Flight f) {
        return owner+"."+f.id()+"."+p.getStringUUID()+"."+revision(p)+"."+count(f.items())+"."+(f.landed(time(p))?"land":"air");
    }
    private static String location(Flight f) {
        double y=f.groundY();
        String height=y==Math.rint(y)?Integer.toString((int)y):String.format(Locale.ROOT,"%.2f",y);
        return f.x()+" / "+height+" / "+f.z();
    }
    private static Page manifest(ServerPlayer p,UUID owner,Flight f,boolean opening) {
        long now=time(p);
        boolean landed=f.landed(now);
        String location=(landed?"落点 ":"呼叫点 ")+location(f);
        String status,note;
        if (landed) {
            long seconds=(f.expiresAt()-now+19)/20;
            status=String.format(Locale.ROOT,"公开领取 · %d 分 %02d 秒后回收",seconds/60,seconds%60);
            note="任何人可在 4 格内领取，领空即移除。";
        } else {
            long left=f.duration()-(now-f.start());
            if (!f.terrain()) status="约 "+((left+19)/20)+" 秒后落地";
            else if (p.getServer().overworld().getChunkSource().getChunkNow(f.x()>>4,f.z()>>4)==null)
                status="等待落点区块加载";
            else if (left>0) status="约 "+((left+19)/20)+" 秒到呼叫高度";
            else status="已到呼叫高度，继续下降";
            note="接触地面后才能开箱，落地 5 分钟后回收余货。";
        }
        return new Page(opening?"public_crate":"crate",landed?"已落地":"投放中",contents(f.items()),
                List.of(location+"  ·  "+status,note),token(p,owner,f),0);
    }
    private static Page personal(ServerPlayer p) {
        var owner=p.getUUID();
        var f=Trips.book.flight(owner);
        if (f!=null) {
            if (!f.expired(time(p))) return manifest(p,owner,f,false);
            expire(p.getServer(),owner,f,time(p));
            if (Trips.book.flight(owner)!=null) return error("空投余货待核，请联系服主。");
        }
        return new Page("crate","待投放",contents(Trips.book.crate(owner)),
                List.of("从上方 90 格处降落，约 45 秒到呼叫高度。",
                        "地面挖低后会继续下降，触地才可开箱。"),pending(p),0);
    }
    private static String obstacle(ServerPlayer p,Flight f) {
        var level=p.serverLevel();
        if (!level.dimension().location().toString().equals(f.dimension())) return "请返回空投所在维度。";
        var target=new Vec3(f.x()+.5,f.groundY()+.5,f.z()+.5);
        if (p.position().distanceToSqr(target)>16) return "请回到落点 4 格内领取。";
        if (level.getChunkSource().getChunkNow(f.x()>>4,f.z()>>4)==null || level.clip(new ClipContext(p.getEyePosition(),target,
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS)
            return "请移开箱前的遮挡。";
        return "";
    }
    static Page open(ServerPlayer p,UUID owner,UUID id) {
        var f=Trips.book.flight(owner);
        if (f==null || !f.id().equals(id) || !f.landed(time(p)) || f.expired(time(p))) return error("空投箱不可用。");
        String issue=obstacle(p,f);
        return issue.isEmpty()?manifest(p,owner,f,true):error(issue);
    }
    static Page handle(ServerPlayer p,String[] args) {
        if (args.length==1 && args[0].equals("crate")) return personal(p);
        if (args.length==3 && args[0].equals("dispatch") && args[2].equals("chute")) return dispatch(p,args[1]);
        if (args.length!=2 || !(args[0].equals("collect") || args[0].equals("inspect"))) return error("投放操作无效");
        var parts=args[1].split("\\.",-1);
        if (parts.length!=6 || !parts[2].equals(p.getStringUUID()) || !parts[5].equals("land"))
            return error("请在落地后重新开箱。");
        UUID owner;
        try { owner=UUID.fromString(parts[0]); }
        catch (IllegalArgumentException ex) { return error("空投箱凭据无效。"); }
        var f=Trips.book.flight(owner);
        if (f==null || !f.id().toString().equals(parts[1])) return error("空投箱已领空或已回收。");
        return access(p,owner,f,args[1],args[0].equals("inspect"));
    }
    private static Page access(ServerPlayer p,UUID owner,Flight f,String seen,boolean inspect) {
        var book=Trips.book;
        long now=time(p);
        if (f.expired(now)) {
            expire(p.getServer(),owner,f,now);
            return error("空投箱已超时回收。");
        }
        if (!f.landed(now)) return error("空投箱尚未落地。");
        if (inspect && owner.equals(p.getUUID())) return manifest(p,owner,f,false);
        String issue=obstacle(p,f);
        if (!issue.isEmpty()) return error(issue);
        if (inspect) return manifest(p,owner,f,false);
        if (!seen.equals(token(p,owner,f))) return error("货物或背包已有变化，请重新开箱。");
        if (book.flightLocked(owner)) return error("有其他领取正在核实，请稍后再试。");
        if (Checkout.collect(book,p,owner,f.id())!=1)
            return error("未确认领取，请检查背包空间、枪包和聊天回执。");
        var rest=book.flight(owner);
        if (rest!=null) return manifest(p,owner,rest,false);
        hide(owner);
        return Page.note("info","本箱已领空，货箱已移除。");
    }
    private static Page dispatch(ServerPlayer p,String seen) {
        var book=Trips.book;
        var id=p.getUUID();
        if (!pending(p).equals(seen)) return error("清单已变更，请重新查看空投箱。");
        if (book.outstanding(id)!=null) return error("有待核订单，请重登核对。");
        if (!Trips.trading(p)) return error("请脱战，在生存模式下清空鼠标持物后再试。");
        var level=p.serverLevel();
        if (level.dimension()!=Level.OVERWORLD) return error("请回到主世界操作空投箱。");
        if (book.flight(id)!=null || book.crate(id).isEmpty()) return error("没有可投放的货物，或已有空投在途。");
        BlockPos pos=p.blockPosition();
        if (p.isPassenger() || p.isFallFlying() || p.isInWaterOrBubble() || !level.getWorldBorder().isWithinBounds(pos)
                || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                || !level.canSeeSky(pos))
            return error("请到上空开阔的平地呼叫。货物仍在空投箱。");
        // 伞顶高出箱底不足五格，建筑高度以上只有客户端展示，不需要放置方块。
        for (int h=0;h<=DropPath.HEIGHT+4 && pos.getY()+h<level.getMaxBuildHeight();h++) {
            var at=pos.above(h);
            var state=level.getBlockState(at);
            if (!state.getFluidState().isEmpty() || !state.getCollisionShape(level,at).isEmpty())
                return error("投放路径有遮挡，请移至空地。");
        }
        for (var current:book.flights().values()) {
            if (current.x()==pos.getX() && current.z()==pos.getZ())
                return error("这里已有空投箱，请换一处空地。");
        }
        try {
            book.dispatch(id,UUID.randomUUID(),book.state(id).account().revision(),level.dimension().location().toString(),
                    pos.getX(),pos.getY(),pos.getZ(),level.getGameTime(),DropPath.DURATION,"terrain");
        } catch (IOException ex) {
            LogUtils.getLogger().error("投放记录未确认",ex);
            return error("投放记录未确认，请核查账本。");
        }
        Trips.tell(p,"已呼叫降落伞箱 · "+pos.toShortString()+" · 约 45 秒到呼叫高度，落地后所有玩家均可右键开箱。");
        tick(p.getServer());
        return personal(p);
    }
}
