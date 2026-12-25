package greytrade;

import java.util.function.Predicate;

/** 只在容器外寻找空位。左侧留给搜获物，右侧优先留给 JEI。 */
record RevealLayout(int x, int y, int width, int height, boolean strip) {
    boolean intersects(int left, int top, int w, int h) {
        return w>0 && h>0 && left<x+width && top<y+height && left+w>x && top+h>y;
    }

    static RevealLayout place(int sw, int sh, int left, int top, int w, int h,
                              Predicate<RevealLayout> occupied) {
        int panelWidth = Math.min(92, left-7);
        int panelHeight = panelWidth>=80 ? 144 : 120;
        // 左上角的任务栏或其他模组按钮可能占据前几行。
        if (panelWidth>=64 && sh>=panelHeight+4) {
            int start = Math.clamp(top, 2, sh-panelHeight-2);
            for (int y=start; y<=sh-panelHeight-2; y+=4) {
                var panel = new RevealLayout(left-5-panelWidth, y, panelWidth, panelHeight, false);
                if (!occupied.test(panel)) return panel;
            }
        }
        int width = Math.min(sw-4, 176);
        if (width<120) return null;
        int x = Math.clamp(left+(w-width)/2, 2, sw-2-width);
        var above = new RevealLayout(x, top-33, width, 30, true);
        if (above.y>=2 && !occupied.test(above)) return above;
        var below = new RevealLayout(x, top+h+3, width, 30, true);
        if (below.y+below.height<=sh-2 && !occupied.test(below)) return below;
        // 双箱和大比例 GUI 可能不留上下边距，最后尝试右侧小面板。
        var right = new RevealLayout(left+w+5, Math.max(2, top), 64, 120, false);
        return right.x+right.width<=sw-2 && right.y+right.height<=sh-2 && !occupied.test(right)
                ? right : null;
    }
}
