package com.ishar.kuma;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class MoveDestinationPolicyTest {
    private static final String ROOT="content://docs/tree/primary%3AMovies/document/primary%3AMovies";
    private static final String CHILD="content://docs/tree/primary%3AMovies/document/primary%3AMovies%2FDrama";
    @Test public void treeAliasPreservesIdentity(){assertTrue(MoveDestinationPolicy.sameDocument(ROOT,"content://docs/document/primary%3AMovies"));assertTrue(MoveDestinationPolicy.sameProvider(ROOT,CHILD));}
    @Test public void eligibleCandidateIsNotRejectedWithoutCollision(){assertTrue(MoveDestinationPolicy.eligible(ROOT,CHILD,ROOT,ROOT,"new.mkv",Arrays.asList("other.mkv")));}
    @Test public void currentSourceFolderIsNotAnEligibleDestination(){assertFalse(MoveDestinationPolicy.eligible(ROOT,ROOT,ROOT,ROOT,"new.mkv",Collections.emptyList()));}
    @Test public void caseInsensitiveCollisionIsRejected(){assertTrue(MoveDestinationPolicy.hasCollision(Arrays.asList("Movie.mkv"),"movie.MKV"));assertFalse(MoveDestinationPolicy.eligible(ROOT,CHILD,ROOT,ROOT,"Movie.mkv",Arrays.asList("movie.MKV")));}
    @Test public void unrelatedNamesDoNotCollide(){assertFalse(MoveDestinationPolicy.hasCollision(Arrays.asList("Movie.mkv"),"Other.mkv"));}
    @Test public void differentProviderIsRejected(){assertFalse(MoveDestinationPolicy.sameProvider(ROOT,"content://other/tree/x/document/x"));}
    @Test public void differentTreeBindingIsRejected(){assertFalse(MoveDestinationPolicy.isInsideRoot(ROOT,"content://docs/tree/other/document/other%2FNope"));}
    @Test public void opaqueDocumentIdsDoNotNeedPathPrefixes(){assertTrue(MoveDestinationPolicy.isInsideRoot("content://docs/tree/root-token","content://docs/tree/root-token/document/opaque-child-27"));}
    @Test public void providerIdIsDecodedOnlyOnce(){assertEquals("opaque%2Fid",MoveDestinationPolicy.documentId("content://docs/tree/root/document/opaque%252Fid"));}
    @Test public void literalPlusAndEncodedPlusAreTheSameId(){assertTrue(MoveDestinationPolicy.sameDocument("content://docs/tree/root/document/a+b","content://docs/document/a%2Bb"));assertEquals("a+b",MoveDestinationPolicy.documentId("content://docs/document/a+b"));}
    @Test public void parentAliasIsStillSelf(){assertTrue(MoveDestinationPolicy.isCurrentParent("content://docs/tree/root/document/id%2F7","content://docs/tree/other/document/id%2F7"));}
    @Test public void matchingIncomingNamesRejectTheWholeUnsafeBatch(){assertTrue(MoveDestinationPolicy.duplicateNames(Arrays.asList("one.mp4","ONE.MP4")));assertFalse(MoveDestinationPolicy.duplicateNames(Arrays.asList("one.mp4","two.mp4")));}
    @Test public void plainPathPrefixIsNotAuthorityToMove(){assertFalse(MoveDestinationPolicy.isInsideRoot("content://docs/tree/root","content://docs/document/root%2Ffake"));}
}
