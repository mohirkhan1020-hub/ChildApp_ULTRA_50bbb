package com.example.childapp.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

/**
 * TamperReceiver:
 * Airplane mode অন করলে বা SIM পরিবর্তন/খুলে ফেললে Audit Log ও প্যারেন্ট অ্যালার্ট পাঠায়
 */
public class TamperReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;

        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (!prefsHelper.isDeviceLinked()) return;

        String action = intent.getAction();
        String deviceId = prefsHelper.getDeviceId();

        if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(action)) {
            boolean state = intent.getBooleanExtra("state", false);
            if (state) {
                new FirebaseHelper(context).ensureSignedIn(ok -> {
                    if (ok) {
                        new FirebaseHelper(context).logTamperAudit(
                                deviceId, "TAMPER_AIRPLANE_ON",
                                "সতর্কতা! শিশুর ফোনে Airplane Mode চালু করা হয়েছে।"
                        );
                    }
                });
            }
        } else if ("android.intent.action.SIM_STATE_CHANGED".equals(action)) {
            String simState = intent.getStringExtra("ss");
            if ("ABSENT".equals(simState)) {
                new FirebaseHelper(context).ensureSignedIn(ok -> {
                    if (ok) {
                        new FirebaseHelper(context).logTamperAudit(
                                deviceId, "TAMPER_SIM_REMOVED",
                                "সতর্কতা! শিশুর ফোনের SIM কার্ড খোলা হয়েছে বা পাওয়া যাচ্ছে না।"
                        );
                    }
                });
            }
        }
    }
}