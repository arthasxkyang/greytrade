package greytrade;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.world.level.block.Blocks.*;
import greytrade.WorldLedger.Flight;

/** 展示件只发送给购买者，不加入实体表、不放置方块，也不持有物品。 */
final class DropView {
    final ServerPlayer owner;
    final UUID id;
    private final List<Piece> box=new ArrayList<>(),silk=new ArrayList<>(),plane=new ArrayList<>();
    private boolean landed;
    private long previous=Long.MIN_VALUE;

    DropView(ServerPlayer owner,UUID id) {
        this.owner=owner;
        this.id=id;
    }

    private static ListTag floats(float... values) {
        var list=new ListTag();
        for (float f:values) list.add(FloatTag.valueOf(f));
        return list;
    }
    private static final class Piece extends Display.BlockDisplay {
        final double dx,dy,dz;
        boolean shown;
        Piece(ServerPlayer owner,Block block,double dx,double dy,double dz,
                double w,double h,double d,float rx,float ry,float rz,float rw) {
            super(EntityType.BLOCK_DISPLAY,owner.serverLevel());
            this.dx=dx;this.dy=dy;this.dz=dz;
            var tag=new CompoundTag();
            tag.put("block_state",NbtUtils.writeBlockState(block.defaultBlockState()));
            var t=new CompoundTag();
            t.put("translation",floats(0,0,0));
            t.put("scale",floats((float)w,(float)h,(float)d));
            t.put("left_rotation",floats(rx,ry,rz,rw));
            t.put("right_rotation",floats(0,0,0,1));
            tag.put("transformation",t);
            tag.putInt("teleport_duration",3);
            tag.putFloat("view_range",2.5f);
            readAdditionalSaveData(tag);
        }
        void display(ServerPlayer owner,double x,double y,double z) {
            setPos(x+dx,y+dy,z+dz);
            if (!shown) {
                owner.connection.send(new ClientboundAddEntityPacket(getId(),getUUID(),getX(),getY(),getZ(),
                        0,0,EntityType.BLOCK_DISPLAY,0,Vec3.ZERO,0));
                shown=true;
                var data=getEntityData().getNonDefaultValues();
                if (data!=null) owner.connection.send(new ClientboundSetEntityDataPacket(getId(),data));
            } else owner.connection.send(new ClientboundTeleportEntityPacket(this));
        }
    }
    private void part(List<Piece> group,Block block,double x,double y,double z,double w,double h,double d) {
        group.add(new Piece(owner,block,x-w/2,y,z-d/2,w,h,d,0,0,0,1));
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
        silk.add(new Piece(owner,LIGHT_GRAY_CONCRETE,x,.9,z,.032,len,.032,
                (float)(dz/len/k),0,(float)(-dx/len/k),(float)(k/2)));
    }
    private void aircraft() {
        part(plane,GRAY_CONCRETE,0,0,0,9,1.45,1.9);
        part(plane,LIGHT_GRAY_CONCRETE,0,1.38,0,7,.38,1.75);
        part(plane,GRAY_CONCRETE,4.8,.1,0,1.3,.98,1.55);
        part(plane,CYAN_TERRACOTTA,4.1,1.07,0,1.15,.54,1.78);
        part(plane,GRAY_CONCRETE,0,.73,0,2.1,.39,13);
        part(plane,ORANGE_CONCRETE,-3.7,1.28,0,1.36,2.2,.35);
        part(plane,GRAY_CONCRETE,-3.8,1.1,0,1.65,.24,5.3);
        for (int i:new int[]{-1,1}) {
            part(plane,ORANGE_CONCRETE,0,.72,6.31*i,2.13,.43,.49);
            part(plane,BLACK_CONCRETE,.55,.08,2.8*i,2.35,.89,.95);
            part(plane,LIGHT_GRAY_CONCRETE,.4,.11,2.8*i,2.3,.9,.97);
        }
    }
    private void move(List<Piece> parts,double x,double y,double z) {
        for (var p:parts) p.display(owner,x,y,z);
    }
    private void hide(List<Piece> parts) {
        if (parts.isEmpty()) return;
        int[] keys=parts.stream().filter(p->p.shown).mapToInt(Piece::getId).toArray();
        parts.clear();
        if (keys.length!=0 && owner.connection.isAcceptingMessages())
            owner.connection.send(new ClientboundRemoveEntitiesPacket(keys));
    }
    void frame(Flight flight,long now) {
        if (landed || now==previous) return;
        previous=now;
        long age=Math.max(0,now-flight.start());
        double x=flight.x()+.5,z=flight.z()+.5;
        int lead=flight.style().equals("plane")?80:0;
        if (lead>0 && age<160) {
            if (plane.isEmpty()) aircraft();
            move(plane,x+(age-80)*.68,flight.y()+49,z);
        } else hide(plane);
        if (age<lead) return;
        if (box.isEmpty()) crate();
        double t=Math.min(1,(double)(age-lead)/(flight.duration()-lead));
        boolean canopy=!flight.style().equals("beacon");
        double sway=canopy?Math.sin(t*3.6*Math.PI)*(1-t)*.65:0;
        double y=flight.y()+48*(1-t);
        move(box,x+sway,y,z);
        if (t>=1) {
            hide(silk);
            landed=true;
            Trips.tell(owner,"空投已落地 · "+flight.x()+" / "+flight.y()+" / "+flight.z()+" · 靠近后在商店的空投箱中领取。");
        } else {
            if (silk.isEmpty()) {
                if (canopy) parachute();
                else part(silk,YELLOW_STAINED_GLASS,0,1,0,.1,5,.1);
            }
            move(silk,x+sway,y,z);
        }
    }
    void close() { hide(box);hide(silk);hide(plane); }
}
