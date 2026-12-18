package com.ishar.kuma;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;

public class SubtitleAndPickerTest {
    private String validate(String name,String text) {return SubtitleRules.validateAndDecode(name,text.getBytes(StandardCharsets.UTF_8));}
    @Test public void acceptsAllRequestedFormats() {
        assertTrue(validate("film.srt","1\n00:00:01,000 --> 00:00:02,000\nHello\n").contains("Hello"));
        assertTrue(validate("film.vtt","WEBVTT\n\n00:01.000 --> 00:02.000\nHello").contains("Hello"));
        String ass="[Script Info]\n[Events]\nFormat: Layer, Start, End, Style, Text\nDialogue: 0,0:00:01.00,0:00:02.00,Default,Hello";
        assertEquals("text/x-ssa",SubtitleRules.mime("f.ASS")); assertTrue(validate("film.ass",ass).contains("Hello")); assertTrue(validate("film.ssa",ass).contains("Hello"));
    }
    @Test public void normalizesUtf8BomAndCrLf() {assertFalse(validate("f.vtt","\uFEFFWEBVTT\r\n\r\n00:01.000 --> 00:02.000\r\nHello").contains("\r"));}
    @Test public void acceptsBomMarkedUtf16() {String s="WEBVTT\n\n00:01.000 --> 00:02.000\nHello";assertEquals(s,SubtitleRules.validateAndDecode("f.vtt",s.getBytes(StandardCharsets.UTF_16)));}
    @Test(expected=IllegalArgumentException.class) public void rejectsInvalidEncoding() {SubtitleRules.validateAndDecode("f.srt",new byte[]{(byte)0xc3,(byte)0x28});}
    @Test(expected=IllegalArgumentException.class) public void rejectsEmpty() {validate("f.srt","");}
    @Test(expected=IllegalArgumentException.class) public void rejectsWrongFormat() {validate("f.srt","<html>Not a subtitle</html>");}
    @Test(expected=IllegalArgumentException.class) public void rejectsOversize() {SubtitleRules.validateAndDecode("f.srt",new byte[SubtitleRules.MAX_BYTES+1]);}
    @Test(expected=IllegalArgumentException.class) public void rejectsUnsupportedExtension() {SubtitleRules.mime("film.sup");}
    @Test public void rejectsNetworkSchemes() {assertFalse(SubtitleRules.localScheme("https"));assertFalse(SubtitleRules.localScheme("http"));assertFalse(SubtitleRules.localScheme(null));assertTrue(SubtitleRules.localScheme("content"));assertTrue(SubtitleRules.localScheme("file"));}
    @Test public void pickerRetainsPlayerAcrossStopUntilCancelled() {PickerState p=new PickerState();p.begin(125000,true);assertTrue(p.retainPlayerOnStop());p.finish();assertFalse(p.pending);assertEquals(125000,p.position);assertTrue(p.playWhenReady);}
    @Test public void pausedVideoRemainsPausedAfterPickerSelection() {PickerState p=new PickerState();p.begin(8000,false);p.finish();assertEquals(8000,p.position);assertFalse(p.playWhenReady);}
    @Test public void pickerClampsNegativePosition() {PickerState p=new PickerState();p.begin(-2,false);assertEquals(0,p.position);}
}
