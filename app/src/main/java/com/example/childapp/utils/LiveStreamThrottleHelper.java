package com.example.childapp.utils;

import android.graphics.Bitmap;
import android.util.Base64;

import androidx.annotation.NonNull;

import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LiveStreamThrottleHelper {

    private static final ExecutorService STREAM_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean IS_UPLOADING = new AtomicBoolean(false);
    private static volatile long lastCameraPushMs = 0L;
    private static volatile long lastScreenPushMs = 0L;

    private static final long MIN_CAMERA_INTERVAL_MS = 280L;
    private static final long MIN_SCREEN_INTERVAL_MS = 350L;

    private LiveStreamThrottleHelper() {}

    public static void pushCameraFrameSmooth(@NonNull String deviceId, @NonNull Bitmap sourceBitmap) {
        long now = System.currentTimeMillis();
        if (now - lastCameraPushMs < MIN_CAMERA_INTERVAL_MS) return;
        if (!IS_UPLOADING.compareAndSet(false, true)) return;
        lastCameraPushMs = now;

        final Bitmap copy = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false);
        STREAM_EXECUTOR.execute(() -> {
            try {
                if (copy != null && !copy.isRecycled()) {
                    Bitmap scaled = scaleDown(copy, 640, 360);
                    String base64 = compressToBase64(scaled, 55);
                    if (scaled != copy && !scaled.isRecycled()) scaled.recycle();
                    copy.recycle();
                    sendFrameToFirebase(deviceId, "camera", base64);
                }
            } catch (Throwable ignored) {
            } finally {
                IS_UPLOADING.set(false);
            }
        });
    }

    public static void pushScreenFrameSmooth(@NonNull String deviceId, @NonNull Bitmap sourceBitmap) {
        long now = System.currentTimeMillis();
        if (now - lastScreenPushMs < MIN_SCREEN_INTERVAL_MS) return;
        if (!IS_UPLOADING.compareAndSet(false, true)) return;
        lastScreenPushMs = now;

        final Bitmap copy = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false);
        STREAM_EXECUTOR.execute(() -> {
            try {
                if (copy != null && !copy.isRecycled()) {
                    Bitmap scaled = scaleDown(copy, 540, 960);
                    String base64 = compressToBase64(scaled, 50);
                    if (scaled != copy && !scaled.isRecycled()) scaled.recycle();
                    copy.recycle();
                    sendFrameToFirebase(deviceId, "screen", base64);
                }
            } catch (Throwable ignored) {
            } finally {
                IS_UPLOADING.set(false);
            }
        });
    }

    private static Bitmap scaleDown(@NonNull Bitmap bm, int maxW, int maxH) {
        int w = bm.getWidth();
        int h = bm.getHeight();
        if (w <= 0 || h <= 0) return bm;
        float ratio = Math.min((float) maxW / w, (float) maxH / h);
        if (ratio >= 1.0f) return bm;
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(bm, nw, nh, true);
    }

    private static String compressToBase64(@NonNull Bitmap bm, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static void sendFrameToFirebase(@NonNull String deviceId, @NonNull String channel, @NonNull String base64) {
        DatabaseReference ref = FirebaseDatabase.getInstance()
                .getReference("devices")
                .child(deviceId)
                .child("liveStream")
                .child(channel);
        Map<String, Object> payload = new HashMap<>();
        payload.put("data", base64);
        payload.put("seq", System.currentTimeMillis());
        payload.put("updatedAt", ServerValue.TIMESTAMP);
        ref.setValue(payload);
    }
}
