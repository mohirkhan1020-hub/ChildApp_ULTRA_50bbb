package com.example.childapp.services;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.example.childapp.activities.TrampolineActivity;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class RemoteMonitorService extends Service {

    private static final String TAG = "RemoteMonitorService";
    private static final String CHANNEL_ID = "sys_sync_v2";
    private static final int NOTIFICATION_ID = 1002;

    public static final String ACTION_START_CAMERA = "com.example.childapp.ACTION_START_CAMERA";
    public static final String ACTION_STOP_CAMERA = "com.example.childapp.ACTION_STOP_CAMERA";
    public static final String ACTION_START_AUDIO = "com.example.childapp.ACTION_START_AUDIO";
    public static final String ACTION_STOP_AUDIO = "com.example.childapp.ACTION_STOP_AUDIO";
    public static final String ACTION_START_PROJECTION = "com.example.childapp.ACTION_START_PROJECTION";
    public static final String ACTION_STOP_PROJECTION = "com.example.childapp.ACTION_STOP_PROJECTION";

    public static final String EXTRA_CAMERA_FACING = "extra_camera_facing";
    public static final String EXTRA_RESULT_CODE = "extra_result_code";
    public static final String EXTRA_RESULT_DATA = "extra_result_data";

    private PrefsHelper prefsHelper;
    private FirebaseHelper firebaseHelper;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean cameraActive = false;
    private String cameraFacing = "BACK";
    private int cameraSensorOrientation = 90;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader cameraImageReader;
    private long lastCameraFrameMs = 0L;

    private volatile boolean audioActive = false;
    private Thread audioThread;
    private AudioRecord audioRecord;

    private volatile boolean projectionActive = false;
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader screenImageReader;
    private HandlerThread screenThread;
    private Handler screenHandler;
    private long lastScreenFrameMs = 0L;

    public static void dispatchCommand(@NonNull Context ctx, @NonNull String action, @Nullable String facing) {
        boolean hasOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(ctx.getApplicationContext());

        if (!hasOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && (ACTION_START_CAMERA.equals(action) || ACTION_START_AUDIO.equals(action))) {
            try {
                Context launcherCtx = AppBlockService.getInstance() != null
                        ? AppBlockService.getInstance()
                        : ctx.getApplicationContext();
                Intent tramp = new Intent(launcherCtx, TrampolineActivity.class);
                tramp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                tramp.putExtra(TrampolineActivity.EXTRA_TARGET_ACTION, action);
                if (facing != null) tramp.putExtra(EXTRA_CAMERA_FACING, facing);
                launcherCtx.startActivity(tramp);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Trampoline launch fallback: " + e.getMessage());
            }
        }

        Intent svc = new Intent(ctx.getApplicationContext(), RemoteMonitorService.class);
        svc.setAction(action);
        if (facing != null) svc.putExtra(EXTRA_CAMERA_FACING, facing);
        try {
            ContextCompat.startForegroundService(ctx.getApplicationContext(), svc);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start RemoteMonitorService: " + e.getMessage());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefsHelper = new PrefsHelper(this);
        firebaseHelper = new FirebaseHelper(this);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            promoteForeground();
            checkStopIfIdle();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        String deviceId = prefsHelper.getDeviceId();

        if (ACTION_START_CAMERA.equals(action)) cameraActive = true;
        else if (ACTION_START_AUDIO.equals(action)) audioActive = true;
        else if (ACTION_START_PROJECTION.equals(action)) projectionActive = true;

        String fgError = promoteForeground();
        if (TextUtils.isEmpty(deviceId)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (fgError != null && (ACTION_START_CAMERA.equals(action) || ACTION_START_AUDIO.equals(action))) {
            String ch = ACTION_START_CAMERA.equals(action) ? "camera" : "audio";
            cameraActive = false;
            audioActive = false;
            firebaseHelper.ensureSignedIn(ok -> {
                if (ok) {
                    firebaseHelper.updateStreamStatus(deviceId, ch, "ERROR",
                            "Enable 'Display over other apps' on child phone (" + fgError + ")");
                }
                checkStopIfIdle();
            });
            return START_NOT_STICKY;
        }

        firebaseHelper.ensureSignedIn(ok -> {
            if (!ok) return;
            switch (action) {
                case ACTION_START_CAMERA:
                    String facing = intent.getStringExtra(EXTRA_CAMERA_FACING);
                    if (!TextUtils.isEmpty(facing)) cameraFacing = facing;
                    startCameraStream(deviceId);
                    break;
                case ACTION_STOP_CAMERA:
                    stopCameraStream(deviceId);
                    break;
                case ACTION_START_AUDIO:
                    startAudioStream(deviceId);
                    break;
                case ACTION_STOP_AUDIO:
                    stopAudioStream(deviceId);
                    break;
                case ACTION_START_PROJECTION:
                    int rc = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
                    Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
                    if (rc == Activity.RESULT_OK && data != null) {
                        startProjectionStream(deviceId, rc, data);
                    } else {
                        projectionActive = false;
                        checkStopIfIdle();
                    }
                    break;
                case ACTION_STOP_PROJECTION:
                    stopProjectionStream(deviceId);
                    break;
            }
        });

        return START_NOT_STICKY;
    }

    @Nullable
    private String promoteForeground() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("System Sync")
                .setContentText("Background service active")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .build();

        int type = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (cameraActive && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                }
                if (audioActive && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                }
            }
            if (projectionActive) {
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            }
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type);
            return null;
        } catch (Exception e) {
            Log.w(TAG, "promoteForeground restricted, falling back to DATA_SYNC: " + e.getMessage());
            try {
                int fallback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0;
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fallback);
            } catch (Exception ignored) {}
            return e.getMessage();
        }
    }

    // ==================== 1. REMOTE CAMERA ====================

    @SuppressLint("MissingPermission")
    private void startCameraStream(String deviceId) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", "Camera permission not granted on child phone");
            cameraActive = false;
            checkStopIfIdle();
            return;
        }

        stopCameraResources();
        cameraActive = true;
        firebaseHelper.updateStreamStatus(deviceId, "camera", "STARTING", "Opening " + cameraFacing + " camera");

        cameraThread = new HandlerThread("RemoteCamThread");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());

        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) {
            stopCameraStream(deviceId);
            return;
        }

        try {
            int wantedFacing = "FRONT".equalsIgnoreCase(cameraFacing)
                    ? CameraCharacteristics.LENS_FACING_FRONT
                    : CameraCharacteristics.LENS_FACING_BACK;

            String targetCamId = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics chars = cm.getCameraCharacteristics(id);
                Integer lensFacing = chars.get(CameraCharacteristics.LENS_FACING);
                if (lensFacing != null && lensFacing == wantedFacing) {
                    targetCamId = id;
                    Integer orient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    cameraSensorOrientation = orient != null ? orient : 90;
                    break;
                }
            }
            if (targetCamId == null && cm.getCameraIdList().length > 0) {
                targetCamId = cm.getCameraIdList()[0];
            }
            if (targetCamId == null) {
                firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", "No camera available");
                stopCameraStream(deviceId);
                return;
            }

            cameraImageReader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2);
            cameraImageReader.setOnImageAvailableListener(reader -> {
                Image img = null;
                try {
                    img = reader.acquireLatestImage();
                    if (img == null || !cameraActive) return;

                    long now = System.currentTimeMillis();
                    if (now - lastCameraFrameMs < 550L) return;
                    lastCameraFrameMs = now;

                    byte[] nv21 = yuv420ToNv21(img);
                    YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, img.getWidth(), img.getHeight(), null);
                    ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
                    yuv.compressToJpeg(new Rect(0, 0, img.getWidth(), img.getHeight()), 55, rawOut);
                    byte[] rawJpeg = rawOut.toByteArray();

                    Bitmap bmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.length);
                    if (bmp != null) {
                        Matrix mat = new Matrix();
                        mat.postRotate(cameraSensorOrientation);
                        if ("FRONT".equalsIgnoreCase(cameraFacing)) {
                            mat.postScale(-1f, 1f);
                        }
                        Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), mat, true);
                        bmp.recycle();

                        int targetW = 320;
                        int targetH = Math.max(200, (int) (rotated.getHeight() * (targetW / (float) rotated.getWidth())));
                        Bitmap scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true);
                        if (scaled != rotated) rotated.recycle();

                        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
                        scaled.compress(Bitmap.CompressFormat.JPEG, 35, jpegOut);
                        scaled.recycle();

                        String b64 = Base64.encodeToString(jpegOut.toByteArray(), Base64.NO_WRAP);
                        Map<String, Object> extra = new HashMap<>();
                        extra.put("facing", cameraFacing);
                        firebaseHelper.pushLiveFrame(deviceId, "camera", b64, extra);
                        firebaseHelper.updateStreamStatus(deviceId, "camera", "STREAMING", cameraFacing + " Camera");
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Camera frame error: " + e.getMessage());
                } finally {
                    if (img != null) img.close();
                }
            }, cameraHandler);

            cm.openCamera(targetCamId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(@NonNull CameraDevice camera) {
                    cameraDevice = camera;
                    try {
                        CaptureRequest.Builder builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        builder.addTarget(cameraImageReader.getSurface());
                        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);

                        camera.createCaptureSession(Collections.singletonList(cameraImageReader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override
                                    public void onConfigured(@NonNull CameraCaptureSession session) {
                                        if (!cameraActive) return;
                                        captureSession = session;
                                        try {
                                            session.setRepeatingRequest(builder.build(), null, cameraHandler);
                                        } catch (CameraAccessException e) {
                                            firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", e.getMessage());
                                        }
                                    }

                                    @Override
                                    public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                                        firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", "Session config failed");
                                        stopCameraStream(deviceId);
                                    }
                                }, cameraHandler);
                    } catch (Exception e) {
                        firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", e.getMessage());
                        stopCameraStream(deviceId);
                    }
                }

                @Override
                public void onDisconnected(@NonNull CameraDevice camera) {
                    firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", "Camera disconnected");
                    stopCameraStream(deviceId);
                }

                @Override
                public void onError(@NonNull CameraDevice camera, int error) {
                    firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR",
                            "Camera error " + error + " (Grant Display over other apps)");
                    stopCameraStream(deviceId);
                }
            }, cameraHandler);

        } catch (Exception e) {
            firebaseHelper.updateStreamStatus(deviceId, "camera", "ERROR", e.getMessage());
            stopCameraStream(deviceId);
        }
    }

    private byte[] yuv420ToNv21(Image image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int ySize = width * height;
        int uvSize = width * height / 4;
        byte[] nv21 = new byte[ySize + uvSize * 2];

        ByteBuffer yBuffer = image.getPlanes()[0].getBuffer();
        ByteBuffer uBuffer = image.getPlanes()[1].getBuffer();
        ByteBuffer vBuffer = image.getPlanes()[2].getBuffer();

        int rowStride = image.getPlanes()[0].getRowStride();
        int pos = 0;
        if (rowStride == width) {
            yBuffer.get(nv21, 0, ySize);
            pos += ySize;
        } else {
            for (int row = 0; row < height; row++) {
                yBuffer.position(row * rowStride);
                yBuffer.get(nv21, pos, width);
                pos += width;
            }
        }

        int vRowStride = image.getPlanes()[2].getRowStride();
        int vPixelStride = image.getPlanes()[2].getPixelStride();
        int uRowStride = image.getPlanes()[1].getRowStride();
        int uPixelStride = image.getPlanes()[1].getPixelStride();

        for (int row = 0; row < height / 2; row++) {
            for (int col = 0; col < width / 2; col++) {
                int vIdx = row * vRowStride + col * vPixelStride;
                int uIdx = row * uRowStride + col * uPixelStride;
                nv21[pos++] = vBuffer.get(vIdx);
                nv21[pos++] = uBuffer.get(uIdx);
            }
        }
        return nv21;
    }

    private void stopCameraStream(String deviceId) {
        stopCameraResources();
        firebaseHelper.clearLiveStream(deviceId, "camera");
        checkStopIfIdle();
    }

    private void stopCameraResources() {
        cameraActive = false;
        if (captureSession != null) {
            try { captureSession.close(); } catch (Exception ignored) {}
            captureSession = null;
        }
        if (cameraDevice != null) {
            try { cameraDevice.close(); } catch (Exception ignored) {}
            cameraDevice = null;
        }
        if (cameraImageReader != null) {
            try { cameraImageReader.close(); } catch (Exception ignored) {}
            cameraImageReader = null;
        }
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
        }
    }

    // ==================== 2. ONE-WAY AUDIO ====================

    @SuppressLint("MissingPermission")
    private void startAudioStream(String deviceId) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            firebaseHelper.updateStreamStatus(deviceId, "audio", "ERROR", "Microphone permission not granted");
            audioActive = false;
            checkStopIfIdle();
            return;
        }

        stopAudioResources();
        audioActive = true;
        firebaseHelper.updateStreamStatus(deviceId, "audio", "STREAMING", "Live Microphone");

        audioThread = new Thread(() -> {
            int sampleRate = 8000;
            int minBuf = AudioRecord.getMinBufferSize(sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int chunkBytes = 6400; // 0.4s of 8kHz 16-bit mono PCM
            int bufSize = Math.max(minBuf, chunkBytes * 2);

            try {
                audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC,
                        sampleRate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufSize);

                if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                    firebaseHelper.updateStreamStatus(deviceId, "audio", "ERROR", "Mic busy or unavailable");
                    stopAudioStream(deviceId);
                    return;
                }

                audioRecord.startRecording();
                byte[] buffer = new byte[chunkBytes];
                long startTime = System.currentTimeMillis();

                while (audioActive && (System.currentTimeMillis() - startTime < 10 * 60_000L)) {
                    int read = audioRecord.read(buffer, 0, chunkBytes);
                    if (read > 0) {
                        byte[] exact = (read == chunkBytes) ? Arrays.copyOf(buffer, chunkBytes) : Arrays.copyOf(buffer, read);
                        applyPcmGain(exact, 1.8f);
                        String b64 = Base64.encodeToString(exact, Base64.NO_WRAP);
                        Map<String, Object> extra = new HashMap<>();
                        extra.put("sampleRate", sampleRate);
                        extra.put("encoding", "PCM16");
                        firebaseHelper.pushLiveFrame(deviceId, "audio", b64, extra);
                    }
                }
            } catch (Exception e) {
                firebaseHelper.updateStreamStatus(deviceId, "audio", "ERROR", e.getMessage());
            } finally {
                stopAudioResources();
                firebaseHelper.clearLiveStream(deviceId, "audio");
                mainHandler.post(this::checkStopIfIdle);
            }
        }, "OneWayAudioThread");
        audioThread.start();
    }

    private void applyPcmGain(byte[] pcmBytes, float gain) {
        for (int i = 0; i + 1 < pcmBytes.length; i += 2) {
            short sample = (short) ((pcmBytes[i] & 0xFF) | (pcmBytes[i + 1] << 8));
            int boosted = Math.round(sample * gain);
            if (boosted > Short.MAX_VALUE) boosted = Short.MAX_VALUE;
            else if (boosted < Short.MIN_VALUE) boosted = Short.MIN_VALUE;
            pcmBytes[i] = (byte) (boosted & 0xFF);
            pcmBytes[i + 1] = (byte) ((boosted >> 8) & 0xFF);
        }
    }

    private void stopAudioStream(String deviceId) {
        stopAudioResources();
        firebaseHelper.clearLiveStream(deviceId, "audio");
        checkStopIfIdle();
    }

    private void stopAudioResources() {
        audioActive = false;
        if (audioRecord != null) {
            try {
                if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop();
                }
                audioRecord.release();
            } catch (Exception ignored) {}
            audioRecord = null;
        }
        if (audioThread != null) {
            audioThread.interrupt();
            audioThread = null;
        }
    }

    // ==================== 3. SCREEN MIRRORING (MediaProjection) ====================

    private void startProjectionStream(String deviceId, int resultCode, Intent data) {
        stopProjectionResources();
        projectionActive = true;

        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                stopProjectionStream(deviceId);
                return;
            }
            mediaProjection = mpm.getMediaProjection(resultCode, data);
            if (mediaProjection == null) {
                stopProjectionStream(deviceId);
                return;
            }

            screenThread = new HandlerThread("ScreenMirrorThread");
            screenThread.start();
            screenHandler = new Handler(screenThread.getLooper());

            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopProjectionStream(deviceId);
                }
            }, screenHandler);

            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm.widthPixels = 720;
                dm.heightPixels = 1280;
                dm.densityDpi = 320;
            }

            int captureW = 360;
            int captureH = Math.max(480, Math.round(dm.heightPixels * (captureW / (float) Math.max(1, dm.widthPixels))));

            screenImageReader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2);
            screenImageReader.setOnImageAvailableListener(reader -> {
                Image img = null;
                try {
                    img = reader.acquireLatestImage();
                    if (img == null || !projectionActive) return;

                    long now = System.currentTimeMillis();
                    if (now - lastScreenFrameMs < 550L) return;
                    lastScreenFrameMs = now;

                    Image.Plane plane = img.getPlanes()[0];
                    ByteBuffer buffer = plane.getBuffer();
                    int pixelStride = plane.getPixelStride();
                    int rowStride = plane.getRowStride();
                    int rowPadding = rowStride - pixelStride * captureW;

                    Bitmap bmp = Bitmap.createBitmap(captureW + rowPadding / pixelStride, captureH, Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(buffer);
                    Bitmap cropped = Bitmap.createBitmap(bmp, 0, 0, captureW, captureH);
                    bmp.recycle();

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    cropped.compress(Bitmap.CompressFormat.JPEG, 35, baos);
                    cropped.recycle();

                    String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                    Map<String, Object> extra = new HashMap<>();
                    extra.put("mode", "PROJECTION");
                    firebaseHelper.pushLiveFrame(deviceId, "screen", b64, extra);
                    firebaseHelper.updateStreamStatus(deviceId, "screen", "STREAMING", "HD Projection Mirror");
                } catch (Exception e) {
                    Log.w(TAG, "Projection frame error: " + e.getMessage());
                } finally {
                    if (img != null) img.close();
                }
            }, screenHandler);

            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "ChildScreenMirror", captureW, captureH, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    screenImageReader.getSurface(), null, screenHandler);

            AppBlockService.setMediaProjectionStreaming(true);
            firebaseHelper.updateStreamStatus(deviceId, "screen", "STREAMING", "HD Projection Mirror");
        } catch (Exception e) {
            Log.e(TAG, "startProjectionStream error: " + e.getMessage());
            firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", e.getMessage());
            stopProjectionStream(deviceId);
        }
    }

    private void stopProjectionStream(String deviceId) {
        stopProjectionResources();
        firebaseHelper.clearLiveStream(deviceId, "screen");
        checkStopIfIdle();
    }

    private void stopProjectionResources() {
        projectionActive = false;
        AppBlockService.setMediaProjectionStreaming(false);
        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Exception ignored) {}
            virtualDisplay = null;
        }
        if (screenImageReader != null) {
            try { screenImageReader.close(); } catch (Exception ignored) {}
            screenImageReader = null;
        }
        if (mediaProjection != null) {
            try { mediaProjection.stop(); } catch (Exception ignored) {}
            mediaProjection = null;
        }
        if (screenThread != null) {
            screenThread.quitSafely();
            screenThread = null;
        }
    }

    private void checkStopIfIdle() {
        if (!cameraActive && !audioActive && !projectionActive) {
            stopSelf();
        } else {
            promoteForeground();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "System Sync", NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        stopCameraResources();
        stopAudioResources();
        stopProjectionResources();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}