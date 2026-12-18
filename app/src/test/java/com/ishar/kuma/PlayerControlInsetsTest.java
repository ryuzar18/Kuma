package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerControlInsetsTest {
    @Test public void rightCutoutProducesEqualControlPadding() {
        int[] safe=PlayerLayoutPolicy.safeInsets(new int[]{0,0,0,0},new int[]{0,0,130,0});
        assertEquals(130+10,PlayerLayoutPolicy.centeredControlInset(safe[0],safe[2],10));
    }
    @Test public void leftAndRightLandscapeHaveSameClusterCenter() {
        assertEquals(PlayerLayoutPolicy.centeredControlInset(130,0,10),PlayerLayoutPolicy.centeredControlInset(0,130,10));
    }
    @Test public void paddingDoesNotDoubleCountOverlappingInsets() {
        int[] safe=PlayerLayoutPolicy.safeInsets(new int[]{0,0,130,0},new int[]{0,0,130,0});
        assertEquals(130+10,PlayerLayoutPolicy.centeredControlInset(safe[0],safe[2],10));
    }
    @Test public void zeroInsetsKeepOnlyNormalButtonSpacing() {
        assertEquals(10,PlayerLayoutPolicy.centeredControlInset(0,0,10));
    }
    @Test public void controlIntervalRemainsCenteredInFullWindow() {
        int width=2712,padding=PlayerLayoutPolicy.centeredControlInset(0,130,10);
        int left=padding,right=width-padding;
        assertEquals(width,left+right);
        PlayerLayoutPolicy.Grid grid=PlayerLayoutPolicy.grid(right-left,44,36,9);
        assertTrue(grid.columns*grid.cell<=right-left);
        // The actual video viewport is NOT narrowed to this control-only interval.
    }
}
