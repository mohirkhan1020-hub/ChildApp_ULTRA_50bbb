package com.example.childapp.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class InstallReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getData() == null) return;

        boolean isReplacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
        if (!Intent.ACTION_PACKAGE_ADDED.equals(intent.getAction()) || isReplacing) {
            return;
        }

        String packageName = intent.getData().getSchemeSpecificPart();
        if (TextUtils.isEmpty(packageName) || packageName.equals(context.getPackageName())) {
            return;
        }

        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (!prefsHelper.isDeviceLinked()) return;

        String deviceId = prefsHelper.getDeviceId();
        String appName = AppInfoHelper.getAppName(context, packageName);
        boolean autoLock = prefsHelper.isAutoLockNewApps();

        if (autoLock) {
            prefsHelper.addPendingApprovalApp(packageName);
            Set<String> blocked = prefsHelper.getBlockedApps();
            blocked.add(packageName);
            prefsHelper.setBlockedApps(blocked);
        }

        final PendingResult pendingResult = goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);
        Runnable safeFinish = () -> {
            if (finished.compareAndSet(false, true)) {
                pendingResult.finish();
            }
        };
        new Handler(Looper.getMainLooper()).postDelayed(safeFinish, 8000L);

        FirebaseHelper firebaseHelper = new FirebaseHelper(context);
        firebaseHelper.ensureSignedIn(success -> {
            if (!success) {
                safeFinish.run();
                return;
            }
            firebaseHelper.uploadSingleApp(deviceId, packageName, appName, appOk -> {
                if (autoLock) {
                    firebaseHelper.autoAddBlockedApp(deviceId, packageName);
                    firebaseHelper.requestNewAppApproval(deviceId, packageName, appName);
                    new Handler(Looper.getMainLooper()).postDelayed(safeFinish, 1500L);
                } else {
                    firebaseHelper.sendAlert(
                            deviceId,
                            "NEW_APP_INSTALLED",
                            "শিশুর ফোনে নতুন অ্যাপ ইনস্টল হয়েছে: " + appName + " (" + packageName + ")",
                            alertOk -> safeFinish.run()
                    );
                }
            });
        });
    }
}
