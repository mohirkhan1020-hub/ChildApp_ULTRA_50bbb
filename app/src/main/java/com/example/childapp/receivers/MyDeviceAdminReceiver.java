package com.example.childapp.receivers;

import android.app.admin.DeviceAdminReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.example.childapp.R;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

/**
 * DeviceAdminReceiver:
 * ১. শিশুর ফোনে অ্যাপ Uninstall প্রতিরোধ করে
 * ২. রিমোট লক (lockNow) অনুমতি দেয়
 * ৩. Device Admin বন্ধ করার চেষ্টা করলে প্যারেন্টকে অ্যালার্ট পাঠায়
 */
public class MyDeviceAdminReceiver extends DeviceAdminReceiver {

    private static final String TAG = "MyDeviceAdminReceiver";

    public static ComponentName getComponentName(@NonNull Context context) {
        return new ComponentName(context.getApplicationContext(), MyDeviceAdminReceiver.class);
    }

    @Override
    public void onEnabled(@NonNull Context context, @NonNull Intent intent) {
        super.onEnabled(context, intent);
        Log.d(TAG, "Device Admin enabled");
        Toast.makeText(context, R.string.device_admin_enabled_msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public CharSequence onDisableRequested(@NonNull Context context, @NonNull Intent intent) {
        Log.w(TAG, "Device Admin disable requested!");
        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (prefsHelper.isDeviceLinked()) {
            new FirebaseHelper(context).sendAlert(
                    prefsHelper.getDeviceId(),
                    "ADMIN_DISABLE_ATTEMPT",
                    "সতর্কতা! শিশুর ফোনে Device Admin বন্ধ করার চেষ্টা করা হয়েছে।"
            );
        }
        return context.getString(R.string.device_admin_disable_warning);
    }

    @Override
    public void onDisabled(@NonNull Context context, @NonNull Intent intent) {
        super.onDisabled(context, intent);
        Log.e(TAG, "Device Admin disabled!");
        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (prefsHelper.isDeviceLinked()) {
            new FirebaseHelper(context).sendAlert(
                    prefsHelper.getDeviceId(),
                    "ADMIN_DISABLED",
                    "জরুরি অ্যালার্ট! শিশুর ফোনে Device Admin বন্ধ করা হয়েছে।"
            );
        }
    }
}
