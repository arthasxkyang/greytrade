package greytrade;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/** 箱旁只读展示。服务端回执到达之前不绘制物品、名称或回收价。 */
final class RevealPainter {
    private static final int[] COLORS = {0xffd3dce2,0xff91ed9d,0xff7dc3ff,0xffd7a1ff,0xffffcf63,0xffff8277};
    private static final int[] CUE_MS = {645,685,810,1000,1230,1480};
    private static final int NEUTRAL=0xffb5d8dc, TEXT=0xffe2e9e8;
    private final VertexConsumer batch;
    private final Matrix4f matrix;
    private final int color, tier;
    private final boolean done;
    private final double phase, charge, flash, motion;
    private final int cx, cy, rx, ry;

    static boolean draw(GuiGraphics g, AbstractContainerScreen<?> screen, int tier, long elapsedMs,
                     long resultMs, ItemStack item, String name, long credits, String status) {
        var panel=RevealLayout.place(screen.width,screen.height,screen.getGuiLeft(),screen.getGuiTop(),
                screen.getXSize(),screen.getYSize(),p->{
                    for (var child:screen.children()) {
                        if (child instanceof AbstractWidget w && w.visible
                                && p.intersects(w.getX(),w.getY(),w.getWidth(),w.getHeight())) return true;
                    }
                    return false;
                });
        if (panel==null) return false;
        var mc=Minecraft.getInstance();
        var art=new RevealPainter(g,panel,tier,elapsedMs,resultMs,mc.options.screenEffectScale().get());
        art.frame(panel);
        art.search();
        g.flush();
        art.caption(g,mc.font,panel,name,credits,status);
        if (art.done && !item.isEmpty()) {
            double pop=Math.max(0,1-resultMs/320.0);
            float size=(float)(Math.min(40,art.ry*1.2)*(1+.22*art.motion*Math.sin(pop*Math.PI)*pop));
            var pose=g.pose();
            pose.pushPose();
            try {
                pose.translate(art.cx-size/2,art.cy-size/2,0);
                pose.scale(size/16,size/16,1);
                g.renderItem(item,0,0);
            } finally { pose.popPose(); }
        }
        return true;
    }

    private RevealPainter(GuiGraphics g, RevealLayout p, int tier, long elapsed, long result, double motion) {
        this.tier=tier;
        this.motion=motion;
        done=result>=0;
        color=done || elapsed>=CUE_MS[tier] ? COLORS[tier] : NEUTRAL;
        charge=done ? 1 : Math.clamp((elapsed-CUE_MS[tier])/(50.0*Reveal.ticks(tier)-CUE_MS[tier]),0,1);
        phase=motion*(done ? Math.min(900,result) : elapsed)/700.0;
        flash=done ? motion*Math.max(0,1-result/580.0) : 0;
        rx=p.strip() ? 14 : p.width()/2-6;
        ry=p.strip() ? 11 : (p.height()-84)/2;
        cx=p.x()+(p.strip() ? 18 : p.width()/2);
        cy=p.y()+(p.strip() ? 15 : ry+19);
        matrix=g.pose().last().pose();
        // 扫描线、辉光、环与粒子共用一次提交，避免每个像素单独刷新。
        batch=g.bufferSource().getBuffer(RenderType.gui());
    }

    private void rect(int x, int y, int w, int h, int argb) {
        batch.addVertex(matrix,x+w,y+h,0).setColor(argb);
        batch.addVertex(matrix,x+w,y,0).setColor(argb);
        batch.addVertex(matrix,x,y,0).setColor(argb);
        batch.addVertex(matrix,x,y+h,0).setColor(argb);
    }

    private void frame(RevealLayout p) {
        int x=p.x(), y=p.y(), w=p.width(), h=p.height();
        rect(x,y,w,h,0xff081219);
        rect(x+1,y+1,w-2,h-2,0xff51646c);
        rect(x+2,y+2,w-3,h-3,0xff17232b);
        if (!p.strip()) rect(x+7,y+h-19,w-14,1,0xff40525a);
        rect(cx-rx,cy-ry,2*rx,2*ry,0xff0c161f);
    }

    // 所有光效都裁在搜索框内，绝不侵入原箱格或相邻界面。
    private void pixel(int x, int y, int w, int h, int rgb, double opacity) {
        int left=Math.max(-rx,x), top=Math.max(-ry,y);
        int right=Math.min(rx,x+w), bottom=Math.min(ry,y+h);
        int alpha=(int)(255*opacity);
        if (left>=right || top>=bottom || alpha<=0) return;
        rect(cx+left,cy+top,right-left,bottom-top,(rgb&0xffffff)|(Math.min(255,alpha)<<24));
    }

