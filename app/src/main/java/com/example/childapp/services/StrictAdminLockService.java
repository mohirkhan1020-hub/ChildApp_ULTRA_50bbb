package com.example.childapp.services;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.example.childapp.utils.PrefsHelper;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

public class StrictAdminLockService extends Service {
    private WindowManager wm;
    private View lockView;
    private DatabaseReference lockRef;
    private ValueEventListener lockListener;
    private boolean lockedByAdmin = false;
    private String lockReason = "Locked by Admin. Waiting for Admin approval...";

    public static void startOrUpdate(Context ctx) {
        try {
            Intent i = new Intent(ctx.getApplicationContext(), StrictAdminLockService.class);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { ctx.getApplicationContext().startService(i); } }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        PrefsHelper prefs = new PrefsHelper(this);
        String devId = prefs.getDeviceId();
        if (!TextUtils.isEmpty(devId)) {
            lockRef = FirebaseDatabase.getInstance().getReference("devices").child(devId).child("adminLock");
            lockListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot s) {
                    boolean shouldLock = false;
                    String msg = "Locked by Admin. Unlock from Admin App.";
                    if (s.exists()) {
                        Object val = s.getValue();
                        if (val instanceof Boolean) {
                            shouldLock = (Boolean) val;
                        } else if (val instanceof java.util.Map) {
                            Object en = ((java.util.Map<?, ?>) val).get("locked");
                            Object m = ((java.util.Map<?, ?>) val).get("message");
                            if (en instanceof Boolean) shouldLock = (Boolean) en;
                            if (m != null && !TextUtils.isEmpty(String.valueOf(m))) msg = String.valueOf(m);
                        }
                    }
                    lockedByAdmin = shouldLock;
                    lockReason = msg;
                    if (lockedByAdmin) showLockOverlay();
                    else removeLockOverlay();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError e) {}
            };
            lockRef.addValueEventListener(lockListener);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (lockedByAdmin) showLockOverlay();
        return START_STICKY;
    }

    private void showLockOverlay() {
        if (lockView != null || wm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.parseColor("#0B0B0F"));
        box.setPadding(48, 48, 48, 48);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("🔒 DEVICE LOCKED BY ADMIN");
        tvTitle.setTextColor(Color.parseColor("#FF2E4C"));
        tvTitle.setTextSize(22f);
        tvTitle.setGravity(Gravity.CENTER);
        box.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(lockReason);
        tvSub.setTextColor(Color.WHITE);
        tvSub.setTextSize(15f);
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setPadding(0, 24, 0, 0);
        box.addView(tvSub);

        int typeFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                typeFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.CENTER;

        try {
            wm.addView(box, lp);
            lockView = box;
        } catch (Throwable ignored) {}
    }

    private void removeLockOverlay() {
        if (lockView != null && wm != null) {
            try {
                wm.removeView(lockView);
            } catch (Throwable ignored) {}
            lockView = null;
        }
    }

    @Override
    public void onDestroy() {
        if (lockRef != null && lockListener != null) {
            try { lockRef.removeEventListener(lockListener); } catch (Throwable ignored) {}
        }
        removeLockOverlay();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
