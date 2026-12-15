package com.example.childapp.youtube;

import android.content.Context;
import android.text.TextUtils;
import com.example.childapp.youtube.YouTubeModels.VideoItem;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WatchHistoryStore {
    private static final String PREF = "yt_history_v3", KEY = "items";
    private WatchHistoryStore() {}

    public static List<VideoItem> load(Context ctx) {
        List<VideoItem> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]"));
            Map<String, VideoItem> map = new LinkedHashMap<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i); if (o == null) continue;
                String id = o.optString("id", ""); if (TextUtils.isEmpty(id) || map.containsKey(id)) continue;
                String av = o.optString("avatar", ""), dt = o.optString("date", "");
                map.put(id, new VideoItem(id, o.optString("url", ""), o.optString("title", ""), o.optString("channel", "YouTube"),
                        o.optString("thumb", ""), TextUtils.isEmpty(av) ? null : av, o.optLong("dur", 0), o.optLong("views", 0),
                        TextUtils.isEmpty(dt) ? null : dt, o.optLong("pos", 0)));
            }
            list.addAll(map.values());
        } catch (Exception ignored) {}
        return list;
    }

    public static void saveList(Context ctx, List<VideoItem> items) {
        JSONArray arr = new JSONArray();
        Map<String, VideoItem> u = new LinkedHashMap<>();
        for (VideoItem v : items) if (v != null && !TextUtils.isEmpty(v.id) && !u.containsKey(v.id) && u.size() < 50) u.put(v.id, v);
        for (VideoItem v : u.values()) {
            try {
                JSONObject o = new JSONObject(); o.put("id", v.id); o.put("url", v.url); o.put("title", v.title);
                o.put("channel", v.channelName); o.put("thumb", v.thumbnailUrl); o.put("avatar", v.avatarUrl != null ? v.avatarUrl : "");
                o.put("dur", v.durationSec); o.put("views", v.viewCount); o.put("date", v.uploadDate != null ? v.uploadDate : ""); o.put("pos", v.lastPositionMs);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply();
    }

    public static long getSavedPosition(Context ctx, String id) {
        for (VideoItem v : load(ctx)) if (v.id.equals(id)) return v.lastPositionMs;
        return 0L;
    }

    public static void clear(Context ctx) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }
}
