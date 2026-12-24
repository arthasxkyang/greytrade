package greytrade;

import java.util.function.IntToDoubleFunction;

/** 以箱底为基准，按世界游戏刻匀速下降。呼叫高度仅是航程上的一个参考点。 */
final class DropPath {
    static final int HEIGHT=90, TICKS_PER_BLOCK=10, DURATION=HEIGHT*TICKS_PER_BLOCK;
    static final int FRAME_TICKS=5;
    private DropPath() {}

    static double bottom(int callY,long elapsed) {
        return ((callY+(double)HEIGHT)*TICKS_PER_BLOCK-Math.max(0,elapsed))/TICKS_PER_BLOCK;
    }

    record Touch(double y,long elapsed) {}

    // 扫过上次检测至当前的完整高度区间。通常只看箱底附近两三格，区块重新加载时补查经过的路径。
    // topAt 返回本列碰撞形状的最高点（世界坐标），无碰撞返回负无穷。栅栏等可超出自身方块。
    static Touch sweep(int callY,int minY,long previous,long elapsed,IntToDoubleFunction topAt) {
        double from=bottom(callY,previous), to=bottom(callY,elapsed);
        int last=Math.max(minY,(int)Math.floor(to)-1);
        double highest=Double.NEGATIVE_INFINITY;
        for (int block=(int)Math.ceil(from)-1;block>=last;block--) {
            if (block+2<=highest) break;
            double top=topAt.applyAsDouble(block);
            if (top>=to && top<=callY+HEIGHT && top>highest) highest=top;
        }
        if (!Double.isFinite(highest)) return null;
        // 在两个检测点之间碰到半砖等非整数高度时，取首次接触的那一刻。
        long contact=(long)Math.ceil((callY+(double)HEIGHT)*TICKS_PER_BLOCK-highest*TICKS_PER_BLOCK);
        return new Touch(highest,Math.clamp(contact,Math.min(previous+1,elapsed),elapsed));
    }
}
