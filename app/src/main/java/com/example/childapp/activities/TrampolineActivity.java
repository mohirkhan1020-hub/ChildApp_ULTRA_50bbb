package com.example.childapp.activities;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import com.example.childapp.services.RemoteMonitorService;

public class TrampolineActivity extends Activity {

    public static final String EXTRA_TARGET_ACTION = "extra_target_action";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        if (in != null) {
            String action = in.getStringExtra(EXTRA_TARGET_ACTION);
            String facing = in.getStringExtra(RemoteMonitorService.EXTRA_CAMERA_FACING);
            if (!TextUtils.isEmpty(action)) {
                Intent svc = new Intent(this, RemoteMonitorService.class);
                svc.setAction(action);
                if (!TextUtils.isEmpty(facing)) {
                    svc.putExtra(RemoteMonitorService.EXTRA_CAMERA_FACING, facing);
                }
                try {
                    ContextCompat.startForegroundService(this, svc);
                } catch (Exception ignored) {}
            }
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) {
                finish();
                overridePendingTransition(0, 0);
            }
        }, 350L);
    }
}