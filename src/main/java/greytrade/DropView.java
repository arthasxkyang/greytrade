package greytrade;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.world.level.block.Blocks.*;
import greytrade.WorldLedger.Flight;

/** 每次空投只维护一份可见模型。展示包只发给附近玩家，展示件不进入世界实体表。 */
final class DropView {
    final UUID id;
    private final ServerLevel level;
    private final Set<ServerPlayer> viewers=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Piece> box=new ArrayList<>(),silk=new ArrayList<>();
    private DropTarget target;
    private boolean landed;
    private long previous=Long.MIN_VALUE;

    DropView(ServerLevel level,Flight flight) {
        this.level=level;
        id=flight.id();
        crate();
    }

    private static ListTag floats(float... values) {
        var list=new ListTag();
        for (float f:values) list.add(FloatTag.valueOf(f));
        return list;
    }
    private static final class Piece extends Display.BlockDisplay {
        final double dx,dy,dz;
        Piece(ServerLevel level,Block block,double dx,double dy,double dz,
                double w,double h,double d,float rx,float ry,float rz,float rw) {
            super(EntityType.BLOCK_DISPLAY,level);
            this.dx=dx;this.dy=dy;this.dz=dz;
            var tag=new CompoundTag();
            tag.put("block_state",NbtUtils.writeBlockState(block.defaultBlockState()));
            var t=new CompoundTag();
            t.put("translation",floats(0,0,0));
            t.put("scale",floats((float)w,(float)h,(float)d));
            t.put("left_rotation",floats(rx,ry,rz,rw));
            t.put("right_rotation",floats(0,0,0,1));
            tag.put("transformation",t);
            tag.putInt("teleport_duration",DropPath.FRAME_TICKS);
            tag.putFloat("view_range",2.5f);
            readAdditionalSaveData(tag);
        }
        void spawn(List<Packet<? super ClientGamePacketListener>> packets) {
            packets.add(new ClientboundAddEntityPacket(getId(),getUUID(),getX(),getY(),getZ(),
                    0,0,EntityType.BLOCK_DISPLAY,0,Vec3.ZERO,0));
            var data=getEntityData().getNonDefaultValues();
            if (data!=null) packets.add(new ClientboundSetEntityDataPacket(getId(),data));
        }
    }
    private void part(List<Piece> group,Block block,double x,double y,double z,double w,double h,double d) {
        group.add(new Piece(level,block,x-w/2,y,z-d/2,w,h,d,0,0,0,1));
    }
    private void crate() {
        part(box,BARREL,0,0,0,1,.95,1);
        part(box,ORANGE_CONCRETE,0,.76,0,1.025,.16,1.025);
        for (int i:new int[]{-1,1}) {
            part(box,GRAY_CONCRETE,.31*i,-.01,0,.10,.99,1.04);
            part(box,GRAY_CONCRETE,0,-.01,.31*i,1.04,.99,.10);
            part(box,YELLOW_CONCRETE,0,.36,.51*i,.21,.21,.05);
        }
    }
    private void parachute() {
        // 伞顶分层，八根带子沿箱角与伞边的连线伸展。
        for (int n=-2;n<=2;n++) {
            int a=Math.abs(n);
            double height=4.45-.22*a*a;
            part(silk,a==1?WHITE_WOOL:ORANGE_WOOL,.82*n,height,0,.83,.23,4.05-.46*a*a);
            for (int sign:new int[]{-1,1}) {
                double z=sign*(1.96-.23*a*a);
                part(silk,a==1?WHITE_WOOL:ORANGE_WOOL,.82*n,height-.42,z,.83,.43,.23);
            }
        }
        for (int a:new int[]{-1,1}) for (int b:new int[]{-1,1}) {
            strap(.37*a,.37*b,1.64*a,3.2,.99*b);
            strap(.37*a,.37*b,.82*a,3.85,1.72*b);
        }
    }
    private void strap(double x,double z,double endX,double endY,double endZ) {
        double dx=endX-x,dy=endY-.9,dz=endZ-z,len=Math.sqrt(dx*dx+dy*dy+dz*dz);
        double k=Math.sqrt(2*(1+dy/len));
        silk.add(new Piece(level,LIGHT_GRAY_CONCRETE,x,.9,z,.032,len,.032,
                (float)(dz/len/k),0,(float)(-dx/len/k),(float)(k/2)));
    }
    private void broadcast(Packet<? super ClientGamePacketListener> packet) {
        for (var p:viewers) if (p.connection.isAcceptingMessages()) p.connection.send(packet);
    }
    private static int[] ids(List<Piece> group) {
        return group.stream().mapToInt(Piece::getId).toArray();
    }
    private int[] visibleIds() {
        return java.util.stream.Stream.concat(box.stream(),silk.stream()).mapToInt(Piece::getId).toArray();
    }
    private void move(List<Piece> group,double x,double y,double z,List<Packet<? super ClientGamePacketListener>> changes) {
        for (var p:group) {
            p.setPos(x+p.dx,y+p.dy,z+p.dz);
            if (!viewers.isEmpty()) changes.add(new ClientboundTeleportEntityPacket(p));
        }
    }
    void remove(ServerPlayer p) {
        if (viewers.remove(p) && p.connection.isAcceptingMessages())
            p.connection.send(new ClientboundRemoveEntitiesPacket(visibleIds()));
    }
    boolean empty() { return viewers.isEmpty(); }
    void frame(UUID owner,Flight f,long now,List<ServerPlayer> nearby) {
        for (var p:List.copyOf(viewers)) if (!nearby.contains(p)) remove(p);
        boolean onGround=f.landed(now);
        double x=f.x()+.5,z=f.z()+.5;
        if (!landed && (onGround || previous==Long.MIN_VALUE || now-previous>=DropPath.FRAME_TICKS)) {
            previous=now;
            double t=Math.clamp((now-f.start())/(double)f.duration(),0,1);
            double sway=onGround?0:Math.sin(t*3.6*Math.PI)*(1-t)*.65;
            double y=onGround?f.groundY():f.terrain()?DropPath.bottom(f.y(),now-f.start()):f.y()+48*(1-t);
            var changes=new ArrayList<Packet<? super ClientGamePacketListener>>();
            move(box,x+sway,y,z,changes);
            if (onGround) {
                if (!silk.isEmpty()) {
                    changes.add(new ClientboundRemoveEntitiesPacket(ids(silk)));
                    silk.clear();
                }
                landed=true;
            } else {
                if (silk.isEmpty()) parachute();
                move(silk,x+sway,y,z,changes);
            }
            if (!changes.isEmpty()) broadcast(new ClientboundBundlePacket(changes));
        }
        if (landed && (target==null || target.isRemoved())) {
            var hit=new DropTarget(level,owner,f);
            if (!level.addFreshEntity(hit)) throw new IllegalStateException("无法创建开箱交互点");
            target=hit;
        }
        ClientboundBundlePacket spawn=null;
        for (var p:nearby) if (viewers.add(p)) {
            if (spawn==null) {
                var packets=new ArrayList<Packet<? super ClientGamePacketListener>>();
                for (var piece:box) piece.spawn(packets);
                for (var piece:silk) piece.spawn(packets);
                spawn=new ClientboundBundlePacket(packets);
            }
            p.connection.send(spawn);
        }
    }
    void close() {
        if (target!=null) { target.discard(); target=null; }
        if (!viewers.isEmpty()) broadcast(new ClientboundRemoveEntitiesPacket(visibleIds()));
        viewers.clear();
        box.clear();
        silk.clear();
    }
}
