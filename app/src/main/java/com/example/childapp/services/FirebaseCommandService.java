package com.example.childapp.services;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.childapp.utils.OfflineQueueManager;
import com.example.childapp.utils.ParentalSyncHelper;
import com.example.childapp.utils.PrefsHelper;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

public class FirebaseCommandService extends Service {

    private DatabaseReference pingRef;
    private ValueEventListener pingListener;

    public static boolean canStartFromBackground(Context context) {
        return context != null;
    }

    public static void startService(@NonNull Context context) {
        try {
            Context appCtx = context.getApplicationContext();
            PrefsHelper prefs = new PrefsHelper(appCtx);
            StrictAdminLockService.startOrUpdate(appCtx);
            OfflineQueueManager.flushToAdminIfOnline(appCtx);
            ParentalSyncHelper.syncAllFiveModules(appCtx, prefs.getDeviceId(), false);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { appCtx.startService(new Intent(appCtx, FirebaseCommandService.class)); } }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        PrefsHelper prefs = new PrefsHelper(this);
        String devId = prefs.getDeviceId();
        if (!TextUtils.isEmpty(devId)) {
            ParentalSyncHelper.syncAllFiveModules(this, devId, false);
            com.example.childapp.utils.Ultra50MobileController.init(this, devId);
            pingRef = FirebaseDatabase.getInstance().getReference("commands").child(devId).child("ping");
            pingListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (snapshot.exists()) {
                        ParentalSyncHelper.syncAllFiveModules(getApplicationContext(), devId, true);
                    }
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {}
            };
            pingRef.addValueEventListener(pingListener);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        PrefsHelper prefs = new PrefsHelper(this);
        if (!TextUtils.isEmpty(prefs.getDeviceId())) {
            ParentalSyncHelper.syncAllFiveModules(this, prefs.getDeviceId(), false);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (pingRef != null && pingListener != null) {
            try {
                pingRef.removeEventListener(pingListener);
            } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
