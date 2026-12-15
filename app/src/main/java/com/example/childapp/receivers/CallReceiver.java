package com.example.childapp.receivers;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

import java.util.concurrent.atomic.AtomicBoolean;

public class CallReceiver extends BroadcastReceiver {

    private static volatile long lastLoggedCallTimestamp = 0L;

    @SuppressLint("MissingPermission")
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            return;
        }

        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (!prefsHelper.isDeviceLinked()) return;

        String stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (stateStr == null) return;

        FirebaseHelper firebaseHelper = new FirebaseHelper(context);
        String deviceId = prefsHelper.getDeviceId();

        if (TelephonyManager.EXTRA_STATE_RINGING.equals(stateStr)) {
            String incomingNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
            if (!TextUtils.isEmpty(incomingNumber) && prefsHelper.isBlockUnknownCallsEnabled()) {
                if (!isNumberInContacts(context, incomingNumber)) {
                    rejectOrSilenceCall(context);
                    final PendingResult pendingResult = goAsync();
                    final AtomicBoolean finished = new AtomicBoolean(false);
                    Runnable safeFinish = () -> {
                        if (finished.compareAndSet(false, true)) pendingResult.finish();
                    };
                    new Handler(Looper.getMainLooper()).postDelayed(safeFinish, 8000L);

                    firebaseHelper.ensureSignedIn(ok -> {
                        if (!ok) {
                            safeFinish.run();
                            return;
                        }
                        firebaseHelper.uploadCallLog(deviceId, AppInfoHelper.getTodayDateKey(),
                                incomingNumber, "Unknown Caller", "BLOCKED", 0, System.currentTimeMillis(),
                                logOk -> firebaseHelper.sendAlert(deviceId, "UNKNOWN_CALL_BLOCKED",
                                        "🚫 অপরিচিত কল ব্লক করা হয়েছে: " + incomingNumber,
                                        alertOk -> safeFinish.run()));
                    });
                }
            }
        } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(stateStr)) {
            final Context appCtx = context.getApplicationContext();
            final PendingResult pendingResult = goAsync();
            final AtomicBoolean finished = new AtomicBoolean(false);
            Runnable safeFinish = () -> {
                if (finished.compareAndSet(false, true)) pendingResult.finish();
            };
            new Handler(Looper.getMainLooper()).postDelayed(safeFinish, 9000L);

            new Handler(Looper.getMainLooper()).postDelayed(() ->
                    syncLatestSystemCallLog(appCtx, safeFinish), 1500L);
        }
    }

    @SuppressLint("MissingPermission")
    private void syncLatestSystemCallLog(Context context, Runnable onDone) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
                != PackageManager.PERMISSION_GRANTED) {
            onDone.run();
            return;
        }

        PrefsHelper prefsHelper = new PrefsHelper(context);
        FirebaseHelper firebaseHelper = new FirebaseHelper(context);
        String deviceId = prefsHelper.getDeviceId();

        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    CallLog.Calls.CONTENT_URI,
                    new String[]{
                            CallLog.Calls.NUMBER,
                            CallLog.Calls.CACHED_NAME,
                            CallLog.Calls.TYPE,
                            CallLog.Calls.DURATION,
                            CallLog.Calls.DATE
                    },
                    null, null,
                    CallLog.Calls.DATE + " DESC"
            );

            if (cursor != null && cursor.moveToFirst()) {
                int numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER);
                int nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME);
                int typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE);
                int durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION);
                int dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE);

                String number = numIdx != -1 ? cursor.getString(numIdx) : "";
                String name = nameIdx != -1 ? cursor.getString(nameIdx) : "";
                int typeInt = typeIdx != -1 ? cursor.getInt(typeIdx) : CallLog.Calls.INCOMING_TYPE;
                long duration = durIdx != -1 ? cursor.getLong(durIdx) : 0L;
                long callDate = dateIdx != -1 ? cursor.getLong(dateIdx) : 0L;

                if (callDate > lastLoggedCallTimestamp && !TextUtils.isEmpty(number)) {
                    lastLoggedCallTimestamp = callDate;
                    final String contactName = TextUtils.isEmpty(name) ? getContactName(context, number) : name;

                    final String callType;
                    if (typeInt == CallLog.Calls.OUTGOING_TYPE) callType = "OUTGOING";
                    else if (typeInt == CallLog.Calls.MISSED_TYPE) callType = "MISSED";
                    else if (typeInt == CallLog.Calls.REJECTED_TYPE || typeInt == CallLog.Calls.BLOCKED_TYPE) callType = "BLOCKED";
                    else callType = "INCOMING";

                    final String today = AppInfoHelper.getTodayDateKey();
                    firebaseHelper.ensureSignedIn(ok -> {
                        if (ok) {
                            firebaseHelper.uploadCallLog(deviceId, today, number, contactName,
                                    callType, duration, callDate, done -> onDone.run());
                        } else {
                            onDone.run();
                        }
                    });
                    return;
                }
            }
            onDone.run();
        } catch (SecurityException ignored) {
            onDone.run();
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private boolean isNumberInContacts(Context context, String number) {
        Cursor cursor = null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            cursor = context.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            return cursor != null && cursor.moveToFirst();
        } catch (Exception ignored) {
            return false;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private String getContactName(Context context, String number) {
        Cursor cursor = null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            cursor = context.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME);
                return nameIndex != -1 ? cursor.getString(nameIndex) : number;
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return number;
    }

    @SuppressLint("MissingPermission")
    private void rejectOrSilenceCall(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                TelecomManager telecomManager = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
                if (telecomManager != null) {
                    telecomManager.endCall();
                    return;
                }
            }
        } catch (Exception ignored) {}
        try {
            AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (audioManager != null) {
                audioManager.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            }
        } catch (Exception ignored) {}
    }
}
