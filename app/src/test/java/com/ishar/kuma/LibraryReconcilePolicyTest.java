package com.ishar.kuma;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class LibraryReconcilePolicyTest {
    @Test public void batchUsesOldestAttemptAndDoesNotStarveLaterDirectories() {
        List<LibraryReconcilePolicy.DirectoryState> ds=Arrays.asList(
                new LibraryReconcilePolicy.DirectoryState("a",100,true),
                new LibraryReconcilePolicy.DirectoryState("b",200,true),
                new LibraryReconcilePolicy.DirectoryState("c",300,true));
        assertEquals(Arrays.asList("a","b"),LibraryReconcilePolicy.selectBatch(ds,310,100,2));
        List<LibraryReconcilePolicy.DirectoryState> afterAttempt=Arrays.asList(new LibraryReconcilePolicy.DirectoryState("a",410,false),ds.get(1),ds.get(2));
        assertEquals(Arrays.asList("b","c"),LibraryReconcilePolicy.selectBatch(afterAttempt,410,100,2));
    }
    @Test public void newChildIsQueuedButIndexedChildIsNot() {
        assertTrue(LibraryReconcilePolicy.shouldEnqueueChild(false,true));
        assertFalse(LibraryReconcilePolicy.shouldEnqueueChild(true,true));
        assertFalse(LibraryReconcilePolicy.shouldEnqueueChild(true,false));
        assertFalse(LibraryReconcilePolicy.shouldEnqueueChild(false,false));
    }
    @Test public void onlyCompleteNonLoadingListingMayPrune() {
        assertTrue(LibraryReconcilePolicy.mayPrune(true,false,false,false,false));
        assertFalse(LibraryReconcilePolicy.mayPrune(false,false,false,false,false));
        assertFalse(LibraryReconcilePolicy.mayPrune(true,false,true,false,false));
        assertFalse(LibraryReconcilePolicy.mayPrune(true,false,false,true,false));
        assertFalse(LibraryReconcilePolicy.mayPrune(true,false,false,false,true));
    }
    @Test public void identityIgnoresTreeGrant() {
        assertEquals(LibraryReconcilePolicy.identity("provider","doc"),LibraryReconcilePolicy.identity("provider","doc"));
        assertNotEquals(LibraryReconcilePolicy.identity("provider","doc"),LibraryReconcilePolicy.identity("provider","other"));
    }
    @Test public void fingerprintIncludesNameParentAndMetadata() {
        LibraryRules.VideoEntry a=new LibraryRules.VideoEntry("content://p/document/x","one.mp4","parent","P",1,2);
        LibraryRules.VideoEntry b=new LibraryRules.VideoEntry("content://p/document/x","two.mp4","parent","P",1,2);
        assertNotEquals(LibraryReconcilePolicy.fingerprint(Collections.singletonList(a),Collections.emptyList(),Collections.emptyList()),LibraryReconcilePolicy.fingerprint(Collections.singletonList(b),Collections.emptyList(),Collections.emptyList()));
    }
    @Test public void opaqueDocumentIdentityPreservesEncodedSlashesAndPlus(){
        assertEquals(LibraryReconcilePolicy.identityFromUri("content://p/tree/root/document/a%2Fb%2Bc"),LibraryReconcilePolicy.identityFromUri("content://p/tree/other/document/a%2Fb%2Bc"));
        assertNotEquals(LibraryReconcilePolicy.identityFromUri("content://p/document/a%2Fsame"),LibraryReconcilePolicy.identityFromUri("content://p/document/b%2Fsame"));
    }
    @Test public void recentFailedDirectoryWaitsInsteadOfStarvingOtherWork(){
        assertEquals(Collections.singletonList("b"),LibraryReconcilePolicy.selectBatch(Arrays.asList(new LibraryReconcilePolicy.DirectoryState("a",400,false),new LibraryReconcilePolicy.DirectoryState("b",0,false)),410,100,4));
    }
}
