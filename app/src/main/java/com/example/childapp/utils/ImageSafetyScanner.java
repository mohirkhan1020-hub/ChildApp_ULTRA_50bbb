package com.example.childapp.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Locale;

/**
 * On-device lightweight heuristic scanner for suspected inappropriate images.
 * Uses YCbCr + HSV skin-ratio + center-region weighting + filename risk cues.
 */
public class ImageSafetyScanner {

    public static class ScanResult {
        public final boolean flagged;
        public final int riskScore;
        public final String reason;

        public ScanResult(boolean flagged, int riskScore, String reason) {
            this.flagged = flagged;
            this.riskScore = riskScore;
            this.reason = reason;
        }
    }

    private static final String[] RISKY_NAME_HINTS = {
            "nude", "xxx", "porn", "nsfw", "sex", "bikini", "lingerie", "18+"
    };

    @NonNull
    public static ScanResult scanImage(@NonNull File imgFile) {
        if (!imgFile.exists() || !imgFile.isFile() || imgFile.length() < 8 * 1024) {
            return new ScanResult(false, 0, "Too small");
        }

        String lowerName = imgFile.getName().toLowerCase(Locale.US);
        int nameBonus = 0;
        for (String hint : RISKY_NAME_HINTS) {
            if (lowerName.contains(hint)) {
                nameBonus = 30;
                break;
            }
        }

        Bitmap bmp = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imgFile.getAbsolutePath(), bounds);

            if (bounds.outWidth < 120 || bounds.outHeight < 120) {
                return new ScanResult(false, 0, "Icon/Small");
            }

            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (maxDim / sample > 128) {
                sample *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bmp = BitmapFactory.decodeFile(imgFile.getAbsolutePath(), opts);
            if (bmp == null) {
                return new ScanResult(false, 0, "Decode failed");
            }

            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int totalPixels = w * h;
            if (totalPixels <= 0) return new ScanResult(false, 0, "Empty");

            int skinPixels = 0;
            int centerSkinPixels = 0;
            int centerTotal = 0;

            int cxMin = w / 5;
            int cxMax = (w * 4) / 5;
            int cyMin = h / 5;
            int cyMax = (h * 4) / 5;

            float[] hsv = new float[3];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int pixel = bmp.getPixel(x, y);
                    int r = Color.red(pixel);
                    int g = Color.green(pixel);
                    int b = Color.blue(pixel);

                    boolean inCenter = (x >= cxMin && x <= cxMax && y >= cyMin && y <= cyMax);
                    if (inCenter) centerTotal++;

                    if (isSkinPixel(r, g, b, hsv)) {
                        skinPixels++;
                        if (inCenter) centerSkinPixels++;
                    }
                }
            }

            float overallRatio = (skinPixels * 100f) / totalPixels;
            float centerRatio = centerTotal > 0 ? (centerSkinPixels * 100f) / centerTotal : 0f;

            // Weighted score: high center skin exposure + overall skin coverage
            int score = Math.round((overallRatio * 0.7f) + (centerRatio * 0.55f)) + nameBonus;
            score = Math.min(100, Math.max(0, score));

            boolean flagged = (overallRatio >= 38f && centerRatio >= 45f) || score >= 62;
            String reason = nameBonus > 0
                    ? String.format(Locale.US, "Filename + Skin %.0f%%", overallRatio)
                    : String.format(Locale.US, "High skin exposure (%.0f%% / center %.0f%%)", overallRatio, centerRatio);

            return new ScanResult(flagged, score, reason);
        } catch (Exception e) {
            return new ScanResult(false, 0, "Error");
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }

    private static boolean isSkinPixel(int r, int g, int b, float[] hsv) {
        // YCbCr skin chrominance bounds
        double cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
        double cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
        boolean ycbcrSkin = (cb >= 77 && cb <= 127) && (cr >= 133 && cr <= 173);
        if (!ycbcrSkin) return false;

        // HSV check to filter out overly pale/dark noise
        Color.RGBToHSV(r, g, b, hsv);
        float hue = hsv[0];
        float sat = hsv[1];
        float val = hsv[2];
        boolean hsvSkin = (hue >= 0 && hue <= 50) && (sat >= 0.15f && sat <= 0.75f) && (val >= 0.25f);
        return hsvSkin && (r > g) && (r > b);
    }

    @Nullable
    public static String createPreviewThumbnailBase64(@NonNull File imgFile) {
        Bitmap bmp = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imgFile.getAbsolutePath(), bounds);
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (maxDim / sample > 360) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            bmp = BitmapFactory.decodeFile(imgFile.getAbsolutePath(), opts);
            if (bmp == null) return null;

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 50, baos);
            byte[] bytes = baos.toByteArray();
            if (bytes.length > 120 * 1024) return null;
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }
}
