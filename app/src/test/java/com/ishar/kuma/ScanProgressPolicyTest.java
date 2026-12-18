package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;

public class ScanProgressPolicyTest {
    @Test public void firstDirectoryPublishesProgress() {
        assertTrue(new ScanProgressPolicy(200).shouldPublish(0,0,0,0));
    }
    @Test public void firstVideoBypassesEmptyDirectoryThrottle() {
        ScanProgressPolicy p=new ScanProgressPolicy(200);
        assertTrue(p.shouldPublish(0,0,0,0));
        // A child contains video immediately; the next child may block for minutes.
        assertTrue(p.shouldPublish(10,1,0,0));
    }
    @Test public void subsequentChangesAreThrottled() {
        ScanProgressPolicy p=new ScanProgressPolicy(200);
        assertTrue(p.shouldPublish(0,1,0,0));
        assertFalse(p.shouldPublish(100,2,0,0));
        assertTrue(p.shouldPublish(200,2,0,0));
    }
    @Test public void unchangedSnapshotDoesNotRebuildUi() {
        ScanProgressPolicy p=new ScanProgressPolicy(200);
        assertTrue(p.shouldPublish(0,1,1,0));
        assertFalse(p.shouldPublish(1000,1,1,0));
    }
    @Test public void sidecarsAndWarningsPublishAfterInterval() {
        ScanProgressPolicy p=new ScanProgressPolicy(200);
        p.shouldPublish(0,1,0,0);
        assertTrue(p.shouldPublish(200,1,1,0));
        assertTrue(p.shouldPublish(400,1,1,1));
    }
    @Test public void replacementHasIndependentFirstVideoState() {
        ScanProgressPolicy old=new ScanProgressPolicy(200);old.shouldPublish(0,10,0,0);
        ScanProgressPolicy replacement=new ScanProgressPolicy(200);
        assertTrue(replacement.shouldPublish(1,1,0,0));
    }
}
