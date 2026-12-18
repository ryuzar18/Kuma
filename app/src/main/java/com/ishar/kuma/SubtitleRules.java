package com.ishar.kuma;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Pure rules; no URI permissions, surface or playback operations. */
public final class SubtitleRules {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private SubtitleRules() {}
    public static String extension(String name) {
        int p = name.lastIndexOf('.');
        return p < 0 ? "" : name.substring(p + 1).toLowerCase(Locale.ROOT);
    }
    public static String mime(String name) {
        switch (extension(name)) {
            case "srt": return "application/x-subrip";
            case "vtt": return "text/vtt";
            case "ass": case "ssa": return "text/x-ssa";
            default: throw new IllegalArgumentException("Choose an SRT, ASS, SSA or VTT subtitle.");
        }
    }
    public static boolean localScheme(String scheme) {
        return "content".equals(scheme) || "file".equals(scheme);
    }
    public static String validateAndDecode(String name, byte[] bytes) {
        mime(name);
        if (bytes.length == 0 || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("Subtitle must be nonempty and at most 8 MiB.");
        String text;
        try {
            if (bytes.length >= 2 && ((bytes[0] == (byte)0xff && bytes[1] == (byte)0xfe)
                    || (bytes[0] == (byte)0xfe && bytes[1] == (byte)0xff))) {
                text = StandardCharsets.UTF_16.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes)).toString();
            } else {
                text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes)).toString();
            }
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Subtitle encoding must be UTF-8 or BOM-marked UTF-16.");
        }
        text = text.replace("\uFEFF", "").replace("\r\n", "\n");
        String low = text.toLowerCase(Locale.ROOT);
        boolean valid;
        switch (extension(name)) {
            case "vtt": valid = text.trim().startsWith("WEBVTT") && text.contains("-->"); break;
            case "srt": valid = text.matches("(?s).*\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{3}\\s*-->.*"); break;
            default: valid = low.contains("[events]") && low.contains("format:") && low.contains("dialogue:");
        }
        if (!valid || text.indexOf('\u0000') >= 0)
            throw new IllegalArgumentException("This subtitle is empty, malformed or not the selected format.");
        return text;
    }
}
