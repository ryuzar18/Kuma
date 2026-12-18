package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;

public class ExactSeekCoordinatorTest {
    @Test public void playingAndPausedUseTheSamePureSeekPlan() {
        ExactSeekCoordinator c = new ExactSeekCoordinator();
        ExactSeekCoordinator.SeekRequest playing = c.requestOffset(1_000, 2_000_000, 300_000);
        assertEquals(301_000, playing.positionMs);
        assertNull(c.requestOffset(1_000, 2_000_000, 300_000));
        ExactSeekCoordinator.SeekRequest pausedNext = c.complete(playing.generation);
        assertEquals(601_000, pausedNext.positionMs);
    }

    @Test public void rapidThreeHundredSecondTapsAccumulateFromLogicalTarget() {
        ExactSeekCoordinator c = new ExactSeekCoordinator();
        ExactSeekCoordinator.SeekRequest first = c.requestOffset(0, 5_000_000, 300_000);
        c.requestOffset(0, 5_000_000, 300_000);
        c.requestOffset(0, 5_000_000, 300_000);
        ExactSeekCoordinator.SeekRequest finalRequest = c.complete(first.generation);
        assertEquals(900_000, finalRequest.positionMs);
    }

    @Test public void targetClampsAtBothEnds() {
        ExactSeekCoordinator c = new ExactSeekCoordinator();
        assertEquals(0, c.requestOffset(100, 1_000, -300_000).positionMs);
        c.cancel();
        assertEquals(1_000, c.requestOffset(900, 1_000, 300_000).positionMs);
    }

    @Test public void cancellationInvalidatesOldVideoRequests() {
        ExactSeekCoordinator c = new ExactSeekCoordinator();
        ExactSeekCoordinator.SeekRequest old = c.requestOffset(100, 10_000, 300);
        long oldGeneration = old.generation;
        c.cancel();
        assertNull(c.complete(oldGeneration));
        ExactSeekCoordinator.SeekRequest fresh = c.requestOffset(700, 10_000, 300);
        assertTrue(fresh.generation != oldGeneration);
        assertEquals(1_000, fresh.positionMs);
    }

    @Test public void absoluteTimelineRequestIsPreciseAndCoalesces() {
        ExactSeekCoordinator c = new ExactSeekCoordinator();
        ExactSeekCoordinator.SeekRequest first = c.requestPosition(1_234, 10_000);
        c.requestPosition(9_876, 10_000);
        ExactSeekCoordinator.SeekRequest next = c.complete(first.generation);
        assertEquals(9_876, next.positionMs);
    }
    @Test public void mixedRapidOffsetsKeepExactLogicalSum(){ExactSeekCoordinator c=new ExactSeekCoordinator();ExactSeekCoordinator.SeekRequest first=c.requestOffset(1234,5_000_000,300_000);c.requestOffset(1234,5_000_000,300_000);c.requestOffset(1234,5_000_000,-10_000);assertEquals(591234,c.complete(first.generation).positionMs);}
    @Test public void overflowCannotWrapForwardSeekToZero(){ExactSeekCoordinator c=new ExactSeekCoordinator();assertEquals(Long.MAX_VALUE,c.requestOffset(Long.MAX_VALUE-10,-1,300000).positionMs);}
    @Test public void completionWithoutNewRequestHasNoWork(){ExactSeekCoordinator c=new ExactSeekCoordinator();ExactSeekCoordinator.SeekRequest first=c.requestOffset(0,1000000,300000);assertNull(c.complete(first.generation));assertFalse(c.hasPending());}
    @Test public void queuedSeekCanReturnToInFlightTarget(){ExactSeekCoordinator c=new ExactSeekCoordinator();ExactSeekCoordinator.SeekRequest first=c.requestOffset(0,1000000,300000);c.requestOffset(0,1000000,300000);c.requestOffset(0,1000000,-300000);assertNull(c.complete(first.generation));assertFalse(c.hasPending());}
    @Test public void staleCompletionCannotReleaseANewerDispatchedSeek(){ExactSeekCoordinator c=new ExactSeekCoordinator();ExactSeekCoordinator.SeekRequest first=c.requestOffset(0,2000000,300000);c.requestOffset(0,2000000,300000);ExactSeekCoordinator.SeekRequest next=c.complete(first.generation);assertNotNull(next);assertTrue(next.generation!=first.generation);assertNull(c.complete(first.generation));assertEquals(600000,next.positionMs);}
}
