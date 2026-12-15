package com.example.childapp.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.text.TextUtils;

import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

import java.util.Locale;

public class SmsReceiver extends BroadcastReceiver {

    public static volatile String lastBroadcastKey = "";
    public static volatile long lastBroadcastTime = 0L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }

        PrefsHelper prefsHelper = new PrefsHelper(context);
        if (!prefsHelper.isDeviceLinked()) return;

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;

        String sender = "";
        StringBuilder fullBody = new StringBuilder();
        long timestamp = System.currentTimeMillis();

        for (SmsMessage msg : messages) {
            if (msg == null) continue;
            if (TextUtils.isEmpty(sender)) {
                sender = msg.getDisplayOriginatingAddress();
            }
            if (msg.getDisplayMessageBody() != null) {
                fullBody.append(msg.getDisplayMessageBody());
            }
            if (msg.getTimestampMillis() > 0) {
                timestamp = msg.getTimestampMillis();
            }
        }

        String body = fullBody.toString().trim();
        if (TextUtils.isEmpty(sender) || TextUtils.isEmpty(body)) return;

        lastBroadcastKey = sender + "|" + body;
        lastBroadcastTime = System.currentTimeMillis();

        String contactName = resolveContactName(context, sender);
        String deviceId = prefsHelper.getDeviceId();
        String today = AppInfoHelper.getTodayDateKey();
        final long finalTime = timestamp;
        final String finalSender = sender;

        final PendingResult pendingResult = goAsync();
        FirebaseHelper firebaseHelper = new FirebaseHelper(context);
        firebaseHelper.ensureSignedIn(ok -> {
            if (!ok) {
                pendingResult.finish();
                return;
            }

            checkThreatKeywords(prefsHelper, firebaseHelper, deviceId, today, contactName, body, finalTime);
            firebaseHelper.uploadSmsLog(deviceId, today, finalSender, contactName, body, "INCOMING", finalTime,
                    success -> pendingResult.finish());
        });
    }

    private void checkThreatKeywords(PrefsHelper prefs, FirebaseHelper fh, String deviceId,
                                     String today, String partner, String body, long time) {
        String lower = body.toLowerCase(Locale.ROOT);
        for (String kw : prefs.getAlertKeywords()) {
            if (!TextUtils.isEmpty(kw) && lower.contains(kw.toLowerCase(Locale.ROOT))) {
                fh.uploadSocialAlert(deviceId, today, "SMS", partner, body, kw, "INCOMING_SMS", time);
                return;
            }
        }
        String[] defaults = {"suicide", "kill", "drugs", "porn", "xxx", "nude", "মরে যাব", "আত্মহত্যা"};
        for (String kw : defaults) {
            if (lower.contains(kw)) {
                fh.uploadSocialAlert(deviceId, today, "SMS", partner, body, kw, "INCOMING_SMS", time);
                return;
            }
        }
    }

    private String resolveContactName(Context context, String number) {
        Cursor cursor = null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            cursor = context.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME);
                if (idx != -1) {
                    String name = cursor.getString(idx);
                    if (!TextUtils.isEmpty(name)) return name;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return number;
    }
}
