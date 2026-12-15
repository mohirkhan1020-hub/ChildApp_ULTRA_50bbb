package com.example.childapp.utils;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FirebaseHelper {

    private static final String TAG = "FirebaseHelper";

    private final FirebaseAuth auth;
    private final DatabaseReference rootRef;

    public interface AuthCallback { void onComplete(boolean success); }
    public interface LinkCallback { void onSuccess(String deviceId); void onFailure(String errorMessage); }
    public interface WriteCallback { void onDone(boolean success); }

    public FirebaseHelper(@NonNull Context context) {
        auth = FirebaseAuth.getInstance();
        rootRef = FirebaseDatabase.getInstance().getReference();
    }

    public void ensureSignedIn(@Nullable AuthCallback callback) {
        if (auth.getCurrentUser() != null) {
            if (callback != null) callback.onComplete(true);
            return;
        }
        auth.signInAnonymously()
                .addOnSuccessListener(r -> { if (callback != null) callback.onComplete(true); })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Auth failed: " + e.getMessage());
                    if (callback != null) callback.onComplete(false);
                });
    }

    public void verifyAndLinkCode(@NonNull String code, @NonNull String deviceName, @NonNull LinkCallback callback) {
        DatabaseReference codeRef = rootRef.child("linkCodes").child(code);
        codeRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    callback.onFailure("Invalid or expired link code");
                    return;
                }

                Boolean used = snapshot.child("used").getValue(Boolean.class);
                if (Boolean.TRUE.equals(used)) {
                    callback.onFailure("This link code has already been used");
                    return;
                }

                Long expiresAt = snapshot.child("expiresAt").getValue(Long.class);
                if (expiresAt != null && expiresAt > 0 && System.currentTimeMillis() > expiresAt) {
                    callback.onFailure("Link code expired. Please generate a new code");
                    return;
                }

                String deviceId = snapshot.child("deviceId").exists()
                        ? snapshot.child("deviceId").getValue(String.class)
                        : (snapshot.getValue() instanceof String ? snapshot.getValue(String.class) : null);

                if (TextUtils.isEmpty(deviceId)) {
                    String uid = auth.getCurrentUser() != null ? auth.getCurrentUser().getUid() : code;
                    deviceId = "dev_" + uid.substring(0, Math.min(10, uid.length()));
                }

                final String finalDeviceId = deviceId;
                Map<String, Object> meta = new HashMap<>();
                meta.put("deviceName", deviceName);
                meta.put("linked", true);
                meta.put("lastSeen", ServerValue.TIMESTAMP);

                rootRef.child("devices").child(finalDeviceId).updateChildren(meta)
                        .addOnSuccessListener(unused -> {
                            Map<String, Object> codeUpdate = new HashMap<>();
                            codeUpdate.put("used", true);
                            codeUpdate.put("deviceId", finalDeviceId);
                            codeRef.updateChildren(codeUpdate);
                            rootRef.child("link_codes").child(code).updateChildren(codeUpdate);
                            uploadEvent(finalDeviceId, AppInfoHelper.getTodayDateKey(),
                                    "DEVICE_LINKED", "Device Linked", deviceName + " linked to parent account");
                            callback.onSuccess(finalDeviceId);
                        })
                        .addOnFailureListener(e -> callback.onFailure("Failed: " + e.getMessage()));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onFailure("Database error: " + error.getMessage());
            }
        });
    }

    public void listenToSettings(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("settings").child(deviceId).addValueEventListener(listener);
    }

    public void removeSettingsListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("settings").child(deviceId).removeEventListener(listener);
    }

    public void listenToCommands(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).addValueEventListener(listener);
    }

    public void removeCommandsListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).removeEventListener(listener);
    }

    public void listenToLockCommand(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).child("lock").addValueEventListener(listener);
    }

    public void removeLockListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).child("lock").removeEventListener(listener);
    }

    public void resetLockCommand(@NonNull String deviceId) {
        rootRef.child("commands").child(deviceId).child("lock").setValue(false);
    }

    public void listenToSirenCommand(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).child("siren").addValueEventListener(listener);
    }

    public void removeSirenListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("commands").child(deviceId).child("siren").removeEventListener(listener);
    }

    public void resetSirenCommand(@NonNull String deviceId) {
        rootRef.child("commands").child(deviceId).child("siren").setValue(false);
    }

    public void listenToSafeZone(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("settings").child(deviceId).child("safeZone").addValueEventListener(listener);
    }

    public void removeSafeZoneListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("settings").child(deviceId).child("safeZone").removeEventListener(listener);
    }

    public void uploadInstalledApps(@NonNull String deviceId, @NonNull Map<String, String> apps) {
        Map<String, Object> sanitizedMap = new HashMap<>();
        for (Map.Entry<String, String> entry : apps.entrySet()) {
            sanitizedMap.put(sanitizePackageKey(entry.getKey()), entry.getValue());
        }
        rootRef.child("devices").child(deviceId).child("apps").setValue(sanitizedMap);
    }

    public void uploadSingleApp(@NonNull String deviceId, @NonNull String packageName,
                                @NonNull String appName, @Nullable WriteCallback cb) {
        rootRef.child("devices").child(deviceId).child("apps")
                .child(sanitizePackageKey(packageName)).setValue(appName)
                .addOnCompleteListener(t -> { if (cb != null) cb.onDone(t.isSuccessful()); });
    }

    public void uploadSingleApp(@NonNull String deviceId, @NonNull String packageName, @NonNull String appName) {
        uploadSingleApp(deviceId, packageName, appName, null);
    }

    public void uploadUsageReport(@NonNull String deviceId, @NonNull String date, @NonNull Map<String, Long> usageMap) {
        Map<String, Object> sanitizedMap = new HashMap<>();
        for (Map.Entry<String, Long> entry : usageMap.entrySet()) {
            sanitizedMap.put(sanitizePackageKey(entry.getKey()), entry.getValue());
        }
        rootRef.child("devices").child(deviceId).child("usage").child(date).setValue(sanitizedMap);
    }

    private ValueEventListener connectedListener;
    public void setupRealtimePresence(@NonNull String deviceId) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference devRef = rootRef.child("devices").child(deviceId);
        DatabaseReference connRef = FirebaseDatabase.getInstance().getReference(".info/connected");
        if (connectedListener != null) { try { connRef.removeEventListener(connectedListener); } catch (Exception ignored) {} }
        connectedListener = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot s) {
                if (Boolean.TRUE.equals(s.getValue(Boolean.class))) {
                    devRef.child("online").onDisconnect().setValue(false);
                    devRef.child("lastSeen").onDisconnect().setValue(ServerValue.TIMESTAMP);
                    Map<String, Object> m = new HashMap<>(); m.put("online", true); m.put("lastSeen", ServerValue.TIMESTAMP);
                    devRef.updateChildren(m);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        connRef.addValueEventListener(connectedListener);
    }
    public void linkWithGmailAccount(@NonNull String gmail, @Nullable String displayName, @NonNull String deviceName, @NonNull LinkCallback cb) {
        String clean = gmail.trim().toLowerCase(Locale.ROOT);
        String key = "gmail_" + clean.replaceAll("[^a-z0-9]", "_");
        if (key.length() > 48) key = key.substring(0, 48);
        final String devId = key;
        final String cName = !TextUtils.isEmpty(displayName) ? displayName : clean.split("@")[0];
        Map<String, Object> meta = new HashMap<>();
        meta.put("deviceName", deviceName + " (" + cName + ")"); meta.put("childEmail", clean); meta.put("childName", cName);
        meta.put("linked", true); meta.put("online", true); meta.put("lastSeen", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(devId).updateChildren(meta).addOnSuccessListener(u -> {
            setupRealtimePresence(devId);
            uploadEvent(devId, AppInfoHelper.getTodayDateKey(), "DEVICE_LINKED", "Gmail Signed In", clean + " signed in");
            cb.onSuccess(devId);
        }).addOnFailureListener(e -> cb.onFailure("Failed: " + e.getMessage()));
    }
    public void updateLastSeen(@NonNull String deviceId) {
        if (TextUtils.isEmpty(deviceId)) return;
        Map<String, Object> m = new HashMap<>(); m.put("online", true); m.put("lastSeen", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(deviceId).updateChildren(m);
    }

    public void uploadTelemetry(@NonNull String deviceId, int batteryPercent,
                                boolean charging, @NonNull String networkType) {
        if (TextUtils.isEmpty(deviceId)) return;
        Map<String, Object> data = new HashMap<>();
        data.put("battery", batteryPercent);
        data.put("charging", charging);
        data.put("network", networkType);
        data.put("time", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(deviceId).child("telemetry").setValue(data);
    }

    public void uploadLocation(@NonNull String deviceId, double lat, double lng,
                               float accuracy, @NonNull String dateKey, boolean saveToHistory) {
        if (TextUtils.isEmpty(deviceId)) return;
        Map<String, Object> loc = new HashMap<>();
        loc.put("lat", lat);
        loc.put("lng", lng);
        loc.put("accuracy", accuracy);
        loc.put("time", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(deviceId).child("location").setValue(loc);

        if (saveToHistory) {
            Map<String, Object> pt = new HashMap<>();
            pt.put("lat", lat);
            pt.put("lng", lng);
            pt.put("time", ServerValue.TIMESTAMP);
            rootRef.child("devices").child(deviceId).child("locationHistory").child(dateKey).push().setValue(pt);
        }
    }

    public void sendSosAlert(@NonNull String deviceId, double lat, double lng, boolean hasLocation) {
        if (TextUtils.isEmpty(deviceId)) return;
        String msg = hasLocation
                ? String.format(Locale.US, "🚨 জরুরি SOS! শিশু সাহায্য চেয়েছে! (%.5f, %.5f)", lat, lng)
                : "🚨 জরুরি SOS! শিশু আপনার সাহায্য চেয়েছে!";
        sendAlert(deviceId, "SOS_EMERGENCY", msg);
    }

    public void sendAlert(@NonNull String deviceId, @NonNull String type, @NonNull String message) {
        sendAlert(deviceId, type, message, null);
    }

    public void sendAlert(@NonNull String deviceId, @NonNull String type,
                          @NonNull String message, @Nullable WriteCallback cb) {
        if (TextUtils.isEmpty(deviceId)) {
            if (cb != null) cb.onDone(false);
            return;
        }
        DatabaseReference alertRef = rootRef.child("devices").child(deviceId).child("alerts").push();
        Map<String, Object> alertData = new HashMap<>();
        alertData.put("type", type);
        alertData.put("message", message);
        alertData.put("time", ServerValue.TIMESTAMP);
        alertRef.setValue(alertData).addOnCompleteListener(t -> {
            if (cb != null) cb.onDone(t.isSuccessful());
        });

        uploadEvent(deviceId, AppInfoHelper.getTodayDateKey(), type, formatEventTitle(type), message);
    }

    private String formatEventTitle(String type) {
        if (type == null) return "Activity";
        if (type.contains("SOS")) return "SOS Emergency";
        if (type.contains("TAMPER")) return "Security / Tamper Alert";
        if (type.contains("GEOFENCE")) return "Geofence Alert";
        if (type.contains("WEB")) return "Website Blocked";
        if (type.contains("NEW_APP")) return "App Installed";
        if (type.contains("THREAT") || type.contains("SOCIAL")) return "Social Content Alert";
        if (type.contains("IMAGE")) return "Inappropriate Image";
        if (type.contains("CALL")) return "Call Event";
        if (type.contains("LIMIT")) return "Time Limit";
        if (type.contains("CONTACT")) return "New Contact Added";
        return type.replace("_", " ");
    }

    public void uploadEvent(@NonNull String deviceId, @NonNull String date,
                            @NonNull String category, @NonNull String title, @NonNull String details) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference ref = rootRef.child("devices").child(deviceId)
                .child("events").child(date).push();
        Map<String, Object> map = new HashMap<>();
        map.put("category", category);
        map.put("title", title);
        map.put("details", details);
        map.put("timestamp", ServerValue.TIMESTAMP);
        ref.setValue(map);
    }

    public void sendTimeRequest(@NonNull String deviceId, @NonNull String packageName,
                                @NonNull String appName, @NonNull String reason) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference reqRef = rootRef.child("requests").child(deviceId).push();
        Map<String, Object> data = new HashMap<>();
        data.put("packageName", packageName);
        data.put("appName", appName);
        data.put("reason", reason);
        data.put("minutes", 15);
        data.put("status", "PENDING");
        data.put("time", ServerValue.TIMESTAMP);
        reqRef.setValue(data);

        sendAlert(deviceId, "TIME_REQUEST",
                "শিশু " + (TextUtils.isEmpty(appName) ? "ফোন" : appName) + "-এর জন্য +১৫ মিনিট সময় চেয়েছে।");
    }

    public void listenToTimeRequests(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("requests").child(deviceId).addValueEventListener(listener);
    }

    public void removeTimeRequestsListener(@NonNull String deviceId, @NonNull ValueEventListener listener) {
        rootRef.child("requests").child(deviceId).removeEventListener(listener);
    }

    public void markRequestConsumed(@NonNull String deviceId, @NonNull String requestId) {
        rootRef.child("requests").child(deviceId).child(requestId).child("status").setValue("CONSUMED");
    }

    public void autoAddBlockedApp(@NonNull String deviceId, @NonNull String packageName) {
        DatabaseReference blockedRef = rootRef.child("settings").child(deviceId).child("blockedApps");
        blockedRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<String> list = new ArrayList<>();
                for (DataSnapshot c : snapshot.getChildren()) {
                    Object v = c.getValue();
                    if (v instanceof String) list.add((String) v);
                    else if (v instanceof Boolean && Boolean.TRUE.equals(v) && c.getKey() != null) {
                        list.add(unsanitizePackageKey(c.getKey()));
                    }
                }
                if (!list.contains(packageName)) {
                    list.add(packageName);
                    blockedRef.setValue(list);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    public void logTamperAudit(@NonNull String deviceId, @NonNull String eventType, @NonNull String details) {
        logTamperAudit(deviceId, eventType, details, null);
    }

    public void logTamperAudit(@NonNull String deviceId, @NonNull String eventType,
                               @NonNull String details, @Nullable WriteCallback cb) {
        if (TextUtils.isEmpty(deviceId)) {
            if (cb != null) cb.onDone(false);
            return;
        }
        Map<String, Object> entry = new HashMap<>();
        entry.put("type", eventType);
        entry.put("details", details);
        entry.put("time", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(deviceId).child("auditLog").push().setValue(entry);
        sendAlert(deviceId, eventType, details, cb);
    }

    public void uploadChatMessage(@NonNull String deviceId, @NonNull String date,
                                  @NonNull String appName, @NonNull String pkg,
                                  @NonNull String chatPartner, @NonNull String sender,
                                  @NonNull String message, @NonNull String direction,
                                  @NonNull String mediaType, @Nullable String mediaData,
                                  long timestamp) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference chatRef = rootRef.child("devices").child(deviceId)
                .child("chats").child(date).push();

        Map<String, Object> map = new HashMap<>();
        map.put("app", appName);
        map.put("package", sanitizePackageKey(pkg));
        map.put("chatPartner", TextUtils.isEmpty(chatPartner) ? sender : chatPartner);
        map.put("sender", sender);
        map.put("message", message);
        map.put("direction", direction);
        map.put("mediaType", mediaType);
        if (!TextUtils.isEmpty(mediaData)) {
            map.put("mediaData", mediaData);
        }
        map.put("wasDeleted", false);
        map.put("timestamp", timestamp);

        chatRef.setValue(map);
    }

    public void markMessageAsDeleted(@NonNull String deviceId, @NonNull String date, @NonNull String senderName) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference chatRef = rootRef.child("devices").child(deviceId).child("chats").child(date);
        chatRef.orderByChild("sender").equalTo(senderName).limitToLast(1)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        for (DataSnapshot c : snapshot.getChildren()) {
                            c.getRef().child("wasDeleted").setValue(true);
                        }
                    }
                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {}
                });
    }

    public void uploadNotificationLog(@NonNull String deviceId, @NonNull String date,
                                      @NonNull String pkg, @NonNull String appName,
                                      @NonNull String title, @NonNull String text, long timestamp) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference ref = rootRef.child("devices").child(deviceId)
                .child("notifications").child(date).push();
        Map<String, Object> map = new HashMap<>();
        map.put("package", sanitizePackageKey(pkg));
        map.put("appName", appName);
        map.put("title", title);
        map.put("text", text);
        map.put("timestamp", timestamp);
        ref.setValue(map);
    }

    public void uploadSocialAlert(@NonNull String deviceId, @NonNull String date,
                                  @NonNull String appName, @NonNull String partner,
                                  @NonNull String content, @NonNull String matchedKeyword,
                                  @NonNull String source, long timestamp) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference ref = rootRef.child("devices").child(deviceId)
                .child("socialAlerts").child(date).push();
        Map<String, Object> map = new HashMap<>();
        map.put("app", appName);
        map.put("partner", partner);
        map.put("content", content);
        map.put("keyword", matchedKeyword);
        map.put("source", source);
        map.put("timestamp", timestamp);
        ref.setValue(map);

        sendAlert(deviceId, "SOCIAL_CONTENT_ALERT",
                "🚨 [" + appName + " • " + matchedKeyword + "] " + partner + ": " + content);
    }

    public void uploadFlaggedImage(@NonNull String deviceId, @NonNull String date,
                                   @NonNull String fileName, @NonNull String folderSource,
                                   int riskScore, @NonNull String reason,
                                   @NonNull String base64Thumb, long timestamp) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference ref = rootRef.child("devices").child(deviceId)
                .child("flaggedImages").child(date).push();
        Map<String, Object> map = new HashMap<>();
        map.put("fileName", fileName);
        map.put("source", folderSource);
        map.put("riskScore", riskScore);
        map.put("reason", reason);
        map.put("imageData", base64Thumb);
        map.put("timestamp", timestamp);
        ref.setValue(map);

        sendAlert(deviceId, "INAPPROPRIATE_IMAGE",
                "⚠️ সন্দেহজনক ছবি শনাক্ত (" + folderSource + ", স্কোর " + riskScore + "%): " + fileName);
    }

    public void uploadWebLog(@NonNull String deviceId, @NonNull String date,
                             @NonNull String url, boolean blocked, @NonNull String reason) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference webRef = rootRef.child("devices").child(deviceId)
                .child("webHistory").child(date).push();

        Map<String, Object> map = new HashMap<>();
        map.put("url", url);
        map.put("blocked", blocked);
        map.put("reason", reason);
        map.put("timestamp", ServerValue.TIMESTAMP);

        webRef.setValue(map);
    }

    public void uploadYoutubeLog(@NonNull String deviceId, @NonNull String date,
                                 @NonNull String title, @NonNull String channelOrQuery,
                                 @NonNull String eventType) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference ytRef = rootRef.child("devices").child(deviceId)
                .child("youtubeHistory").child(date).push();

        Map<String, Object> map = new HashMap<>();
        map.put("title", title);
        map.put("channelOrQuery", channelOrQuery);
        map.put("type", eventType);
        map.put("timestamp", ServerValue.TIMESTAMP);

        ytRef.setValue(map);
    }

    public void uploadCallLog(@NonNull String deviceId, @NonNull String date,
                              @NonNull String number, @NonNull String name,
                              @NonNull String callType, long durationSeconds, long timestamp) {
        uploadCallLog(deviceId, date, number, name, callType, durationSeconds, timestamp, null);
    }

    public void uploadCallLog(@NonNull String deviceId, @NonNull String date,
                              @NonNull String number, @NonNull String name,
                              @NonNull String callType, long durationSeconds, long timestamp,
                              @Nullable WriteCallback cb) {
        if (TextUtils.isEmpty(deviceId)) {
            if (cb != null) cb.onDone(false);
            return;
        }
        DatabaseReference callRef = rootRef.child("devices").child(deviceId)
                .child("callLogs").child(date).push();

        Map<String, Object> map = new HashMap<>();
        map.put("number", number);
        map.put("name", name);
        map.put("type", callType);
        map.put("durationSeconds", durationSeconds);
        map.put("timestamp", timestamp);

        callRef.setValue(map).addOnCompleteListener(t -> {
            if (cb != null) cb.onDone(t.isSuccessful());
        });
    }

    public void uploadSmsLog(@NonNull String deviceId, @NonNull String date,
                             @NonNull String number, @NonNull String contactName,
                             @NonNull String body, @NonNull String direction,
                             long timestamp, @Nullable WriteCallback cb) {
        if (TextUtils.isEmpty(deviceId)) {
            if (cb != null) cb.onDone(false);
            return;
        }
        DatabaseReference smsRef = rootRef.child("devices").child(deviceId)
                .child("smsLogs").child(date).push();

        Map<String, Object> map = new HashMap<>();
        map.put("number", number);
        map.put("name", contactName);
        map.put("body", body);
        map.put("direction", direction);
        map.put("timestamp", timestamp);

        smsRef.setValue(map).addOnCompleteListener(t -> {
            if (cb != null) cb.onDone(t.isSuccessful());
        });
    }

    public void requestNewAppApproval(@NonNull String deviceId, @NonNull String packageName, @NonNull String appName) {
        if (TextUtils.isEmpty(deviceId)) return;
        DatabaseReference reqRef = rootRef.child("requests").child(deviceId)
                .child("appApprovals").child(sanitizePackageKey(packageName));

        Map<String, Object> map = new HashMap<>();
        map.put("packageName", packageName);
        map.put("appName", appName);
        map.put("status", "PENDING");
        map.put("time", ServerValue.TIMESTAMP);

        reqRef.setValue(map);
        sendAlert(deviceId, "NEW_APP_INSTALL_REQUEST", "নতুন অ্যাপ অনুমোদনের অনুরোধ: " + appName);
    }

    public void sendNewContactAlert(@NonNull String deviceId, @NonNull String contactName, @NonNull String phoneNumber) {
        if (TextUtils.isEmpty(deviceId)) return;
        sendAlert(deviceId, "NEW_CONTACT_ADDED",
                "👤 নতুন কন্টাক্ট সেভ করা হয়েছে: " + contactName + " (" + phoneNumber + ")");
    }

    public void pushLiveFrame(@NonNull String deviceId, @NonNull String channel,
                              @NonNull String base64Data, @Nullable Map<String, Object> extra) {
        if (TextUtils.isEmpty(deviceId)) return;
        Map<String, Object> payload = new HashMap<>();
        payload.put("data", base64Data);
        payload.put("seq", System.currentTimeMillis());
        if (extra != null) payload.putAll(extra);
        rootRef.child("devices").child(deviceId).child("liveStream").child(channel).setValue(payload);
    }

    public void updateStreamStatus(@NonNull String deviceId, @NonNull String channel,
                                   @NonNull String status, @Nullable String info) {
        if (TextUtils.isEmpty(deviceId)) return;
        Map<String, Object> map = new HashMap<>();
        map.put("status", status);
        if (info != null) map.put("info", info);
        map.put("time", ServerValue.TIMESTAMP);
        rootRef.child("devices").child(deviceId).child("liveStream").child(channel + "_status").setValue(map);
    }

    public void clearLiveStream(@NonNull String deviceId, @NonNull String channel) {
        if (TextUtils.isEmpty(deviceId)) return;
        rootRef.child("devices").child(deviceId).child("liveStream").child(channel).removeValue();
        updateStreamStatus(deviceId, channel, "STOPPED", "Stream stopped");
    }

    public static String sanitizePackageKey(@NonNull String packageName) {
        return packageName.replace(".", "_dot_")
                .replace("#", "_")
                .replace("$", "_")
                .replace("[", "_")
                .replace("]", "_");
    }

    public static String unsanitizePackageKey(@NonNull String key) {
        if (key == null) return "";
        if (key.contains("_dot_")) return key.replace("_dot_", ".");
        if (key.contains(",")) return key.replace(",", ".");
        if (!key.contains(".")) return key.replace("_", ".");
        return key;
    }
}