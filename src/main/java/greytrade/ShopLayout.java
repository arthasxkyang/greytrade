package greytrade;

/** 商店逻辑像素。货架和点击范围共用同一套整行滚动、末页对齐和裁剪计算。 */
record ShopLayout(float scale,int width,int height,int left,int right,int top,int bottom,
                  int panelWidth,int bannerHeight,int navWidth,int cardH) {
    static final int COLUMNS=3, ROWS=3;
    private static final int GAP=5, SCROLLBAR=7, TOOLBAR=35, GUTTER=10;

    static ShopLayout measure(int screenWidth,int screenHeight){
        float scale=Math.min(screenWidth/780f,screenHeight/460f);
        if(scale>=1&&scale<1.10f)scale=1;
        int w=Math.round(screenWidth/scale),h=Math.round(screenHeight/scale);
        int content=Math.min(w-28,Math.min(1070,Math.round(h*1.93f)));
        int left=(w-content)/2+8,top=(h-Math.min(h,560))/2+49,bottom=h-top+13;
        int panel=Math.round((content-6)*.681f)-16;
        int banner=Math.min(Math.round(panel/5.08f),Math.round((bottom-top)*.28f));
        int area=bottom-top-banner-TOOLBAR;
        int cardH=Math.round((area-ROWS*GAP)/(ROWS+.175f));
        return new ShopLayout(scale,w,h,left,w-left,top,bottom,panel,banner,Math.round(panel*.2f),cardH);
    }
    int navTop(){return top+bannerHeight+6;}
    int navHeight(){return bottom-navTop();}
    record Menu(int mainStep,int subStep){}
    Menu navigation(int mains,int subs){
        // 主项比子项高约 6 像素，预先为每个子项保留一行。
        int step=Math.min(30,(navHeight()+subs*6)/(mains+subs));
        return new Menu(step,Math.min(step-2,(navHeight()-step*mains)/subs));
    }
    int gridX(){return left+navWidth+GUTTER;}
    int gridY(){return top+bannerHeight+TOOLBAR;}
    int gridWidth(){return panelWidth-navWidth-GUTTER;}
    int gridHeight(){return bottom-gridY();}
    int stride(){return cardH+GAP;}
    int cardX(int column){return gridX()+(gridWidth()-SCROLLBAR+GAP)*column/COLUMNS;}
    int cardWidth(int column){return cardX(column+1)-cardX(column)-GAP;}
    int maxScroll(int size){return Math.max(0,Math.ceilDiv(size,COLUMNS)-ROWS);}
    int wheel(int scroll,double delta,int size){
        return Math.clamp(scroll-(int)Math.signum(delta),0,maxScroll(size));
    }
    int reveal(int scroll,int index,int size){
        int row=index/COLUMNS;
        return Math.clamp(scroll,Math.max(0,row-ROWS+1),Math.min(row,maxScroll(size)));
    }
    int cardY(int row,int scroll,int size){
        int end=maxScroll(size);
        if(end>0&&scroll==end)return bottom-cardH-(end+ROWS-1-row)*stride();
        return gridY()+(row-scroll)*stride();
    }
    int clippedTop(int y){return Math.max(gridY(),y);}
    int clippedHeight(int y,int height){return Math.max(0,Math.min(y+height,bottom)-clippedTop(y));}
    int thumb(int max){return Math.max(18,gridHeight()*ROWS/(max+ROWS));}
    int thumbTop(int scroll,int max){return gridY()+Math.round(scroll*(gridHeight()-thumb(max))/(float)Math.max(1,max));}
    int dragTo(int y,int max){
        int range=Math.max(1,gridHeight()-thumb(max));
        return Math.clamp(Math.round((y-gridY())*max/(float)range),0,max);
    }
}
