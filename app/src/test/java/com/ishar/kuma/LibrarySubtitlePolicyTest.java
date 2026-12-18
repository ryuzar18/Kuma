package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;

public class LibrarySubtitlePolicyTest {
    @Test public void firstRequestStartsInsideReservedRange(){assertEquals(6000,LibrarySubtitlePolicy.nextRequestCode(0));}
    @Test public void replacingRequestUsesDifferentCode(){assertNotEquals(6000,LibrarySubtitlePolicy.nextRequestCode(6000));}
    @Test public void rangeWrapsWithinActivityRequestLimit(){assertEquals(6000,LibrarySubtitlePolicy.nextRequestCode(16000));assertTrue(LibrarySubtitlePolicy.isRequestCode(16000));}
    @Test public void folderPickerAndOldPlayerCodesAreNotConsumed(){assertFalse(LibrarySubtitlePolicy.isRequestCode(44));assertFalse(LibrarySubtitlePolicy.isRequestCode(45));assertFalse(LibrarySubtitlePolicy.isRequestCode(202));}
    @Test public void invalidPreviousCodeCannotEscapeReservedRange(){assertEquals(6000,LibrarySubtitlePolicy.nextRequestCode(Integer.MAX_VALUE));assertFalse(LibrarySubtitlePolicy.isRequestCode(-1));assertFalse(LibrarySubtitlePolicy.isRequestCode(16001));}
    @Test public void subtitleAssociationUsesTheOriginNotAnotherRow(){assertTrue(SubtitleRoundTripContract.sameVideo("content://p/tree/a/document/video1","content://p/tree/a/document/video1"));assertFalse(SubtitleRoundTripContract.sameVideo("content://p/tree/a/document/video1","content://p/tree/a/document/video2"));}
}
