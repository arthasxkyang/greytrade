package greytrade;

/** 单箱、双箱和大比例界面均不得盖住箱格与玩家背包。 */
public final class RevealLayoutTest {
    public static void main(String[] args) {
        int cases = 0;
        for (int sw=320; sw<=1080; sw+=5) for (int sh=240; sh<=540; sh+=9) {
            for (int h : new int[] {166, 222}) {
                int x=(sw-176)/2, y=(sh-h)/2;
                var slot=RevealLayout.place(sw,sh,x,y,176,h,p->false);
                assert slot!=null && !slot.strip();
                assert slot.x()>=2 && slot.x()+slot.width()<x;
                assert slot.y()>=2 && slot.y()+slot.height()<=sh-2;
                assert !slot.intersects(x,y,176,h);
                var moved=RevealLayout.place(sw,sh,x,y,176,h,p->p.intersects(0,0,76,72));
                assert moved!=null && !moved.intersects(0,0,76,72);
                assert !moved.intersects(x,y,176,h);
                cases++;
            }
        }
        var strip=RevealLayout.place(300,244,62,39,176,166,p->false);
        assert strip!=null && strip.strip() && strip.y()+strip.height()<39;
        var bottom=RevealLayout.place(300,244,62,39,176,166,p->p.y()<39);
        assert bottom!=null && bottom.strip() && bottom.y()>205;
        assert RevealLayout.place(480,300,152,67,176,166,p->true)==null;
        assert RevealLayout.place(196,166,10,0,176,166,p->false)==null;
        System.out.println("搜获面板布局检查通过 "+cases+" 组");
    }
}
