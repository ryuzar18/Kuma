package com.ishar.kuma;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Small per-launch queue snapshots kept outside Binder extras. */
public final class VideoQueueStore {
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final int MAX_ENTRIES = 100000, MAX_BYTES = 16 * 1024 * 1024;
    private static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
    private VideoQueueStore() { }

    public static VideoQueue load(Context context, String id) {
        if (context == null || !validId(id)) return null;
        File file = file(context, id);
        try {
            if (!file.isFile() || file.length() <= 0 || file.length() > MAX_BYTES) return null;
            byte[] bytes = Files.readAllBytes(file.toPath());
            if (bytes.length > MAX_BYTES) return null;
            JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONArray array = root.optJSONArray("entries");
            if (array == null || array.length() > MAX_ENTRIES) return null;
            ArrayList<VideoQueue.Entry> entries = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) return null;
                String uri = item.optString("uri", null);
                if (!validLocalUri(uri)) return null;
                JSONArray uris = item.optJSONArray("sidecarUris");
                JSONArray names = item.optJSONArray("sidecarNames");
                if (uris == null || names == null || uris.length() != names.length()) return null;
                ArrayList<String> su = new ArrayList<>(), sn = new ArrayList<>();
                if (uris.length() > 1000) return null;
                for (int j = 0; j < uris.length(); j++) {
                    String sideUri = uris.optString(j, null), sideName = names.optString(j, null);
                    if (!validLocalUri(sideUri) || sideName == null || sideName.length() > 4096) return null;
                    su.add(sideUri); sn.add(sideName);
                }
                entries.add(new VideoQueue.Entry(uri, su, sn));
            }
            return new VideoQueue(entries);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean save(Context context, String id, VideoQueue queue) {
        if (context == null || !validId(id) || queue == null || queue.entries().size() > MAX_ENTRIES) return false;
        File dir = context.getFilesDir();
        File target = file(context, id), temp = new File(dir, target.getName() + ".tmp");
        try {
            cleanup(dir);
            JSONArray array = new JSONArray();
            for (VideoQueue.Entry entry : queue.entries()) {
                if (entry == null || !validLocalUri(entry.uri) || entry.sidecarUris.size() != entry.sidecarNames.size()
                        || entry.sidecarUris.size() > 1000) return false;
                JSONObject item = new JSONObject().put("uri", entry.uri);
                JSONArray uris = new JSONArray(), names = new JSONArray();
                for (int i = 0; i < entry.sidecarUris.size(); i++) {
                    String u = entry.sidecarUris.get(i), n = entry.sidecarNames.get(i);
                    if (!validLocalUri(u) || n == null || n.length() > 4096) return false;
                    uris.put(u); names.put(n);
                }
                item.put("sidecarUris", uris).put("sidecarNames", names);
                array.put(item);
            }
            byte[] bytes = new JSONObject().put("entries", array).toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) return false;
            Files.write(temp.toPath(), bytes);
            if (!temp.renameTo(target)) { temp.delete(); return false; }
            return true;
        } catch (Exception ignored) {
            temp.delete(); return false;
        }
    }

    private static boolean validId(String id) { return id != null && SAFE_ID.matcher(id).matches(); }
    private static boolean validLocalUri(String value) {
        if (value == null || value.length() > 8192) return false;
        try { Uri uri = Uri.parse(value); return SubtitleRules.localScheme(uri.getScheme()); }
        catch (Exception e) { return false; }
    }
    private static File file(Context context, String id) { return new File(context.getFilesDir(), "playback_queue_" + id + ".json"); }
    private static void cleanup(File dir) {
        File[] files = dir.listFiles((d, name) -> name.startsWith("playback_queue_") && name.endsWith(".json"));
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - MAX_AGE_MS;
        for (File file : files) if (file.lastModified() > 0 && file.lastModified() < cutoff) file.delete();
    }
}
