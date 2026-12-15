package com.example.childapp.utils;

import android.content.Context;
import android.media.MediaRecorder;
import android.os.Build;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import java.io.File;

public final class CallAutoRecordManager {

    private static MediaRecorder recorder;
    private static File currentAudioFile;
    private static String currentSource = "";
    private static long recordStartMs = 0L;

    private CallAutoRecordManager() {}

    public static synchronized void startCallOrVoiceRecord(@NonNull Context context, @NonNull String sourceLabel) {
        stopAndSaveRecord(context);
        try {
            File dir = new File(context.getApplicationContext().getFilesDir(), "call_voice_records");
            if (!dir.exists()) dir.mkdirs();
            String safeSrc = sourceLabel.replaceAll("[^a-zA-Z0-9_-]", "_");
            currentAudioFile = new File(dir, safeSrc + "_" + System.currentTimeMillis() + ".m4a");
            currentSource = sourceLabel;
            recordStartMs = System.currentTimeMillis();

            recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(context.getApplicationContext())
                    : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(currentAudioFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
        } catch (Throwable ignored) {
            recorder = null;
            currentAudioFile = null;
        }
    }

    public static synchronized void stopAndSaveRecord(@NonNull Context context) {
        if (recorder == null) return;
        try {
            recorder.stop();
        } catch (Throwable ignored) {
        }
        try {
            recorder.release();
        } catch (Throwable ignored) {
        }
        recorder = null;

        long durSec = Math.max(1L, (System.currentTimeMillis() - recordStartMs) / 1000L);
        String path = currentAudioFile != null ? currentAudioFile.getAbsolutePath() : "";
        String src = !TextUtils.isEmpty(currentSource) ? currentSource : "Call/Voice";
        currentAudioFile = null;
        currentSource = "";

        if (!TextUtils.isEmpty(path)) {
            OfflineQueueManager.recordOfflineEvent(
                    context,
                    "VOICE",
                    src + " Audio (" + durSec + "s)",
                    "Saved: " + path
            );
        }
    }
}
