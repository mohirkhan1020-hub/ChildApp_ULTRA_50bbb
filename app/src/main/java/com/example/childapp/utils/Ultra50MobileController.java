package com.example.childapp.utils;

import android.Manifest;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.util.Base64;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.example.childapp.receivers.MyDeviceAdminReceiver;
import com.example.childapp.services.AppBlockService;
import com.example.childapp.services.RemoteMonitorService;
import com.example.childapp.services.StrictAdminLockService;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class Ultra50MobileController {
    private static String boundDeviceId = "";
    private static ValueEventListener ultraListener;
    private static ValueEventListener legacyCmdListener;
    private static TextToSpeech tts;
    private static Ringtone activeAlarm;

    private Ultra50MobileController() {}

    public static synchronized void init(@NonNull Context ctx, @NonNull String deviceId) {
        if (TextUtils.isEmpty(deviceId)) return;
        final Context appCtx = ctx.getApplicationContext();
        final FirebaseHelper fh = new FirebaseHelper(appCtx);
        final PrefsHelper prefs = new PrefsHelper(appCtx);

        fh.ensureSignedIn(ok -> {
            if (!ok) return;
            attachListenersIfNeeded(appCtx, deviceId, fh, prefs);
            pushDeviceHealthReport(appCtx, deviceId, fh);
        });
    }

    private static synchronized void attachListenersIfNeeded(Context appCtx, String deviceId, FirebaseHelper fh, PrefsHelper prefs) {
        if (deviceId.equals(boundDeviceId) && ultraListener != null && legacyCmdListener != null) return;
        DatabaseReference root = FirebaseDatabase.getInstance().getReference();
        if (!TextUtils.isEmpty(boundDeviceId)) {
            try {
                if (ultraListener != null) root.child("commands").child(boundDeviceId).child("ultra50").removeEventListener(ultraListener);
                if (legacyCmdListener != null) root.child("commands").child(boundDeviceId).removeEventListener(legacyCmdListener);
            } catch (Throwable ignored) {}
        }
        boundDeviceId = deviceId;

        if (tts == null) {
            try {
                tts = new TextToSpeech(appCtx, status -> {
                    if (status == TextToSpeech.SUCCESS && tts != null) tts.setLanguage(Locale.US);
                });
            } catch (Throwable ignored) {}
        }

        // 1. Listen to ALL 50 New Commands
        ultraListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot s) {
                if (!s.exists()) return;
                String action = s.child("action").getValue(String.class);
                String param = s.child("param").getValue(String.class);
                Long ts = s.child("ts").getValue(Long.class);
                if (TextUtils.isEmpty(action)) return;

                s.getRef().child("action").removeValue();
                if (!"SIREN_START".equals(action)) { stopSiren(); }
                String statusResult = executeAction(appCtx, deviceId, fh, prefs, action, param != null ? param : "");
                ackExecution(root, deviceId, action + " (" + statusResult + ")", ts != null ? ts : System.currentTimeMillis());
            }
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        root.child("commands").child(deviceId).child("ultra50").addValueEventListener(ultraListener);

        // 2. Listen to ALL Legacy Admin Commands (lock, siren, camera, audio, refreshLocation, liveControl)
        legacyCmdListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot s) {
                if (!s.exists()) return;

                // Legacy Lock
                Boolean lock = s.child("lock").getValue(Boolean.class);
                if (Boolean.TRUE.equals(lock)) {
                    s.getRef().child("lock").removeValue();
                    lockHardwareOrOverlay(appCtx, deviceId);
                }

                // Legacy Siren (Consume & Remove immediately so other commands never re-ring)
                if (s.child("siren").exists()) {
                    Boolean siren = s.child("siren").getValue(Boolean.class);
                    s.getRef().child("siren").removeValue();
                    if (Boolean.TRUE.equals(siren)) {
                        startSiren(appCtx);
                    } else {
                        stopSiren();
                    }
                }

                // Legacy Instant Location Refresh
                if (s.child("refreshLocation").exists() && s.child("refreshLocation").getValue() != null) {
                    s.getRef().child("refreshLocation").removeValue();
                    LocationTelemetryHelper.fetchCurrentLocation(appCtx, (lat, lng, acc) ->
                            fh.uploadLocation(deviceId, lat, lng, acc, AppInfoHelper.getTodayDateKey(), true));
                }

                // Legacy Camera Command
                DataSnapshot cam = s.child("camera");
                if (cam.exists()) {
                    boolean active = Boolean.TRUE.equals(cam.child("active").getValue(Boolean.class));
                    String facing = cam.child("facing").getValue(String.class);
                    if (active) {
                        RemoteMonitorService.dispatchCommand(appCtx, RemoteMonitorService.ACTION_START_CAMERA, facing != null ? facing : "BACK");
                    } else {
                        RemoteMonitorService.dispatchCommand(appCtx, RemoteMonitorService.ACTION_STOP_CAMERA, null);
                    }
                }

                // Legacy Audio Command
                DataSnapshot aud = s.child("audio");
                if (aud.exists()) {
                    boolean active = Boolean.TRUE.equals(aud.child("active").getValue(Boolean.class));
                    if (active) {
                        RemoteMonitorService.dispatchCommand(appCtx, RemoteMonitorService.ACTION_START_AUDIO, null);
                    } else {
                        RemoteMonitorService.dispatchCommand(appCtx, RemoteMonitorService.ACTION_STOP_AUDIO, null);
                    }
                }

                // MainActivity liveControl bridge
                DataSnapshot lc = s.child("liveControl");
                if (lc.exists()) {
                    String mode = lc.child("mode").getValue(String.class);
                    boolean enabled = Boolean.TRUE.equals(lc.child("enabled").getValue(Boolean.class));
                    if ("camera".equalsIgnoreCase(mode)) {
                        RemoteMonitorService.dispatchCommand(appCtx,
                                enabled ? RemoteMonitorService.ACTION_START_CAMERA : RemoteMonitorService.ACTION_STOP_CAMERA, "BACK");
                    } else if ("audio".equalsIgnoreCase(mode)) {
                        RemoteMonitorService.dispatchCommand(appCtx,
                                enabled ? RemoteMonitorService.ACTION_START_AUDIO : RemoteMonitorService.ACTION_STOP_AUDIO, null);
                    } else if ("screen".equalsIgnoreCase(mode)) {
                        s.getRef().child("screenMirror").child("active").setValue(enabled);
                        s.getRef().child("screenMirror").child("mode").setValue("AUTO");
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        root.child("commands").child(deviceId).addValueEventListener(legacyCmdListener);
    }

    private static String executeAction(Context ctx, String devId, FirebaseHelper fh, PrefsHelper prefs, String action, String param) {
        Handler main = new Handler(Looper.getMainLooper());
        switch (action) {
            case "FLASH_ON": return setTorch(ctx, true);
            case "FLASH_OFF": return setTorch(ctx, false);
            case "FLASH_STROBE": runStrobe(ctx, 8); return "OK";
            case "LOCK_NOW": return lockHardwareOrOverlay(ctx, devId);
            case "WAKE_SCREEN": wakeScreen(ctx); return "OK";
            case "VOL_MUTE": setStreamVol(ctx, AudioManager.STREAM_MUSIC, 0); return "OK";
            case "VOL_MAX": setStreamVol(ctx, AudioManager.STREAM_MUSIC, 100); return "OK";
            case "RINGER_SILENT": return setRingerModeSafe(ctx, AudioManager.RINGER_MODE_SILENT);
            case "RINGER_VIBRATE": return setRingerModeSafe(ctx, AudioManager.RINGER_MODE_VIBRATE);
            case "RINGER_NORMAL": return setRingerModeSafe(ctx, AudioManager.RINGER_MODE_NORMAL);
            case "ALARM_MAX": setStreamVol(ctx, AudioManager.STREAM_ALARM, 100); return "OK";
            case "SIREN_START": startSiren(ctx); return "OK";
            case "SIREN_STOP": stopSiren(); return "OK";
            case "POPUP_ALERT":
                main.post(() -> Toast.makeText(ctx, "PARENT: " + param, Toast.LENGTH_LONG).show());
                return "OK";
            case "TTS_SPEAK":
                if (tts != null && !TextUtils.isEmpty(param)) {
                    setStreamVol(ctx, AudioManager.STREAM_MUSIC, 95);
                    tts.speak(param, TextToSpeech.QUEUE_FLUSH, null, "admin_tts");
                    return "OK";
                }
                return "TTS_NOT_READY";
            case "VIBRATE_ALERT": vibratePhone(ctx); return "OK";
            case "FREEZE_ALL":
                prefs.setInstantBlockEnabled(true);
                FirebaseDatabase.getInstance().getReference("commands").child(devId).child("instantBlock").setValue(true);
                return "OK";
            case "UNFREEZE_ALL":
                prefs.setInstantBlockEnabled(false);
                FirebaseDatabase.getInstance().getReference("commands").child(devId).child("instantBlock").setValue(false);
                return "OK";
            case "EXAM_MODE_ON": prefs.setDailyLimitMin(1); return "OK";
            case "EXAM_MODE_OFF": prefs.setDailyLimitMin(0); return "OK";
            case "BEDTIME_FORCE_ON":
                prefs.setSleepStart("00:00");
                prefs.setSleepEnd("23:59");
                return "OK";
            case "BEDTIME_FORCE_OFF":
                prefs.setSleepStart("");
                prefs.setSleepEnd("");
                return "OK";
            case "GUARD_PLAYSTORE_ON": prefs.setGuardPlayStoreEnabled(true); return "OK";
            case "GUARD_PLAYSTORE_OFF": prefs.setGuardPlayStoreEnabled(false); return "OK";
            case "GUARD_SETTINGS_ON": prefs.setGuardSettingsEnabled(true); return "OK";
            case "GUARD_SETTINGS_OFF": prefs.setGuardSettingsEnabled(false); return "OK";
            case "AUTO_LOCK_NEW_ON": prefs.setAutoLockNewApps(true); return "OK";
            case "REVOKE_BYPASSES": prefs.grantPinBypass(PrefsHelper.BYPASS_GLOBAL, 0L); return "OK";
            case "BONUS_15M": prefs.addApprovedBonusMin(AppInfoHelper.getTodayDateKey(), 15); return "OK";
            case "BONUS_30M": prefs.addApprovedBonusMin(AppInfoHelper.getTodayDateKey(), 30); return "OK";
            case "RESET_TODAY_USAGE": prefs.setTodayScreenTimeMin(0L); return "OK";
            case "SHORTS_BLOCK_ALL": prefs.setReelsQuotaMin(0); return "OK";
            case "SHORTS_15M": prefs.setReelsQuotaMin(15); return "OK";
            case "WEB_ADULT_ON": prefs.setBlockAdultSitesEnabled(true); return "OK";
            case "WEB_WHITELIST_ON": prefs.setWebWhitelistMode(true); return "OK";
            case "WEB_LIMIT_30M": prefs.setWebTimeLimitMin(30); return "OK";
            case "WEB_UNLIMITED": prefs.setWebTimeLimitMin(0); return "OK";
            case "OPEN_URL":
                if (!TextUtils.isEmpty(param)) {
                    try {
                        String u = param.startsWith("http") ? param : "https://" + param;
                        Context launchCtx = AppBlockService.getInstance() != null ? AppBlockService.getInstance() : ctx;
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        launchCtx.startActivity(i);
                        return "OK";
                    } catch (Throwable e) {
                        return "ERR:" + e.getMessage();
                    }
                }
                return "EMPTY_URL";
            case "CAM_BACK_START":
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return "NO_CAM_PERM";
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_START_CAMERA, "BACK");
                return "OK";
            case "CAM_FRONT_START":
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return "NO_CAM_PERM";
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_START_CAMERA, "FRONT");
                return "OK";
            case "CAM_STOP":
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_STOP_CAMERA, null);
                return "OK";
            case "AUDIO_START":
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return "NO_MIC_PERM";
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_START_AUDIO, null);
                return "OK";
            case "AUDIO_STOP":
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_STOP_AUDIO, null);
                return "OK";
            case "SCREEN_MIRROR_SILENT":
                Map<String, Object> sm = new HashMap<>();
                sm.put("active", true);
                sm.put("mode", "AUTO");
                FirebaseDatabase.getInstance().getReference("commands").child(devId).child("screenMirror").setValue(sm);
                return "OK";
            case "SCREEN_MIRROR_STOP":
                FirebaseDatabase.getInstance().getReference("commands").child(devId).child("screenMirror").child("active").setValue(false);
                RemoteMonitorService.dispatchCommand(ctx, RemoteMonitorService.ACTION_STOP_PROJECTION, null);
                return "OK";
            case "GPS_REFRESH":
                if (!LocationTelemetryHelper.hasLocationPermission(ctx)) return "NO_GPS_PERM";
                LocationTelemetryHelper.fetchCurrentLocation(ctx, (lat, lng, acc) ->
                        fh.uploadLocation(devId, lat, lng, acc, AppInfoHelper.getTodayDateKey(), true));
                return "OK";
            case "SYNC_APPS":
                new Thread(() -> fh.uploadInstalledApps(devId, AppInfoHelper.getInstalledApps(ctx))).start();
                return "OK";
            case "SYNC_CALLS_SMS_GALLERY":
                ParentalSyncHelper.syncAllFiveModules(ctx, devId, true);
                syncGalleryThumbnails(ctx, devId);
                return "OK";
            case "SYNC_GALLERY_PHOTOS":
                syncGalleryThumbnails(ctx, devId);
                return "OK";
            case "FLUSH_OFFLINE":
                OfflineQueueManager.flushToAdminIfOnline(ctx);
                return "OK";
            case "HEALTH_REPORT":
                pushDeviceHealthReport(ctx, devId, fh);
                return "OK";
        }
        return "UNKNOWN";
    }

    public static void syncGalleryThumbnails(Context ctx, String devId) {
        new Thread(() -> {
            boolean hasImg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    ? ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    : ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            if (!hasImg) return;

            ArrayList<HashMap<String, Object>> photos = new ArrayList<>();
            String[] proj = { MediaStore.Images.Media.DATA, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN };
            try (Cursor c = ctx.getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                    MediaStore.Images.Media.DATE_TAKEN + " DESC")) {
                if (c != null) {
                    int idxData = c.getColumnIndex(MediaStore.Images.Media.DATA);
                    int idxName = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
                    int idxDate = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN);
                    int count = 0;
                    while (c.moveToNext() && count < 20) {
                        String path = idxData >= 0 ? c.getString(idxData) : null;
                        if (TextUtils.isEmpty(path)) continue;
                        String b64 = encodeThumb(path);
                        if (b64 != null) {
                            HashMap<String, Object> m = new HashMap<>();
                            m.put("name", idxName >= 0 ? c.getString(idxName) : "Photo");
                            m.put("date", idxDate >= 0 ? c.getLong(idxDate) : System.currentTimeMillis());
                            m.put("thumb", b64);
                            photos.add(m);
                            count++;
                        }
                    }
                }
            } catch (Throwable ignored) {}
            if (!photos.isEmpty()) {
                FirebaseDatabase.getInstance().getReference("devices").child(devId).child("galleryPhotos").setValue(photos);
            }
        }).start();
    }

    private static String encodeThumb(String filePath) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 8;
            Bitmap bmp = BitmapFactory.decodeFile(filePath, opts);
            if (bmp == null) return null;
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, 180, Math.max(120, (int) (bmp.getHeight() * (180f / Math.max(1, bmp.getWidth())))), true);
            if (scaled != bmp) bmp.recycle();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 45, baos);
            scaled.recycle();
            return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable e) {
            return null;
        }
    }

    private static void ackExecution(DatabaseReference root, String devId, String action, long ts) {
        Map<String, Object> ack = new HashMap<>();
        ack.put("lastAction", action);
        ack.put("executedAt", ServerValue.TIMESTAMP);
        ack.put("requestTs", ts);
        root.child("devices").child(devId).child("ultra50Ack").setValue(ack);
    }

    public static void pushDeviceHealthReport(Context ctx, String devId, FirebaseHelper fh) {
        int bat = LocationTelemetryHelper.getBatteryPercent(ctx);
        boolean chg = LocationTelemetryHelper.isCharging(ctx);
        String net = LocationTelemetryHelper.getNetworkType(ctx);
        fh.uploadTelemetry(devId, bat, chg, net);
        Map<String, Object> rep = new HashMap<>();
        rep.put("battery", bat);
        rep.put("charging", chg);
        rep.put("network", net);
        rep.put("todayMin", AppInfoHelper.getTodayTotalUsageMinutes(ctx));
        rep.put("model", Build.MANUFACTURER + " " + Build.MODEL);
        rep.put("sdk", Build.VERSION.SDK_INT);
        rep.put("updatedAt", ServerValue.TIMESTAMP);
        FirebaseDatabase.getInstance().getReference("devices").child(devId).child("healthReport").setValue(rep);
    }

    private static String setTorch(Context ctx, boolean on) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (cm != null && cm.getCameraIdList().length > 0) {
                cm.setTorchMode(cm.getCameraIdList()[0], on);
                return "OK";
            }
            return "NO_FLASH";
        } catch (Throwable e) {
            return "ERR:" + e.getMessage();
        }
    }

    private static void runStrobe(Context ctx, int times) {
        new Thread(() -> {
            for (int i = 0; i < times; i++) {
                setTorch(ctx, i % 2 == 0);
                try { Thread.sleep(250L); } catch (InterruptedException ignored) {}
            }
            setTorch(ctx, false);
        }).start();
    }

    private static String lockHardwareOrOverlay(Context ctx, String devId) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isAdminActive(MyDeviceAdminReceiver.getComponentName(ctx))) {
                dpm.lockNow();
                return "HARDWARE_LOCKED";
            }
        } catch (Throwable ignored) {}
        // Fallback to StrictAdminLock Overlay if Device Admin is not active
        FirebaseDatabase.getInstance().getReference("devices").child(devId).child("adminLock").child("locked").setValue(true);
        StrictAdminLockService.startOrUpdate(ctx);
        return "OVERLAY_LOCKED";
    }

    private static void wakeScreen(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "ChildApp:Wake");
                wl.acquire(5000L);
            }
        } catch (Throwable ignored) {}
    }

    private static void setStreamVol(Context ctx, int stream, int pct) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int max = am.getStreamMaxVolume(stream);
                am.setStreamVolume(stream, Math.round((pct / 100f) * max), 0);
            }
        } catch (Throwable ignored) {}
    }

    private static String setRingerModeSafe(Context ctx, int mode) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && nm != null && !nm.isNotificationPolicyAccessGranted()
                    && mode == AudioManager.RINGER_MODE_SILENT) {
                setStreamVol(ctx, AudioManager.STREAM_RING, 0);
                return "MUTED_NO_DND";
            }
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.setRingerMode(mode);
                return "OK";
            }
            return "NO_AUDIO_MGR";
        } catch (Throwable e) {
            return "ERR:" + e.getMessage();
        }
    }

    private static void startSiren(Context ctx) {
        try {
            stopSiren();
            setStreamVol(ctx, AudioManager.STREAM_ALARM, 100);
            setStreamVol(ctx, AudioManager.STREAM_RING, 100);
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            activeAlarm = RingtoneManager.getRingtone(ctx, uri);
            if (activeAlarm != null) activeAlarm.play();
        } catch (Throwable ignored) {}
    }

    private static void stopSiren() {
        try {
            if (activeAlarm != null && activeAlarm.isPlaying()) activeAlarm.stop();
        } catch (Throwable ignored) {}
    }

    private static void vibratePhone(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createWaveform(new long[]{0, 500, 200, 500, 200, 700}, -1));
                } else {
                    v.vibrate(1500L);
                }
            }
        } catch (Throwable ignored) {}
    }
}
