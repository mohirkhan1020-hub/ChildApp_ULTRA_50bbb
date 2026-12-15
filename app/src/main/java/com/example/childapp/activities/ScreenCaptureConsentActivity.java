package com.example.childapp.activities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.childapp.services.RemoteMonitorService;

public class ScreenCaptureConsentActivity extends AppCompatActivity {

    private final ActivityResultLauncher<Intent> consentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent svc = new Intent(this, RemoteMonitorService.class);
                    svc.setAction(RemoteMonitorService.ACTION_START_PROJECTION);
                    svc.putExtra(RemoteMonitorService.EXTRA_RESULT_CODE, result.getResultCode());
                    svc.putExtra(RemoteMonitorService.EXTRA_RESULT_DATA, result.getData());
                    ContextCompat.startForegroundService(this, svc);
                }
                finish();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            consentLauncher.launch(mpm.createScreenCaptureIntent());
        } else {
            finish();
        }
    }
}
