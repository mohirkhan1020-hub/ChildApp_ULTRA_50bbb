package com.example.childapp.workers;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.childapp.services.FirebaseCommandService;
import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PrefsHelper;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class TimeLimitWorker extends Worker {

    private static final String TAG = "TimeLimitWorker";
    private static final String WORK_NAME = "TimeLimitWorkerTask";

    public TimeLimitWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(@NonNull Context context) {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                TimeLimitWorker.class, 15, TimeUnit.MINUTES
        ).build();

        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
        );
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        PrefsHelper prefsHelper = new PrefsHelper(context);

        if (!prefsHelper.isDeviceLinked()) {
            return Result.success();
        }

        if (FirebaseCommandService.canStartFromBackground(context)) {
            FirebaseCommandService.startService(context);
        }

        long todayMin = AppInfoHelper.getTodayTotalUsageMinutes(context);
        prefsHelper.setTodayScreenTimeMin(todayMin);

        int limitMin = prefsHelper.getDailyLimitMin();
        if (limitMin > 0) {
            Set<String> studyApps = prefsHelper.getStudyApps();
            Map<String, Long> perApp = AppInfoHelper.getTodayAppUsageMinutes(context);
            long studyTotal = 0L;
            for (String studyPkg : studyApps) {
                Long u = perApp.get(studyPkg);
                if (u != null) studyTotal += u;
            }
            int studyBonusMin = (int) (studyTotal / 2L);
            int bonusMin = prefsHelper.getTodayBonusMin(AppInfoHelper.getTodayDateKey());
            int effectiveLimit = limitMin + studyBonusMin + bonusMin;

            boolean wasReached = prefsHelper.isDailyLimitReached();
            boolean isNowReached = todayMin >= effectiveLimit;
            prefsHelper.setDailyLimitReached(isNowReached);

            if (!wasReached && isNowReached) {
                FirebaseHelper firebaseHelper = new FirebaseHelper(context);
                CountDownLatch latch = new CountDownLatch(1);
                firebaseHelper.ensureSignedIn(ok -> {
                    if (ok) {
                        firebaseHelper.sendAlert(
                                prefsHelper.getDeviceId(),
                                "DAILY_LIMIT_REACHED",
                                "শিশুর আজকের স্ক্রিন টাইম লিমিট (" + effectiveLimit + " মিনিট) পূর্ণ হয়েছে।",
                                done -> latch.countDown()
                        );
                    } else {
                        latch.countDown();
                    }
                });
                try {
                    latch.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        } else {
            prefsHelper.setDailyLimitReached(false);
        }

        Log.d(TAG, "TimeLimit checked: " + todayMin + " min / limit: " + limitMin);
        return Result.success();
    }
}
