package com.ishar.kuma;
import org.junit.Test;
import static org.junit.Assert.*;

/** These test contract decisions, not Intent dispatch, grants or a physical app round trip. */
public class SubtitleRoundTripContractTest {
    @Test public void exactExternalContractIsStable(){
        assertEquals("com.subtitlehunter.android",SubtitleRoundTripContract.PACKAGE);
        assertEquals("com.subtitlehunter.android.MainActivity",SubtitleRoundTripContract.ACTIVITY);
        assertEquals("com.subtitlehunter.android.action.SEARCH_SUBTITLE",SubtitleRoundTripContract.ACTION_SEARCH);
        assertEquals("com.subtitlehunter.android.extra.QUERY",SubtitleRoundTripContract.EXTRA_QUERY);
        assertEquals("com.subtitlehunter.android.extra.SUBTITLE_NAME",SubtitleRoundTripContract.EXTRA_SUBTITLE_NAME);
        assertEquals("com.subtitlehunter.android.extra.SUBTITLE_URI",SubtitleRoundTripContract.EXTRA_SUBTITLE_URI);
    }
    @Test public void acceptsContentResults(){
        assertTrue(SubtitleRoundTripContract.validContentUriText("content://provider/tree/root/document/subtitle.srt"));
        assertTrue(SubtitleRoundTripContract.validContentUriText("content://provider/document/abc%3A123"));
    }
    @Test public void rejectsNetworkFileMissingAndMalformedUris(){
        for(String value:new String[]{null,"","https://example.com/a.srt","file:///sdcard/a.srt","content:///a.srt","content://provider/a b.srt"})assertFalse(SubtitleRoundTripContract.validContentUriText(value));
    }
    @Test public void recognizesSupportedSubtitleFormats(){
        for(String name:new String[]{"a.SRT","a.ass","a.ssa","a.vtt"})assertTrue(SubtitleRoundTripContract.isSupportedName(name));
        for(String name:new String[]{null,"","a.sup","a.mp4"})assertFalse(SubtitleRoundTripContract.isSupportedName(name));
    }
    @Test public void originDoesNotFollowNextVideo(){
        assertTrue(SubtitleRoundTripContract.sameVideo("content://p/a","content://p/a"));
        assertFalse(SubtitleRoundTripContract.sameVideo("content://p/a","content://p/b"));
        assertFalse(SubtitleRoundTripContract.sameVideo(null,null));
    }
    @Test public void copyLimitMatchesExistingSubtitleValidator(){assertEquals(SubtitleRules.MAX_BYTES,SubtitleRoundTripContract.MAX_COPY_BYTES);}
}
