package com.ishar.kuma;

/** Pixel-based rules shared by the real player layout and JVM regression tests. */
public final class PlayerLayoutPolicy {
    private PlayerLayoutPolicy() { }
    /** System-bar insets may already include the cutout; never add the two. */
    public static int[] safeInsets(int[] bars, int[] cutout) {
        int[] safe = new int[4];
        for (int i=0;i<4;i++) safe[i]=Math.max(0,Math.max(bars[i],cutout[i]));
        return safe;
    }
    /** Symmetric chrome-only padding keeps the cluster at the window center. */
    public static int centeredControlInset(int left,int right,int base) {
        return Math.max(0,Math.max(left,right))+Math.max(0,base);
    }
    public static final class Grid {
        public final int columns, rows, cell;
        private Grid(int columns,int rows,int cell) { this.columns=columns;this.rows=rows;this.cell=cell; }
    }
    /** Prefer one tightly grouped row; wrap rather than overlap or scroll off-screen. */
    public static Grid grid(int available,int preferredCell,int minimumCell,int count) {
        if(count<1)throw new IllegalArgumentException("No controls");
        available=Math.max(1,available);minimumCell=Math.max(1,minimumCell);
        int columns=Math.min(count,Math.max(1,available/minimumCell));
        int cell=Math.max(1,Math.min(preferredCell,available/columns));
        return new Grid(columns,(count+columns-1)/columns,cell);
    }
}