    private void search() {
        for (int i=-rx;i<rx;i+=6) pixel(i,-ry,1,2*ry,NEUTRAL,.08);
        for (int i=-ry;i<ry;i+=6) pixel(-rx,i,2*rx,1,NEUTRAL,.08);
        double power=charge*charge;
        for (int r=rx;r>0;r-=2) {
            int half=(int)Math.round(r*.86);
            pixel(-r,-half,2*r,2*half,color,(.3+power*(.55+.18*tier)+flash)/rx);
        }
        if (charge>0) {
            if (tier>=2) rays(power);
            if (tier>=3) rings(power);
            if (!done && tier==5 && charge>.80) pixel(-rx,-ry,2*rx,2*ry,0xff160e17,3*(charge-.80)*motion);
            for (int j=0;j<(tier+1)*7;j++) {
                double angle=j*2.4+Math.cos(j)*.45;
                double distance=done ? .20+(1-flash*flash)*(.38+j*17%37*.016) : 1.15-.65*charge+j%8*.027;
                int x=(int)Math.round(Math.cos(angle)*distance*rx);
                int y=(int)Math.round(Math.sin(angle)*distance*ry);
                double alpha=(.51+.42*Math.cos(j*1.1+phase*4))*power;
                if (tier>0 && j%4==0) {
                    int size=1+j%2+tier/4;
                    pixel(x-size,y,2*size+1,1,color,alpha);
                    pixel(x,y-size,1,2*size+1,color,alpha);
                }
                pixel(x,y,1,1,j%3==0 ? 0xfffff5cd : color,alpha);
            }
            if (tier>=3 && flash>.65) pixel(-rx,-ry,2*rx,2*ry,0xfffff1cd,(flash-.65)*.84);
        }
        if (!done) lens();
        for (int i=0;i<4;i++) {
            int x=(i&1)==0 ? 1-rx : rx-2, y=i<2 ? 1-ry : ry-2;
            pixel(x>0?x-4:x,y,5,1,color,1);
            pixel(x,y>0?y-4:y,1,5,color,1);
        }
    }

    private void lens() {
        int scan=(int)Math.round((ry-2)*Math.sin(phase*6.7)*motion);
        for (int i=0;i<7;i++) pixel(-rx,scan-i,2*rx,1,color,i==0?.88:.22-i*.03);
        int x=(int)Math.round(-2+Math.sin(phase*6)*rx*.24*motion);
        int y=(int)Math.round(-2+Math.cos(phase*9)*ry*.18*motion);
        int r=Math.min(7,ry/2);
        for (int i=-r;i<=r;i++) {
            int side=(int)Math.round(Math.sqrt(r*r-i*i));
            pixel(x-side,y+i,side*2+1,1,TEXT,1);
            if (Math.abs(i)<=r-2) pixel(x-side+2,y+i,side*2-3,1,0xff385361,1);
        }
        for (int i=r-2;i<r+4;i++) pixel(x+i,y+i,3,3,i<r?NEUTRAL:0xfff0d094,1);
        pixel(x-3,y-2,1,3,TEXT,1);
        pixel(x-2,y-3,2,1,TEXT,1);
    }

    private void rays(double power) {
        for (int j=0;j<tier*4;j++) {
            double angle=j*Math.PI/(tier*2)+phase*.12;
            double dx=Math.cos(angle), dy=Math.sin(angle);
            double start=ry*(done?.48:.78-.54*charge);
            int length=(int)(ry*((j%2==0?.48:.29)+flash*.68));
            for (int i=0;i<length;i++) {
                int x=(int)Math.round(dx*(start+i)), y=(int)Math.round(dy*(start+i));
                pixel(x,y,1,1,color,power*(.38+.34*flash)*(1-i/(double)length));
            }
        }
    }

    private void rings(double power) {
        for (int ring=0;ring<tier-2;ring++) {
            double radius=ry*((done?.67+.18*(1-flash):.88-.41*charge)+ring*.13);
            for (int j=0;j<128;j++) {
                if (j%16>=10) continue;
                double angle=j*Math.PI/64+(ring%2==0?1:-1)*phase*.7;
                int x=(int)Math.round(Math.cos(angle)*radius), y=(int)Math.round(Math.sin(angle)*radius);
                pixel(x,y,1,1,color,(.24+.5*flash)*power);
            }
        }
    }

    private void caption(GuiGraphics g, Font font, RevealLayout p, String name, long credits, String status) {
        String grade=color==NEUTRAL ? "搜寻中" : Reveal.color(tier)+"色";
        String detail=done ? name : "？ ？ ？";
        String price=done ? "回收价 "+credits+" G" : "";
        String note=done ? status : color==NEUTRAL ? "正在翻找夹层" : "发现物品";
        int accent=done && !status.equals("已放入背包") ? 0xffffcf63 : 0xffa6eabe;
        if (p.strip()) {
            int mid=p.x()+(p.width()+34)/2;
            line(g,font,mid,p.y()+5,p.width()-41,grade+" · "+detail,color);
            line(g,font,mid,p.y()+17,p.width()-41,done ? price+" · "+note : note,accent);
        } else {
            int w=p.width()-8, y=p.y()+p.height();
            line(g,font,cx,p.y()+6,w,"额外搜获",TEXT);
            line(g,font,cx,y-60,w,grade,color);
            line(g,font,cx,y-47,w,detail,color);
            line(g,font,cx,y-34,w,price,TEXT);
            line(g,font,cx,y-14,w,note,accent);
        }
    }

    private static void line(GuiGraphics g, Font font, int cx, int y, int max, String text, int color) {
        if (text.isEmpty()) return;
        int width=font.width(text);
        float scale=Math.min(1,max/(float)Math.max(1,width));
        var pose=g.pose();
        pose.pushPose();
        try {
            pose.translate(cx-Math.round(width*scale/2),y,0);
            pose.scale(scale,scale,1);
            g.drawString(font,text,0,0,color,false);
        } finally { pose.popPose(); }
    }
}
