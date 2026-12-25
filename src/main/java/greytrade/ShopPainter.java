package greytrade;

import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.systems.RenderSystem;
import static greytrade.ShopCatalog.*;

/** 以逻辑像素布局。保留用户在游戏中选择的字体和资源包。 */
final class ShopPainter {
    static final int INK=0xff19181a,PANEL=0xffc6c6c6,PLATE=0xff706f73,EDGE=0xff909093,SOFT=0xff414147,
        TEXT=0xff222126,GOLD=0xffffdf60,WHITE=0xffffffff,RED=0xff92210d,MINT=0xff155821,
        LIGHT=0xffebdfd2,BUY=0xff397c25;
    static final int[] ACCENT={0xff71f2c3,0xffffcd54,0xffddadff};
    static final int[] SHADE={0xff154d44,0xff644119,0xff553072};
    static final String[] SHOP={"grey","north","tech"};
    static final Map<String,ResourceLocation> TEXTURES=new HashMap<>();
    static final List<List<String>> SALVAGE=List.of(
        List.of("recorder","route","case"), List.of("gears","bearing"), List.of("binoculars"), List.of("core"),
        List.of("gold_watch","watch","coin","silver","denarius"),List.of("radio","cipher_radio"),List.of("spindle","pitot"),
        List.of("sight","scope","cipher"),List.of("crown","jewels"),List.of("chalice","idol","sherd"),List.of("dossier"),
        List.of("gyro","model"),List.of("flask","tin"),List.of("gauge","clock","altimeter"),List.of("board","relay","computer"),List.of("quantum"));
    static ResourceLocation asset(String name){
        return TEXTURES.computeIfAbsent(name,n->ResourceLocation.fromNamespaceAndPath("greytrade","textures/shop/"+n+".png"));
    }
    static int hue(String value){
        return switch(value){
            case "紫","T2" -> 0xffccadff;case "金","T1"->GOLD;case "红","T0"->0xffff9188;
            case "蓝","T3"->0xff8cd2fc;case "绿"->0xff69e3ae;default->0xffd8dce2;
        };
    }
    static String tierName(String value){
        return switch(value){
            case "灰"->"普通";case "绿"->"优良";case "蓝"->"精良";case "紫"->"稀有";
            case "金"->"史诗";case "红"->"传说";default->value;
        };
    }
    static int mix(int a,int b,int pct){
        int result=0xff000000;
        for(int s=0;s<=16;s+=8)result|=((((a>>s)&255)*(100-pct)+((b>>s)&255)*pct)/100)<<s;
        return result;
    }
    final GuiGraphics g;
    final Font font;
    final ShopModels models;
    final int accent,shade,mx,my;
    final float scale;
    ShopPainter(GuiGraphics g,Font font,ShopModels models,int shop,int mx,int my,float scale){
        this.g=g;this.font=font;this.models=models;accent=ACCENT[shop];shade=SHADE[shop];this.mx=mx;this.my=my;this.scale=scale;
    }
    boolean over(int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    void fill(int x,int y,int w,int h,int color){if(w>0&&h>0)g.fill(x,y,x+w,y+h,color);}
    private void corners(int x,int y,int w,int h,int color){
        fill(x+2,y,w-4,h,color);fill(x,y+2,2,h-4,color);fill(x+w-2,y+2,2,h-4,color);
        fill(x+1,y+1,1,1,color);fill(x+w-2,y+1,1,1,color);fill(x+1,y+h-2,1,1,color);fill(x+w-2,y+h-2,1,1,color);
    }
    void outline(int x,int y,int w,int h,int color){
        fill(x,y,w,1,color);fill(x,y+h-1,w,1,color);
        fill(x,y+1,1,h-2,color);fill(x+w-1,y+1,1,h-2,color);
    }
    private void relief(int x,int y,int w,int h,int d,int light,int dark){
        fill(x,y,w-d,d,light);fill(x,y+d,d,h-2*d,light);
        fill(x+d,y+h-d,w-d,d,dark);fill(x+w-d,y+d,d,h-2*d,dark);
    }
    void frame(int x,int y,int w,int h){
        corners(x,y,w,h,0xff100e0f);
        fill(x+2,y+2,w-4,h-4,PANEL);
        relief(x+2,y+2,w-4,h-4,2,WHITE,0xff555555);
    }
    void slot(int x,int y,int w,int h,int face){
        fill(x,y,w,h,face);
        relief(x,y,w,h,2,0xff383739,WHITE);
    }
    int itemFace(Item i){
        return i.tab().equals("图鉴")?0xff37383e:0xff77767a;
    }
    void bevel(int x,int y,int w,int h,int face,boolean hover){
        int base=hover?mix(face,WHITE,18):face;
        fill(x,y,w,h,INK);
        fill(x+1,y+1,w-2,h-2,base);
        relief(x+1,y+1,w-2,h-2,2,face==BUY?0xff91d556:mix(base,WHITE,43),
            face==BUY?0xff1a481b:mix(base,INK,45));
        if(hover)outline(x,y,w,h,WHITE);
    }
    void rule(int x,int y,int w){
        fill(x,y,w,1,EDGE);fill(x,y+1,w,1,0xffededed);
    }
    void tip(int x,int y,int w,int h){
        fill(x,y,w,h,0xf7100718);outline(x+1,y+1,w-2,h-2,0xff582096);
    }
    void backdrop(int w,int h){
        // 每块木板按整数倍平铺；窗口边缘由视口裁切。
        for(int y=0;y<h;y+=96)for(int x=0;x<w;x+=192)
            g.blit(asset("planks"),x,y,192,96,0f,0f,64,32,64,32);
    }
    void clip(int x,int y,int w,int h){
        g.enableScissor(Math.round(x*scale),Math.round(y*scale),Math.round((x+w)*scale),Math.round((y+h)*scale));
    }
    void unclip(){g.disableScissor();}
    int width(String text,float size){return Math.round(font.width(text)*size);}
    String fit(String t,int max,float size){
        return width(t,size)<=max?t:font.plainSubstrByWidth(t,Math.max(0,(int)(max/size)-font.width("…")))+"…";
    }
    void text(String t,int x,int y,int color){text(t,x,y,color,1f);}
    void text(String t,int x,int y,int color,float size){
        draw(t,x,y,color,size,false);
    }
    void shadow(String t,int x,int y,int color,float size){
        draw(t,x,y,color,size,true);
    }
    private void draw(String t,int x,int y,int color,float size,boolean shadow){
        if(t.isEmpty())return;
        var pose=g.pose();pose.pushPose();pose.translate(x,y,0);pose.scale(size,size,1);
        g.drawString(font,t,0,0,color,shadow);pose.popPose();
    }
    void right(String t,int x,int y,int color,float size){text(t,x-width(t,size),y,color,size);}
    void center(String t,int x,int y,int color,float size){text(t,x-width(t,size)/2,y,color,size);}
    void image(String file,int x,int y,int w,int h,int u,int v,int sw,int sh,int tw,int th,int tint){
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if(tint!=WHITE)RenderSystem.setShaderColor((tint>>16&255)/255f,(tint>>8&255)/255f,(tint&255)/255f,1f);
        g.blit(asset(file),x,y,w,h,(float)u,(float)v,sw,sh,tw,th);
        if(tint!=WHITE)RenderSystem.setShaderColor(1,1,1,1);
        RenderSystem.disableBlend();
    }
    void icon(String file,int x,int y,int size,int tint){
        if(file.equals("crate")){
            if(models.draw(g,"minecraft:chest",x-2,y-2,size+4))return;
            file="grey";
        }
        int color=switch(file){
            case "grey","north","tech","bag","gold","saved"->WHITE;
            default->tint;
        };
        image(file,x,y,size,size,0,0,1,1,1,1,color);
    }
    int badge(String tier,int x,int y){
        String name=tierName(tier);
        int color=hue(tier),w=width(name,.91f)+8;
        fill(x,y,w,14,0xff24232a);shadow(name,x+4,y+3,color,.91f);return w;
    }
    void product(Item i,int x,int y,int w,int h) {
        if(i.tab().equals("图鉴")){
            if(models.draw(g,i.id(),x,y,w,h))return;
            int side=Math.min(w,h),idx=0;
            for(int n=0;n<SALVAGE.size();n++)if(SALVAGE.get(n).contains(i.id().substring(i.id().lastIndexOf('/')+1)))idx=n;
            image("salvage",x+(w-side)/2,y+(h-side)/2,side,side,idx%4,idx/4,1,1,4,4,WHITE);
        }else if(i.tab().equals("会员")||i.id().equals(ShopView.PERMIT)){
            int side=Math.min(h*4/3,w);
            image("seal"+ShopView.tier(i),x+(w-side)/2,y+(h-side*9/10)/2,side,side*9/10,2,0,12,9,16,9,WHITE);
        }else if(!models.draw(g,i.id(),x,y,w,h)){
            String label=i.available()?"模型未载入":"暂未上架";
            shadow(label,x+(w-width(label,.91f))/2,y+h/2-4,WHITE,.91f);
        }
    }
    void banner(int shop,int x,int y,int w,int h){
        int u=0,sw=1619,sh=320,top=1+shop*324;
        if((long)w*320>1619L*h)sh=1619*h/w;
        else{sw=320*w/h;u=(1619-sw)*3/4;}
        image("merchants",x,y,w,h,u,top,sw,sh,1619,971,WHITE);
        for(int k=0;k<36;k++)fill(x+k*w/72,y,(k+1)*w/72-k*w/72,h,((36-k)*3<<24)|0x09132a);
        relief(x,y,w,h,2,0xff383739,WHITE);
        int tx=x+w/23,ty=y+h/2-20;
        String title=ShopView.STORES[shop];
        text(title,tx+1,ty+2,0xff080c16,2.58f);
        text(title,tx,ty,0xfffff2d8,2.58f);text(title,tx+1,ty,0xfffff2d8,2.58f);
        shadow(ShopView.SLOGANS[shop],tx,ty+32,WHITE,1.04f);
    }
}
