package com.example.childapp.activities;

import android.animation.ObjectAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.example.childapp.R;
import com.example.childapp.services.AppBlockService;
import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;
import com.google.android.material.button.MaterialButton;

public class BlockScreenActivity extends AppCompatActivity {

    private PrefsHelper prefsHelper;
    private FirebaseHelper firebaseHelper;
    private String blockedPackage = "";
    private String blockReason = "";

    private final StringBuilder enteredPin = new StringBuilder();
    private final View[] pinDots = new View[4];
    private TextView tvPinError;
    private LinearLayout pinDotsContainer;
    private MaterialButton btnRequestTime;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_block_screen);

        prefsHelper = new PrefsHelper(this);
        firebaseHelper = new FirebaseHelper(this);

        if (getIntent() != null) {
            String pkg = getIntent().getStringExtra(AppBlockService.EXTRA_BLOCKED_PACKAGE);
            String reason = getIntent().getStringExtra(AppBlockService.EXTRA_BLOCK_REASON);
            blockedPackage = pkg != null ? pkg : "";
            blockReason = reason != null ? reason : "";
        }

        TextView tvTitle = findViewById(R.id.tvBlockTitle);
        TextView tvSubtitle = findViewById(R.id.tvBlockSubtitle);
        tvPinError = findViewById(R.id.tvPinError);
        pinDotsContainer = findViewById(R.id.pinDotsContainer);
        btnRequestTime = findViewById(R.id.btnRequestTime);

        pinDots[0] = findViewById(R.id.dot1);
        pinDots[1] = findViewById(R.id.dot2);
        pinDots[2] = findViewById(R.id.dot3);
        pinDots[3] = findViewById(R.id.dot4);

        String appName = (!TextUtils.isEmpty(blockedPackage) && !"device".equals(blockedPackage))
                ? AppInfoHelper.getAppName(this, blockedPackage) : "Device";

        if (AppBlockService.REASON_INSTANT_BLOCK.equals(blockReason)) {
            tvTitle.setText("ফোন সাময়িকভাবে লক করা হয়েছে 🔒");
            tvSubtitle.setText("প্যারেন্ট ইনস্ট্যান্ট ব্লক চালু করেছেন। আনলক করতে PIN দিন অথবা প্যারেন্টকে অনুরোধ করুন।");
        } else if (AppBlockService.REASON_WEB_TIME_LIMIT.equals(blockReason)) {
            tvTitle.setText("ব্রাউজার সময়সীমা শেষ 🌐");
            tvSubtitle.setText("আজকের ওয়েব ব্রাউজিং লিমিট পূর্ণ হয়েছে।");
        } else if (AppBlockService.REASON_SLEEP_SCHEDULE.equals(blockReason)) {
            tvTitle.setText(R.string.block_title_sleep);
            tvSubtitle.setText(R.string.block_desc_sleep);
        } else if (AppBlockService.REASON_DAILY_LIMIT.equals(blockReason)) {
            tvTitle.setText(R.string.block_title_limit);
            tvSubtitle.setText(R.string.block_desc_limit);
        } else if (AppBlockService.REASON_APP_TIME_LIMIT.equals(blockReason)) {
            tvTitle.setText(R.string.block_title_app_limit);
            tvSubtitle.setText(getString(R.string.block_desc_app_limit, appName));
        } else if (AppBlockService.REASON_TAMPER_GUARD.equals(blockReason)) {
            tvTitle.setText(R.string.block_title_tamper);
            tvSubtitle.setText(R.string.block_desc_tamper);
            btnRequestTime.setVisibility(View.GONE);
        } else if (AppBlockService.REASON_APP_APPROVAL_PENDING.equals(blockReason)) {
            tvTitle.setText("অ্যাপটি অনুমোদনের অপেক্ষায় ⏳");
            tvSubtitle.setText("প্যারেন্ট এই অ্যাপটি অনুমোদন দিলে তবেই ব্যবহার করা যাবে।");
            btnRequestTime.setVisibility(View.GONE);
        } else if (AppBlockService.REASON_REELS_QUOTA_EXCEEDED.equals(blockReason)) {
            tvTitle.setText("রিলস/শর্টস ভিডিও নিষিদ্ধ 🎬");
            tvSubtitle.setText("শর্ট ভিডিও দেখার লিমিট শেষ। Back চেপে সাধারণ ভিডিও দেখুন।");
            btnRequestTime.setVisibility(View.GONE);
        } else if (AppBlockService.REASON_WEB_BLOCKED.equals(blockReason)) {
            tvTitle.setText("ওয়েবসাইট ব্লক করা হয়েছে 🛡️");
            tvSubtitle.setText("নিরাপত্তাজনিত কারণে এই ওয়েবসাইটে প্রবেশ নিষেধ।");
            btnRequestTime.setVisibility(View.GONE);
        } else {
            tvTitle.setText(R.string.block_title_app);
            tvSubtitle.setText(TextUtils.isEmpty(appName)
                    ? getString(R.string.block_desc_app_generic)
                    : getString(R.string.block_desc_app_named, appName));
        }

        btnRequestTime.setOnClickListener(v -> {
            btnRequestTime.setEnabled(false);
            firebaseHelper.sendTimeRequest(prefsHelper.getDeviceId(), blockedPackage, appName, blockReason);
            Toast.makeText(this, R.string.msg_request_sent, Toast.LENGTH_SHORT).show();
        });

        setupPinPad();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                goToHomeAndFinish();
            }
        });
    }

    private void goToHomeAndFinish() {
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(homeIntent);
        finish();
    }

    private void setupPinPad() {
        int[] keyIds = {
                R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9
        };

        for (int i = 0; i < keyIds.length; i++) {
            final String digit = String.valueOf(i);
            MaterialButton btn = findViewById(keyIds[i]);
            if (btn != null) {
                btn.setOnClickListener(v -> {
                    if (enteredPin.length() >= 4) return;
                    tvPinError.setVisibility(View.INVISIBLE);
                    enteredPin.append(digit);
                    refreshDots();

                    if (enteredPin.length() == 4) {
                        verifyPin();
                    }
                });
            }
        }

        MaterialButton btnBackspace = findViewById(R.id.btnKeyBackspace);
        if (btnBackspace != null) {
            btnBackspace.setOnClickListener(v -> {
                if (enteredPin.length() > 0) {
                    enteredPin.deleteCharAt(enteredPin.length() - 1);
                    refreshDots();
                }
            });
        }
    }

    private void refreshDots() {
        int len = enteredPin.length();
        for (int i = 0; i < 4; i++) {
            if (pinDots[i] != null) {
                pinDots[i].setBackgroundResource(
                        i < len ? R.drawable.bg_pin_dot_filled : R.drawable.bg_pin_dot_empty);
            }
        }
    }

    private void verifyPin() {
        if (enteredPin.toString().equals(prefsHelper.getParentPin())) {
            prefsHelper.resetWrongPinCount();
            String target = (AppBlockService.REASON_APP_BLOCKED.equals(blockReason)
                    || AppBlockService.REASON_APP_TIME_LIMIT.equals(blockReason)
                    || AppBlockService.REASON_WEB_TIME_LIMIT.equals(blockReason))
                    ? blockedPackage : PrefsHelper.BYPASS_GLOBAL;
            prefsHelper.grantPinBypass(target, 5 * 60_000L);
            Toast.makeText(this, R.string.msg_pin_bypass_granted, Toast.LENGTH_SHORT).show();
            finish();
        } else {
            int wrongCount = prefsHelper.incrementWrongPinCount();
            if (wrongCount >= 3 && prefsHelper.isDeviceLinked()) {
                prefsHelper.resetWrongPinCount();
                firebaseHelper.logTamperAudit(prefsHelper.getDeviceId(),
                        "TAMPER_WRONG_PIN", "শিশুর ফোনে পরপর ৩ বার ভুল PIN দেওয়া হয়েছে!");
            }
            tvPinError.setVisibility(View.VISIBLE);
            ObjectAnimator.ofFloat(pinDotsContainer, "translationX",
                            0f, 25f, -25f, 25f, -25f, 15f, -15f, 6f, -6f, 0f)
                    .setDuration(450).start();
            mainHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    enteredPin.setLength(0);
                    refreshDots();
                }
            }, 350);
        }
    }
}
