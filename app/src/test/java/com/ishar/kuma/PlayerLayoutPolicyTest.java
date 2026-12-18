package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerLayoutPolicyTest {
    @Test public void duplicatedCutoutInsetIsNotAddedTwice() {
        assertArrayEquals(new int[]{48,0,0,0},PlayerLayoutPolicy.safeInsets(new int[]{48,0,0,0},new int[]{48,0,0,0}));
    }
    @Test public void reverseLandscapeMovesSafeInsetWithoutAccumulating() {
        assertArrayEquals(new int[]{0,0,48,0},PlayerLayoutPolicy.safeInsets(new int[]{0,0,0,0},new int[]{0,0,48,0}));
    }
    @Test public void fullScreenWithoutCutoutHasNoArtificialLeftGutter() {
        assertArrayEquals(new int[]{0,0,0,0},PlayerLayoutPolicy.safeInsets(new int[]{0,0,0,0},new int[]{0,0,0,0}));
    }
    @Test public void barsAndCutoutUseIndependentEdgeMaxima() {
        assertArrayEquals(new int[]{48,24,0,12},PlayerLayoutPolicy.safeInsets(new int[]{0,24,0,12},new int[]{48,0,0,0}));
    }
    @Test public void wideScreenKeepsCompactNineIconRow() {
        PlayerLayoutPolicy.Grid grid=PlayerLayoutPolicy.grid(900,44,36,9);
        assertEquals(9,grid.columns);assertEquals(1,grid.rows);assertEquals(44,grid.cell);
        assertTrue(grid.columns*grid.cell<900);
    }
    @Test public void smallerWidthCompressesBeforeWrapping() {
        PlayerLayoutPolicy.Grid grid=PlayerLayoutPolicy.grid(9*38,44,36,9);
        assertEquals(9,grid.columns);assertEquals(38,grid.cell);assertEquals(1,grid.rows);
    }
    @Test public void narrowWindowWrapsWithoutOverlappingOrClipping() {
        PlayerLayoutPolicy.Grid grid=PlayerLayoutPolicy.grid(280,44,36,9);
        assertTrue(grid.rows>1);assertTrue(grid.columns*grid.cell<=280);
        assertTrue(grid.columns*grid.rows>=9);
    }
    @Test public void evenTinyWindowProducesValidCells() {
        PlayerLayoutPolicy.Grid grid=PlayerLayoutPolicy.grid(12,44,36,9);
        assertEquals(1,grid.columns);assertEquals(9,grid.rows);assertEquals(12,grid.cell);
    }
    @Test public void mirroredCutoutInsetsKeepTheControlClusterCentered() {
        assertEquals(PlayerLayoutPolicy.centeredControlInset(48,12,10),PlayerLayoutPolicy.centeredControlInset(12,48,10));
        assertEquals(58,PlayerLayoutPolicy.centeredControlInset(48,12,10));
    }
    @Test public void compactAndLargerTouchCellsNeverExceedAvailableWidth() {
        for(int width=1;width<=640;width++){
            PlayerLayoutPolicy.Grid compact=PlayerLayoutPolicy.grid(width,44,36,9);
            assertTrue(compact.columns*compact.cell<=width);
            assertTrue(compact.columns*compact.rows>=9);
            PlayerLayoutPolicy.Grid larger=PlayerLayoutPolicy.grid(width,56,48,9);
            assertTrue(larger.columns*larger.cell<=width);
            assertTrue(larger.columns*larger.rows>=9);
        }
    }
}
