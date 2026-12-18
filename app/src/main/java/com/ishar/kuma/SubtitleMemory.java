package com.ishar.kuma;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Remembers a validated private copy, not a potentially expiring provider grant. */
final class SubtitleMemory {
    static final String MANUAL = "manual", OFF = "off", AUTO = "auto";
    private final SharedPreferences prefs;
    private final File directory;
    SubtitleMemory(Context context) {
        prefs = context.getSharedPreferences("subtitle_choices_v2", Context.MODE_PRIVATE);
        directory = new File(context.getFilesDir(), "subtitles");
    }
    String mode(String video) { return prefs.getString(SubtitleIdentity.key(video) + ".mode", AUTO); }
    File file(String video) {
        String name = prefs.getString(SubtitleIdentity.key(video) + ".file", null);
        if (name == null || !new File(name).getName().equals(name)) return null;
        File result = new File(directory, name);
        return result.isFile() ? result : null;
    }
    /** Returns video URIs whose remembered subtitle file still exists privately. */
    Set<String> availableVideoUris(Collection<String> videos) {
        if (videos == null || videos.isEmpty()) return Collections.emptySet();
        Map<String, ?> snapshot = prefs.getAll();
        Set<String> result = new HashSet<>();
        for (String video : videos) {
            if (video == null || video.isEmpty()) continue;
            String key;
            try { key = SubtitleIdentity.key(video); }
            catch (IllegalArgumentException ignored) { continue; }
            Object value = snapshot.get(key + ".file");
            if (!(value instanceof String)) continue;
            String name = (String) value;
            if (name.isEmpty() || !new File(name).getName().equals(name)) continue;
            if (new File(directory, name).isFile()) result.add(video);
        }
        return result.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(result);
    }
    String label(String video) { return prefs.getString(SubtitleIdentity.key(video) + ".label", "Subtitle.srt"); }
    void remember(String video, File file, String label) {
        String key = SubtitleIdentity.key(video);
        prefs.edit().putString(key + ".mode", MANUAL).putString(key + ".file", file.getName()).putString(key + ".label", label).apply();
    }
    void mode(String video, String mode) { prefs.edit().putString(SubtitleIdentity.key(video) + ".mode", mode).apply(); }
    /** Remove only the association after confirmed deletion, never delete a subtitle file. */
    void forget(String video){String key=SubtitleIdentity.key(video);prefs.edit().remove(key+".mode").remove(key+".file").remove(key+".label").apply();}
    /** Keep the same private subtitle copy when a provider returns a new document URI. */
    void transfer(String before,String after) {
        if(before==null||after==null||before.equals(after))return;
        String source=SubtitleIdentity.key(before), target=SubtitleIdentity.key(after);
        SharedPreferences.Editor e=prefs.edit().putString(target+".mode",mode(before));
        String name=prefs.getString(source+".file",null);
        if(name!=null&&new File(name).getName().equals(name))e.putString(target+".file",name).putString(target+".label",label(before));
        else e.remove(target+".file").remove(target+".label");
        e.apply();
    }
}
