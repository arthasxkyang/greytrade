package greytrade;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import greytrade.Counter.Page;
import greytrade.WorldLedger.Flight;

/** 落点只在呼叫时采样。展示与账本分开，展示消失或重复不改变已购数量。 */
final class DropService {
    private DropService() {}
    private static final Map<UUID,DropView> active=new HashMap<>();

    static void remove(ServerPlayer p) {
        var view=active.get(p.getUUID());
        if (view!=null && view.owner==p) {
            active.remove(p.getUUID());
            view.close();
        }
    }
    static void clear() {
        active.values().forEach(DropView::close);
        active.clear();
    }
    static void tick(MinecraftServer server) {
        if (Trips.book==null || server.getTickCount()%3!=0) return;
        for (var p:server.getPlayerList().getPlayers()) tickPlayer(p);
    }
    static void tickPlayer(ServerPlayer p) {
        var id=p.getUUID();
        var f=Trips.book.flight(id);
        var view=active.get(id);
        boolean visible=f!=null && p.serverLevel().dimension().location().toString().equals(f.dimension())
                && p.distanceToSqr(f.x()+.5,f.y(),f.z()+.5)<96*96 && p.connection.isAcceptingMessages();
        if (view!=null && (!visible || view.owner!=p || !view.id.equals(f.id()))) {
            view.close();
            active.remove(id);
        }
        if (!visible) return;
        try {
            var current=active.computeIfAbsent(id,k->new DropView(p,f.id()));
            current.frame(f,p.serverLevel().getGameTime());
        } catch (RuntimeException ex) {
            remove(p);
            LogUtils.getLogger().warn("空投展示失败，物品仍由账本保管",ex);
        }
    }

    private static String token(Flight f,long revision) {
        return f==null ? Long.toString(revision) : f.id()+"."+revision;
    }
    private static long remaining(Flight f,ServerPlayer p) {
        return Math.max(0,f.start()+f.duration()-p.getServer().overworld().getGameTime());
    }
    private static Page list(ServerPlayer p,String message) {
        var book=Trips.book;
        var id=p.getUUID();
        var f=book.flight(id);
        var contents=new StringJoiner("\n");
        var lines=new ArrayList<String>();
        new TreeMap<>(f==null ? book.crate(id) : f.items()).forEach((k,n)->contents.add(k+"="+n));
        String title="待投放";
        if (f==null) {
            lines.add(message.isEmpty()?"在主世界空旷地面呼叫，落点固定在脚下。":message);
        } else {
            long left=remaining(f,p);
            title=left>0?"投放中":"已落地";
            lines.add("主世界 "+f.x()+" / "+f.y()+" / "+f.z()+"  ·  "+
                    (left>0?"约 "+((left+19)/20)+" 秒":"4 格内开箱"));
            lines.add((message.isEmpty()?"":message+"  ·  ")+"下一箱 "+book.crate(id).size()+" 种");
        }
        return new Page("crate",title,contents.toString(),List.copyOf(lines),token(f,book.state(id).account().revision()),0);
    }
    private static Page error(String text) { return Page.note("error",text); }
    static Page handle(ServerPlayer p,String[] args) {
        if (args.length==1 && args[0].equals("crate")) return list(p,"");
        if (!(args.length==3 && args[0].equals("dispatch")) && !(args.length==2 && args[0].equals("collect")))
            return error("投放操作无效");
        var book=Trips.book;
        var id=p.getUUID();
        var f=book.flight(id);
        var rev=book.state(id).account().revision();
        if (!token(f,rev).equals(args[1])) return error("清单已变更，请重新查看空投箱。");
        if (book.outstanding(id)!=null) return error("有待核订单，请重登核对。");
        if (!Trips.trading(p)) return error("请脱战，在生存模式下清空鼠标持物后再试。");
        var level=p.serverLevel();
        if (level.dimension()!=Level.OVERWORLD) return error("请回到主世界操作空投箱。");
        if (args[0].equals("dispatch")) {
            if (f!=null || book.crate(id).isEmpty()) return error("没有可投放的货物，或已有空投在途。");
            int duration=switch (args[2]) {
                case "chute" -> 160;
                case "plane" -> 240;
                case "beacon" -> 120;
                default -> 0;
            };
            if (duration==0) return error("未知的投放方式");
            BlockPos pos=p.blockPosition();
            if (p.isPassenger() || p.isFallFlying() || p.isInWaterOrBubble() || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                    || !level.isInWorldBounds(pos.above(56)) || !level.canSeeSky(pos))
                return error("请到上空开阔的平地呼叫。货物仍在空投箱。");
            for (int h=0;h<=55;h++) {
                var at=pos.above(h);
                var state=level.getBlockState(at);
                if (!state.getFluidState().isEmpty() || !state.getCollisionShape(level,at).isEmpty())
                    return error("投放路径有遮挡，请移至空地。");
            }
            try {
                book.dispatch(id,UUID.randomUUID(),rev,level.dimension().location().toString(),
                        pos.getX(),pos.getY(),pos.getZ(),level.getGameTime(),duration,args[2]);
            } catch (IOException ex) {
                LogUtils.getLogger().error("投放记录未确认",ex);
                return error("投放记录未确认，请核查账本。");
            }
            Trips.tell(p,"已呼叫空投 · "+pos.toShortString()+" · 到达后在落点附近打开空投箱领取。");
            tickPlayer(p);
            return list(p,"");
        }
        if (f==null || !f.dimension().equals(level.dimension().location().toString()) || remaining(f,p)>0)
            return error("空投箱尚未落地。");
        var target=new Vec3(f.x()+.5,f.y()+.5,f.z()+.5);
        if (p.position().distanceToSqr(target)>16) return error("请回到落点 4 格内领取。");
        if (level.clip(new ClipContext(p.getEyePosition(),target,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS) return error("请移开箱前的遮挡。");
        if (Checkout.collect(book,p,f.id())!=1) return error("未确认领取，请检查背包空间、枪包和聊天回执。");
        tickPlayer(p);
        return list(p,book.flight(id)==null?"本箱已领取。":"已领取部分物品");
    }
}
