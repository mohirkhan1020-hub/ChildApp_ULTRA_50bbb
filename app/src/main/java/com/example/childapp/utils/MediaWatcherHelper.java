package com.example.childapp.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MediaWatcherHelper {

    private final PrefsHelper prefsHelper;
    private final FirebaseHelper firebaseHelper;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Set<String> processedFiles = Collections.newSetFromMap(
            new LinkedHashMap<String, Boolean>(300, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > 280;
                }
            });

    private long lastScanTimestamp;
    private String activeChatPartner = "WhatsApp Media";

    public MediaWatcherHelper(@NonNull Context context) {
        this.prefsHelper = new PrefsHelper(context);
        this.firebaseHelper = new FirebaseHelper(context);
        this.lastScanTimestamp = System.currentTimeMillis() - 60_000L;
    }

    public void shutdown() {
        try { executor.shutdownNow(); } catch (Exception ignored) {}
    }

    public void setActiveChatPartner(String partner) {
        if (!TextUtils.isEmpty(partner)) {
            this.activeChatPartner = partner;
        }
    }

    public void scanRecentWhatsAppMedia() {
        if (!prefsHelper.isDeviceLinked()) return;
        final String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        executor.execute(() -> {
            long scanStart = System.currentTimeMillis();
            File root = Environment.getExternalStorageDirectory();

            firebaseHelper.ensureSignedIn(ok -> {
                if (!ok) return;

                File[] mediaRoots = {
                        new File(root, "Android/media/com.whatsapp/WhatsApp/Media"),
                        new File(root, "WhatsApp/Media")
                };

                for (File mediaRoot : mediaRoots) {
                    if (!mediaRoot.exists()) continue;
                    scanImageFolder(new File(mediaRoot, "WhatsApp Images"), deviceId, "INCOMING", true, "WhatsApp");
                    scanImageFolder(new File(mediaRoot, "WhatsApp Images/Sent"), deviceId, "OUTGOING", true, "WhatsApp Sent");
                    scanVoiceFolder(new File(mediaRoot, "WhatsApp Voice Notes"), deviceId);
                }

                scanImageFolder(new File(root, "DCIM/Camera"), deviceId, "LOCAL", false, "Camera");
                scanImageFolder(new File(root, "Pictures/Screenshots"), deviceId, "LOCAL", false, "Screenshots");
                scanImageFolder(new File(root, "Download"), deviceId, "LOCAL", false, "Downloads");

                lastScanTimestamp = scanStart - 2000L;
            });
        });
    }

    private void scanImageFolder(File dir, String deviceId, String direction,
                                 boolean uploadToChat, String sourceLabel) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;

        for (File f : files) {
            if (!f.isFile() || f.lastModified() <= lastScanTimestamp || processedFiles.contains(f.getAbsolutePath())) {
                continue;
            }
            String name = f.getName().toLowerCase(Locale.US);
            if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp"))) {
                continue;
            }
            processedFiles.add(f.getAbsolutePath());

            if (uploadToChat) {
                String base64Img = compressImageToBase64(f);
                if (base64Img != null) {
                    String sender = "OUTGOING".equals(direction) ? "Child (Self)" : activeChatPartner;
                    firebaseHelper.uploadChatMessage(
                            deviceId, AppInfoHelper.getTodayDateKey(),
                            "WhatsApp", "com.whatsapp",
                            activeChatPartner, sender,
                            "📷 Photo", direction, "IMAGE", base64Img, f.lastModified()
                    );
                }
            }

            ImageSafetyScanner.ScanResult scan = ImageSafetyScanner.scanImage(f);
            if (scan.flagged) {
                String thumb = ImageSafetyScanner.createPreviewThumbnailBase64(f);
                if (thumb != null) {
                    firebaseHelper.uploadFlaggedImage(
                            deviceId, AppInfoHelper.getTodayDateKey(),
                            f.getName(), sourceLabel,
                            scan.riskScore, scan.reason, thumb, f.lastModified()
                    );
                }
            }
        }
    }

    private void scanVoiceFolder(File voiceRoot, String deviceId) {
        if (!voiceRoot.exists() || !voiceRoot.isDirectory()) return;
        File[] subDirs = voiceRoot.listFiles();
        if (subDirs == null) return;

        for (File sub : subDirs) {
            if (!sub.isDirectory() || sub.lastModified() < lastScanTimestamp - 300_000L) continue;
            File[] voiceFiles = sub.listFiles();
            if (voiceFiles == null) continue;

            for (File vf : voiceFiles) {
                if (vf.isFile() && vf.lastModified() > lastScanTimestamp && !processedFiles.contains(vf.getAbsolutePath())) {
                    String name = vf.getName().toLowerCase(Locale.US);
                    if ((name.endsWith(".opus") || name.endsWith(".m4a") || name.endsWith(".ogg") || name.endsWith(".mp3"))
                            && vf.length() > 500 && vf.length() <= 220 * 1024) {
                        processedFiles.add(vf.getAbsolutePath());
                        String base64Audio = fileToBase64(vf);
                        if (base64Audio != null) {
                            firebaseHelper.uploadChatMessage(
                                    deviceId, AppInfoHelper.getTodayDateKey(),
                                    "WhatsApp", "com.whatsapp",
                                    activeChatPartner, activeChatPartner,
                                    "🎤 Voice Message", "INCOMING", "VOICE", base64Audio, vf.lastModified()
                            );
                        }
                    }
                }
            }
        }
    }

    private String compressImageToBase64(File imgFile) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imgFile.getAbsolutePath(), bounds);

            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sampleSize = 1;
            while (maxDim / sampleSize > 360) {
                sampleSize *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            Bitmap bmp = BitmapFactory.decodeFile(imgFile.getAbsolutePath(), opts);
            if (bmp == null) return null;

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 45, baos);
            bmp.recycle();

            byte[] bytes = baos.toByteArray();
            if (bytes.length > 60 * 1024) return null;
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private String fileToBase64(File file) {
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int read = fis.read(bytes);
            if (read > 0) {
                return Base64.encodeToString(bytes, Base64.NO_WRAP);
            }
        } catch (Exception ignored) {}
        return null;
    }
}