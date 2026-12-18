package com.ishar.kuma;

import android.content.Intent;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

/** Pure policy tests: no Android Uri parsing or framework-dependent ancestry assumptions. */
public class LibraryAccessManagerPolicyTest {
    @Test public void identityUsesProviderAndOpaqueDocumentId() {
        assertEquals("p|primary:foo", LibraryAccessManager.Policy.identity("content://p/tree/primary%3Afoo"));
        assertEquals("p|a+b", LibraryAccessManager.Policy.identity("content://p/tree/primary%3Afoo/document/a%2Bb"));
        assertFalse(LibraryAccessManager.Policy.equivalent("content://p/tree/primary%3Afoo", "content://p/tree/primary%3Afoo/document/a%2Bb"));
    }
    @Test public void equivalentTreeAliasesIgnoreEncodingButNotProvider() {
        assertTrue(LibraryAccessManager.Policy.equivalent("content://p/tree/primary%3Afoo", "content://p/tree/primary:foo"));
        assertFalse(LibraryAccessManager.Policy.equivalent("content://p/tree/primary%3Afoo", "content://q/tree/primary%3Afoo"));
    }
    @Test public void staticScopeDoesNotTreatOpaquePrefixAsAncestry() {
        assertFalse(LibraryAccessManager.Policy.selectedScope("content://p/tree/root/document/root%2Fchild", Arrays.asList("content://p/tree/root")));
        assertFalse(LibraryAccessManager.Policy.selectedScope("content://p/tree/root/document/rootish%2Fchild", Arrays.asList("content://p/tree/root")));
        assertTrue(LibraryAccessManager.Policy.selectedScope("content://p/tree/root", Arrays.asList("content://p/tree/root")));
    }
    @Test public void literalPlusIsNotAFormSpace(){assertTrue(SafDocumentIdentity.equivalent("content://p/tree/a+b","content://p/tree/a%2Bb"));assertFalse(SafDocumentIdentity.equivalent("content://p/tree/a+b","content://p/tree/a%20b"));}
    @Test public void invalidIdentitiesNeverMatch(){assertFalse(SafDocumentIdentity.equivalent("content://p/tree/","content://p/tree/"));assertFalse(SafDocumentIdentity.equivalent("content://p/not-a-document","content://p/not-a-document"));assertEquals("",SafDocumentIdentity.identity("https://p/tree/id"));}
    @Test public void writeWithoutPersistedReadDoesNotMakeALibraryRoot(){assertEquals(0,SafDocumentIdentity.grantRank(false,true));assertEquals(0,SafDocumentIdentity.grantRank(false,false));assertEquals(1,SafDocumentIdentity.grantRank(true,false));assertEquals(2,SafDocumentIdentity.grantRank(true,true));}
    @Test public void onlyReadablePickerResultsAreEligibleForPersistence(){
        assertEquals(LibraryAccessManager.Policy.ReturnedMode.READ_ONLY,LibraryAccessManager.Policy.returnedMode(true,true,false));
        assertEquals(LibraryAccessManager.Policy.ReturnedMode.READ_WRITE,LibraryAccessManager.Policy.returnedMode(true,true,true));
        assertEquals(LibraryAccessManager.Policy.ReturnedMode.INVALID,LibraryAccessManager.Policy.returnedMode(true,false,true));
        assertEquals(LibraryAccessManager.Policy.ReturnedMode.INVALID,LibraryAccessManager.Policy.returnedMode(false,true,true));
    }
    @Test public void cleanupReleasesOnlyModesAddedByThisAttempt(){
        int read=Intent.FLAG_GRANT_READ_URI_PERMISSION,write=Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        assertEquals(write,LibraryAccessManager.Policy.newlyPersistedFlags(read|write,read));
        assertEquals(read|write,LibraryAccessManager.Policy.newlyPersistedFlags(read|write,0));
        assertEquals(0,LibraryAccessManager.Policy.newlyPersistedFlags(read,read));
    }
    @Test public void opaqueSlashInsideIdIsNotAncestryProof(){assertFalse(SafDocumentIdentity.selectedEquivalent("content://p/tree/root/document/root%2Fnested",Arrays.asList("content://p/tree/root")));}
    @Test public void differentAndroidUsersAreDifferentProviders(){assertFalse(SafDocumentIdentity.equivalent("content://10@p/tree/root","content://11@p/tree/root"));}
}
