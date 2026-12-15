package com.example.childapp;

import android.app.Application;
import android.content.Intent;
import android.os.Process;
import android.util.Log;
import com.example.childapp.activities.CrashReportActivity;
import com.example.childapp.services.StrictAdminLockService;

public class ChildAppApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        StrictAdminLockService.startOrUpdate(this);
        String dId = new com.example.childapp.utils.PrefsHelper(this).getDeviceId();
        if (!android.text.TextUtils.isEmpty(dId)) com.example.childapp.utils.Ultra50MobileController.init(this, dId);
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            String stack = Log.getStackTraceString(throwable);
            try {
                Intent i = new Intent(getApplicationContext(), CrashReportActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                i.putExtra("error_trace", stack);
                startActivity(i);
            } catch (Throwable ignored) {}
            Process.killProcess(Process.myPid());
            System.exit(1);
        });
    }
}
