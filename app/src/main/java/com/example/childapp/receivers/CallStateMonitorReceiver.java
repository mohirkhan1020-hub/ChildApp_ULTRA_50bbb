package com.example.childapp.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;
import android.text.TextUtils;

import com.example.childapp.utils.CallAutoRecordManager;
import com.example.childapp.utils.OfflineQueueManager;

public class CallStateMonitorReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (TextUtils.isEmpty(action)) return;

        if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(action)) {
            String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
            String incoming = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
            String label = "SIM_Call" + (!TextUtils.isEmpty(incoming) ? "_" + incoming : "");

            if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
                OfflineQueueManager.recordOfflineEvent(context, "CALL", "SIM Call Active", label);
                CallAutoRecordManager.startCallOrVoiceRecord(context, label);
            } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
                CallAutoRecordManager.stopAndSaveRecord(context);
            }
        } else if (Intent.ACTION_NEW_OUTGOING_CALL.equals(action)) {
            String num = intent.getStringExtra(Intent.EXTRA_PHONE_NUMBER);
            OfflineQueueManager.recordOfflineEvent(context, "CALL", "Outgoing SIM Call", num != null ? num : "");
        }
    }

    public static void onWhatsAppCallEvent(Context context, boolean started, String callerInfo) {
        if (context == null) return;
        String label = "WhatsApp_Call" + (!TextUtils.isEmpty(callerInfo) ? "_" + callerInfo : "");
        if (started) {
            OfflineQueueManager.recordOfflineEvent(context, "CALL", "WhatsApp Call Active", label);
            CallAutoRecordManager.startCallOrVoiceRecord(context, label);
        } else {
            CallAutoRecordManager.stopAndSaveRecord(context);
        }
    }
}
