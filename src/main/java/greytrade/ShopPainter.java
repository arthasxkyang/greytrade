package greytrade;

import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.systems.RenderSystem;
import static greytrade.ShopCatalog.*;

/** 以逻辑像素布局。保留用户在游戏中选择的字体和资源包。 */
final class ShopPainter {
    static final int INK=0xff0d131d,PANEL=0xff171f2e,PLATE=0xff202b3b,EDGE=0xff364354,SOFT=0xffb5c3d4,
        TEXT=0xfff1f4f6,GOLD=0xffffd078,WHITE=0xffffffff,BLACK=0xff101620,RED=0xffff928b,MINT=0xff78e7be;
    static final int[] ACCENT={0xff63e5c4,0xffffbf62,0xffc5a5ff};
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
            case "紫","T2" -> 0xffccadff;case "金","T1"->GOLD;case "红","T0"->RED;
            case "蓝","T3"->0xff8cd2fc;case "绿"->MINT;default->SOFT;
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
    final int accent,mx,my;
    final float scale;
    ShopPainter(GuiGraphics g,Font font,ShopModels models,int shop,int mx,int my,float scale){
        this.g=g;this.font=font;this.models=models;this.accent=ACCENT[shop];this.mx=mx;this.my=my;this.scale=scale;
    }
    boolean over(int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    void fill(int x,int y,int w,int h,int color){if(w>0&&h>0)g.fill(x,y,x+w,y+h,color);}
    void round(int x,int y,int w,int h,int color){
        fill(x+2,y,w-4,h,color);fill(x,y+2,2,h-4,color);fill(x+w-2,y+2,2,h-4,color);
        fill(x+1,y+1,1,1,color);fill(x+w-2,y+1,1,1,color);fill(x+1,y+h-2,1,1,color);fill(x+w-2,y+h-2,1,1,color);
    }
    void panel(int x,int y,int w,int h,int base,int border){
        round(x,y,w,h,border);round(x+1,y+1,w-2,h-2,base);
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
        if(t.isEmpty())return;
        var pose=g.pose();pose.pushPose();pose.translate(x,y,0);pose.scale(size,size,1);
        g.drawString(font,t,0,0,color,false);pose.popPose();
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
    void icon(String file,int x,int y,int size,int tint){image(file,x,y,size,size,0,0,1,1,1,1,tint);}
    int badge(String tier,int x,int y){
        String name=tierName(tier);
        int color=hue(tier),w=width(name,.91f)+8;
        round(x,y,w,14,mix(PANEL,color,12));text(name,x+4,y+3,color,.91f);return w;
    }
    void product(Item i,int x,int y,int w,int h) {
        if(i.tab().equals("图鉴")){
            int side=Math.min(w,h),idx=0;
            for(int n=0;n<SALVAGE.size();n++)if(SALVAGE.get(n).contains(i.id().substring(i.id().lastIndexOf('/')+1)))idx=n;
            image("salvage",x+(w-side)/2,y+(h-side)/2,side,side,idx%4,idx/4,1,1,4,4,WHITE);
        }else if(i.tab().equals("会员")||i.id().equals(ShopView.PERMIT)){
            int side=Math.min(h*4/3,w);
            image("seal"+ShopView.tier(i),x+(w-side)/2,y+(h-side*9/10)/2,side,side*9/10,2,0,12,9,16,9,WHITE);
        }else if(!models.draw(g,i.id(),x,y,w,h)){
            center(i.available()?"模型未载入":"暂未上架",x+w/2,y+h/2-4,SOFT,.91f);
        }
    }
    void banner(int shop,int x,int y,int w,int h){
        int u=0,sw=1619,sh=320,top=1+shop*324;
        if((long)w*320>1619L*h)sh=1619*h/w;
        else{sw=320*w/h;u=(1619-sw)*3/4;}
        image("merchants",x,y,w,h,u,top,sw,sh,1619,971,WHITE);
        for(int k=0;k<36;k++)fill(x+k*w/72,y,(k+1)*w/72-k*w/72,h,((36-k)*3<<24)|0x09132a);
        fill(x,y,w,1,0x44344256);fill(x,y+h-1,w,1,0x77344256);
        int tx=x+w/23,ty=y+h/2-20;
        String title=ShopView.STORES[shop];
        text(title,tx+1,ty+2,0xff080c16,2.58f);
        text(title,tx,ty,0xfffff2d8,2.58f);text(title,tx+1,ty,0xfffff2d8,2.58f);
        text(ShopView.SLOGANS[shop],tx,ty+32,0xffe2e8eb,1.04f);
    }
}
