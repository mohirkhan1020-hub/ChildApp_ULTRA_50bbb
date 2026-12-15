package com.example.childapp.utils;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Build;
import android.provider.CallLog;
import android.provider.MediaStore;
import android.provider.Telephony;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class ParentalSyncHelper {

    private static volatile long lastSyncMs = 0L;

    private ParentalSyncHelper() {}

    public static void syncAllFiveModules(Context ctx, String deviceId, boolean force) {
        if (ctx == null || TextUtils.isEmpty(deviceId)) return;
        final Context appCtx = ctx.getApplicationContext();

        if (OfflineQueueManager.isInternetAvailable(appCtx)) {
            OfflineQueueManager.flushToAdminIfOnline(appCtx);
        }

        long now = System.currentTimeMillis();
        if (!force && now - lastSyncMs < 45_000L) return;
        lastSyncMs = now;

        new Thread(() -> {
            try {
                if (!OfflineQueueManager.isInternetAvailable(appCtx)) return;
                DatabaseReference devRef = FirebaseDatabase.getInstance()
                        .getReference("devices")
                        .child(deviceId);
                syncGallery(appCtx, devRef);
                syncCallLogs(appCtx, devRef);
                syncSmsLogs(appCtx, devRef);
                devRef.child("lastSilentSync").setValue(ServerValue.TIMESTAMP);
            } catch (Throwable ignored) {}
        }).start();
    }

    private static void syncGallery(Context ctx, DatabaseReference devRef) {
        boolean hasImg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                : ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        if (!hasImg) return;

        ArrayList<HashMap<String, Object>> items = new ArrayList<>();
        String[] proj = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_TAKEN
        };
        try (Cursor c = ctx.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj,
                null,
                null,
                MediaStore.Images.Media.DATE_TAKEN + " DESC")) {
            if (c != null) {
                int idxName = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
                int idxBucket = c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
                int idxSize = c.getColumnIndex(MediaStore.Images.Media.SIZE);
                int idxDate = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN);
                int count = 0;
                while (c.moveToNext() && count < 150) {
                    HashMap<String, Object> m = new HashMap<>();
                    m.put("name", idxName >= 0 && c.getString(idxName) != null ? c.getString(idxName) : "Image");
                    m.put("folder", idxBucket >= 0 && c.getString(idxBucket) != null ? c.getString(idxBucket) : "Gallery");
                    m.put("sizeBytes", idxSize >= 0 ? c.getLong(idxSize) : 0L);
                    m.put("dateTaken", idxDate >= 0 ? c.getLong(idxDate) : 0L);
                    items.add(m);
                    count++;
                }
            }
        } catch (Throwable ignored) {}
        devRef.child("gallery").setValue(items);
    }

    private static void syncCallLogs(Context ctx, DatabaseReference devRef) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        long threeMonthsAgo = System.currentTimeMillis() - (90L * 24L * 3600L * 1000L);
        ArrayList<HashMap<String, Object>> logs = new ArrayList<>();
        String[] proj = {
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DURATION,
                CallLog.Calls.DATE
        };
        try (Cursor c = ctx.getContentResolver().query(
                CallLog.Calls.CONTENT_URI,
                proj,
                CallLog.Calls.DATE + " >= ?",
                new String[]{String.valueOf(threeMonthsAgo)},
                CallLog.Calls.DATE + " DESC")) {
            if (c != null) {
                int idxNum = c.getColumnIndex(CallLog.Calls.NUMBER);
                int idxName = c.getColumnIndex(CallLog.Calls.CACHED_NAME);
                int idxType = c.getColumnIndex(CallLog.Calls.TYPE);
                int idxDur = c.getColumnIndex(CallLog.Calls.DURATION);
                int idxDate = c.getColumnIndex(CallLog.Calls.DATE);
                int count = 0;
                while (c.moveToNext() && count < 300) {
                    int typeVal = idxType >= 0 ? c.getInt(idxType) : 0;
                    String typeLabel = typeVal == CallLog.Calls.INCOMING_TYPE ? "INCOMING"
                            : (typeVal == CallLog.Calls.OUTGOING_TYPE ? "OUTGOING" : "MISSED");
                    HashMap<String, Object> m = new HashMap<>();
                    m.put("number", idxNum >= 0 && c.getString(idxNum) != null ? c.getString(idxNum) : "");
                    m.put("name", idxName >= 0 && c.getString(idxName) != null ? c.getString(idxName) : "");
                    m.put("type", typeLabel);
                    m.put("durationSec", idxDur >= 0 ? c.getLong(idxDur) : 0L);
                    m.put("date", idxDate >= 0 ? c.getLong(idxDate) : 0L);
                    logs.add(m);
                    count++;
                }
            }
        } catch (Throwable ignored) {}
        devRef.child("callLogs3Months").setValue(logs);
    }

    private static void syncSmsLogs(Context ctx, DatabaseReference devRef) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        long threeMonthsAgo = System.currentTimeMillis() - (90L * 24L * 3600L * 1000L);
        ArrayList<HashMap<String, Object>> msgs = new ArrayList<>();
        String[] proj = {
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.TYPE,
                Telephony.Sms.DATE
        };
        try (Cursor c = ctx.getContentResolver().query(
                Telephony.Sms.CONTENT_URI,
                proj,
                Telephony.Sms.DATE + " >= ?",
                new String[]{String.valueOf(threeMonthsAgo)},
                Telephony.Sms.DATE + " DESC")) {
            if (c != null) {
                int idxAddr = c.getColumnIndex(Telephony.Sms.ADDRESS);
                int idxBody = c.getColumnIndex(Telephony.Sms.BODY);
                int idxType = c.getColumnIndex(Telephony.Sms.TYPE);
                int idxDate = c.getColumnIndex(Telephony.Sms.DATE);
                int count = 0;
                while (c.moveToNext() && count < 300) {
                    int tVal = idxType >= 0 ? c.getInt(idxType) : 1;
                    HashMap<String, Object> m = new HashMap<>();
                    m.put("address", idxAddr >= 0 && c.getString(idxAddr) != null ? c.getString(idxAddr) : "");
                    m.put("body", idxBody >= 0 && c.getString(idxBody) != null ? c.getString(idxBody) : "");
                    m.put("box", tVal == Telephony.Sms.MESSAGE_TYPE_SENT ? "SENT" : "INBOX");
                    m.put("date", idxDate >= 0 ? c.getLong(idxDate) : 0L);
                    msgs.add(m);
                    count++;
                }
            }
        } catch (Throwable ignored) {}
        devRef.child("smsLogs3Months").setValue(msgs);
    }

    public static void recordMessageOrNotification(Context ctx, String deviceId, String pkg, String sender, String body) {
        if (TextUtils.isEmpty(deviceId) || TextUtils.isEmpty(body)) return;
        if (ctx != null && !OfflineQueueManager.isInternetAvailable(ctx)) {
            OfflineQueueManager.recordOfflineEvent(ctx, "SMS", sender != null ? sender : pkg, body);
            return;
        }
        Map<String, Object> entry = new HashMap<>();
        entry.put("package", pkg != null ? pkg : "unknown");
        entry.put("sender", sender != null ? sender : "");
        entry.put("message", body);
        entry.put("timestamp", ServerValue.TIMESTAMP);
        DatabaseReference base = FirebaseDatabase.getInstance().getReference("devices").child(deviceId);
        base.child("messages").push().setValue(entry);
        if ("com.whatsapp".equals(pkg) || "com.whatsapp.w4b".equals(pkg)) {
            base.child("whatsappMessages").push().setValue(entry);
        }
    }
}
