package com.example.childapp.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class OfflineQueueManager {

    private static final String PREFS_NAME = "child_offline_queue_prefs";
    private static final String KEY_PENDING_ITEMS = "pending_offline_items";
    private static volatile boolean isFlushing = false;

    private OfflineQueueManager() {}

    public static boolean isInternetAvailable(@NonNull Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } else {
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        }
    }

    public static synchronized void recordOfflineEvent(
            @NonNull Context context,
            @NonNull String type,
            @NonNull String title,
            @NonNull String detail
    ) {
        try {
            SharedPreferences sp = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            JSONArray arr = getPendingArray(sp);

            JSONObject obj = new JSONObject();
            obj.put("id", "off_" + System.currentTimeMillis() + "_" + arr.length());
            obj.put("type", type);
            obj.put("title", title);
            obj.put("detail", detail);
            obj.put("timestamp", System.currentTimeMillis());
            arr.put(obj);

            sp.edit().putString(KEY_PENDING_ITEMS, arr.toString()).apply();

            if (isInternetAvailable(context)) {
                flushToAdminIfOnline(context);
            }
        } catch (Throwable ignored) {}
    }

    public static synchronized String buildOfflineReportText(@NonNull Context context) {
        SharedPreferences sp = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        JSONArray arr = getPendingArray(sp);
        boolean online = isInternetAvailable(context);

        int voiceCount = 0;
        int smsCount = 0;
        int callCount = 0;
        StringBuilder details = new StringBuilder();

        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("type", "EVENT");
            if ("VOICE".equalsIgnoreCase(type)) voiceCount++;
            else if ("SMS".equalsIgnoreCase(type)) smsCount++;
            else if ("CALL".equalsIgnoreCase(type)) callCount++;

            long ts = item.optLong("timestamp", 0L);
            String timeStr = ts > 0
                    ? DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault())
                            .format(new Date(ts))
                    : "";
            details.append(i + 1)
                    .append(". [")
                    .append(type)
                    .append("] ")
                    .append(item.optString("title", ""))
                    .append(" (")
                    .append(timeStr)
                    .append(")\n   ")
                    .append(item.optString("detail", ""))
                    .append("\n\n");
        }

        StringBuilder report = new StringBuilder();
        report.append("=== OFFLINE BUFFER REPORT ===\n");
        report.append("Network: ").append(online ? "ONLINE (Auto-Transfer Active)" : "OFFLINE (Saved Locally)").append("\n");
        report.append("Pending Items: ").append(arr.length())
                .append(" (Voice: ").append(voiceCount)
                .append(", SMS: ").append(smsCount)
                .append(", Calls: ").append(callCount).append(")\n\n");

        if (arr.length() == 0) {
            report.append("No pending offline items.");
        } else {
            report.append(details.toString());
        }
        return report.toString();
    }

    public static void flushToAdminIfOnline(@NonNull Context context) {
        if (isFlushing) return;
        if (!isInternetAvailable(context)) return;

        PrefsHelper prefs = new PrefsHelper(context.getApplicationContext());
        String deviceId = prefs.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        SharedPreferences sp = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        JSONArray arr = getPendingArray(sp);
        if (arr.length() == 0) return;

        isFlushing = true;
        final JSONArray snapshotArr = arr;

        new Thread(() -> {
            try {
                DatabaseReference devRef = FirebaseDatabase.getInstance()
                        .getReference("devices")
                        .child(deviceId);

                for (int i = 0; i < snapshotArr.length(); i++) {
                    JSONObject item = snapshotArr.optJSONObject(i);
                    if (item == null) continue;
                    String type = item.optString("type", "EVENT");
                    String title = item.optString("title", "");
                    String detail = item.optString("detail", "");
                    long ts = item.optLong("timestamp", System.currentTimeMillis());

                    Map<String, Object> entry = new HashMap<>();
                    entry.put("type", type);
                    entry.put("title", title);
                    entry.put("detail", detail);
                    entry.put("offlineCapturedAt", ts);
                    entry.put("uploadedAt", ServerValue.TIMESTAMP);

                    if ("VOICE".equalsIgnoreCase(type)) {
                        devRef.child("oneWayVoiceLogs").push().setValue(entry);
                    } else if ("SMS".equalsIgnoreCase(type)) {
                        devRef.child("offlineSmsQueue").push().setValue(entry);
                    } else if ("CALL".equalsIgnoreCase(type)) {
                        devRef.child("offlineCallQueue").push().setValue(entry);
                    } else {
                        devRef.child("offlineEvents").push().setValue(entry);
                    }
                }

                devRef.child("lastOfflineFlushAt").setValue(ServerValue.TIMESTAMP);

                synchronized (OfflineQueueManager.class) {
                    sp.edit().putString(KEY_PENDING_ITEMS, new JSONArray().toString()).apply();
                }
            } catch (Throwable ignored) {
            } finally {
                isFlushing = false;
            }
        }).start();
    }

    private static JSONArray getPendingArray(SharedPreferences sp) {
        String raw = sp.getString(KEY_PENDING_ITEMS, "[]");
        try {
            return new JSONArray(raw);
        } catch (Throwable e) {
            return new JSONArray();
        }
    }
}
