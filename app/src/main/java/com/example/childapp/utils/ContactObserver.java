package com.example.childapp.utils;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.provider.ContactsContract;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

public class ContactObserver extends ContentObserver {

    private final Context context;
    private final PrefsHelper prefsHelper;
    private final FirebaseHelper firebaseHelper;
    private long lastCheckTime = 0L;

    public ContactObserver(Context context, Handler handler) {
        super(handler);
        this.context = context.getApplicationContext();
        this.prefsHelper = new PrefsHelper(this.context);
        this.firebaseHelper = new FirebaseHelper(this.context);
    }

    @Override
    public void onChange(boolean selfChange, Uri uri) {
        super.onChange(selfChange, uri);

        if (!prefsHelper.isDeviceLinked()) return;
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastCheckTime < 4000L) return;
        lastCheckTime = now;

        checkLatestAddedContact();
    }

    private void checkLatestAddedContact() {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                    },
                    null, null,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " DESC"
            );

            if (cursor != null && cursor.moveToFirst()) {
                int idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID);
                int nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                int numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);

                long contactId = idIdx != -1 ? cursor.getLong(idIdx) : -1L;
                if (contactId <= 0) return;

                long lastAlertedId = prefsHelper.getLastAlertedContactId();
                if (lastAlertedId < 0) {
                    // Seed current highest contact ID to prevent false alerts on sync
                    prefsHelper.setLastAlertedContactId(contactId);
                    return;
                }

                if (contactId <= lastAlertedId) {
                    return;
                }

                prefsHelper.setLastAlertedContactId(contactId);

                String name = nameIdx != -1 ? cursor.getString(nameIdx) : "Unknown";
                String number = numberIdx != -1 ? cursor.getString(numberIdx) : "";

                if (!TextUtils.isEmpty(number)) {
                    firebaseHelper.ensureSignedIn(ok -> {
                        if (ok) {
                            firebaseHelper.sendNewContactAlert(prefsHelper.getDeviceId(), name, number);
                        }
                    });
                }
            }
        } catch (SecurityException ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
    }
}
