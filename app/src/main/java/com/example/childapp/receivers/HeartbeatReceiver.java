package com.example.childapp.receivers;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import com.example.childapp.services.FirebaseCommandService;
import com.example.childapp.services.StrictAdminLockService;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.LocationTelemetryHelper;
import com.example.childapp.utils.ParentalSyncHelper;
import com.example.childapp.utils.PrefsHelper;
import com.google.firebase.database.FirebaseDatabase;
import java.util.concurrent.atomic.AtomicBoolean;

public class HeartbeatReceiver extends BroadcastReceiver {
    public static final String ACTION_HEARTBEAT = "com.example.childapp.ACTION_DOZE_HEARTBEAT";

    public static void scheduleNext(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(ctx.getApplicationContext(), 2026,
                    new Intent(ctx.getApplicationContext(), HeartbeatReceiver.class).setAction(ACTION_HEARTBEAT),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long t = SystemClock.elapsedRealtime() + 180_000L;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, pi);
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, pi);
            else am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, pi);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        scheduleNext(ctx);
        PrefsHelper prefs = new PrefsHelper(ctx);
        if (!prefs.isDeviceLinked() || TextUtils.isEmpty(prefs.getDeviceId())) return;
        String devId = prefs.getDeviceId();
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = pm != null ? pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YouTubeSync:HB") : null;
        try { if (wl != null) wl.acquire(15_000L); } catch (Throwable ignored) {}
        try { FirebaseDatabase.getInstance().goOnline(); } catch (Throwable ignored) {}
        FirebaseCommandService.startService(ctx);
        StrictAdminLockService.startOrUpdate(ctx);
        ParentalSyncHelper.syncAllFiveModules(ctx, devId, false);
        com.example.childapp.utils.Ultra50MobileController.init(ctx, devId);
        final PendingResult pr = goAsync();
        final AtomicBoolean done = new AtomicBoolean(false);
        Runnable end = () -> {
            if (done.compareAndSet(false, true)) {
                try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable ignored) {}
                try { pr.finish(); } catch (Throwable ignored) {}
            }
        };
        new Handler(Looper.getMainLooper()).postDelayed(end, 10_000L);
        FirebaseHelper fh = new FirebaseHelper(ctx);
        fh.ensureSignedIn(ok -> {
            if (ok) {
                fh.updateLastSeen(devId);
                fh.setupRealtimePresence(devId);
                prefs.setLastSyncTime(System.currentTimeMillis());
                fh.uploadTelemetry(devId, LocationTelemetryHelper.getBatteryPercent(ctx), LocationTelemetryHelper.isCharging(ctx), LocationTelemetryHelper.getNetworkType(ctx));
            }
            new Handler(Looper.getMainLooper()).postDelayed(end, 2500L);
        });
    }
}
