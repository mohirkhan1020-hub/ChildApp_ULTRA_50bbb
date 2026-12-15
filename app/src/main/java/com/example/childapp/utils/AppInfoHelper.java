package com.example.childapp.utils;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AppInfoHelper {

    public static final Set<String> BROWSER_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.chrome",
            "com.chrome.beta",
            "com.sec.android.app.sbrowser",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.brave.browser",
            "com.duckduckgo.mobile.android",
            "com.UCMobile.intl",
            "com.kiwibrowser.browser"
    ));

    public static boolean isBrowserPackage(String pkg) {
        if (TextUtils.isEmpty(pkg)) return false;
        return BROWSER_PACKAGES.contains(pkg) || pkg.contains("browser") || pkg.contains("chrome");
    }

    public static String getDeviceName() {
        String manufacturer = Build.MANUFACTURER != null ? Build.MANUFACTURER : "";
        String model = Build.MODEL != null ? Build.MODEL : "Android Device";
        if (model.toLowerCase(Locale.US).startsWith(manufacturer.toLowerCase(Locale.US))) {
            return capitalize(model);
        }
        return capitalize(manufacturer) + " " + model;
    }

    private static String capitalize(String s) {
        if (TextUtils.isEmpty(s)) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static String getAppName(@NonNull Context context, @NonNull String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            return label != null ? label.toString() : packageName;
        } catch (Exception e) {
            return packageName;
        }
    }

    @NonNull
    public static Map<String, String> getInstalledApps(@NonNull Context context) {
        Map<String, String> appMap = new HashMap<>();
        try {
            PackageManager pm = context.getPackageManager();
            Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

            List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
            for (ResolveInfo info : resolveInfos) {
                if (info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (TextUtils.isEmpty(pkg) || pkg.equals(context.getPackageName())) continue;

                CharSequence label = info.loadLabel(pm);
                appMap.put(pkg, label != null ? label.toString() : pkg);
            }
        } catch (Exception ignored) {}
        return appMap;
    }

    @NonNull
    public static Map<String, Long> getTodayAppUsageMinutes(@NonNull Context context) {
        Map<String, Long> rawMsMap = getTodayRawUsageMs(context);
        Map<String, Long> minutesMap = new HashMap<>();
        for (Map.Entry<String, Long> entry : rawMsMap.entrySet()) {
            long mins = entry.getValue() / 60_000L;
            if (mins > 0) {
                minutesMap.put(entry.getKey(), mins);
            }
        }
        return minutesMap;
    }

    public static long getTodayTotalUsageMinutes(@NonNull Context context) {
        Map<String, Long> rawMsMap = getTodayRawUsageMs(context);
        long totalMs = 0L;
        for (long ms : rawMsMap.values()) {
            totalMs += ms;
        }
        return totalMs / 60_000L;
    }

    public static long getTodayBrowserUsageMinutes(@NonNull Context context) {
        Map<String, Long> rawMsMap = getTodayRawUsageMs(context);
        long totalMs = 0L;
        for (Map.Entry<String, Long> entry : rawMsMap.entrySet()) {
            if (isBrowserPackage(entry.getKey())) {
                totalMs += entry.getValue();
            }
        }
        return totalMs / 60_000L;
    }

    @NonNull
    private static Map<String, Long> getTodayRawUsageMs(@NonNull Context context) {
        Map<String, Long> usageMs = new HashMap<>();
        if (!PermissionHelper.hasUsageStatsPermission(context)) {
            return usageMs;
        }

        try {
            UsageStatsManager usm = (UsageStatsManager)
                    context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return usageMs;

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long startTime = cal.getTimeInMillis();
            long endTime = System.currentTimeMillis();

            UsageEvents events = usm.queryEvents(startTime, endTime);
            if (events == null) return usageMs;

            Map<String, Long> foregroundStart = new HashMap<>();
            Set<String> seenAnyEvent = new HashSet<>();
            UsageEvents.Event event = new UsageEvents.Event();

            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                String pkg = event.getPackageName();
                if (TextUtils.isEmpty(pkg)
                        || pkg.equals(context.getPackageName())
                        || pkg.equals("com.android.systemui")) {
                    continue;
                }

                int type = event.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                    foregroundStart.put(pkg, event.getTimeStamp());
                    seenAnyEvent.add(pkg);
                } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                        || type == UsageEvents.Event.ACTIVITY_STOPPED) {
                    Long start = foregroundStart.remove(pkg);
                    if (start != null && event.getTimeStamp() > start) {
                        long prev = usageMs.containsKey(pkg) ? usageMs.get(pkg) : 0L;
                        usageMs.put(pkg, prev + (event.getTimeStamp() - start));
                    } else if (start == null && !seenAnyEvent.contains(pkg) && event.getTimeStamp() > startTime) {
                        // App was opened before midnight and paused after midnight
                        long prev = usageMs.containsKey(pkg) ? usageMs.get(pkg) : 0L;
                        usageMs.put(pkg, prev + (event.getTimeStamp() - startTime));
                    }
                    seenAnyEvent.add(pkg);
                }
            }

            for (Map.Entry<String, Long> entry : foregroundStart.entrySet()) {
                if (endTime > entry.getValue()) {
                    String pkg = entry.getKey();
                    long prev = usageMs.containsKey(pkg) ? usageMs.get(pkg) : 0L;
                    usageMs.put(pkg, prev + (endTime - entry.getValue()));
                }
            }
        } catch (Exception ignored) {}

        return usageMs;
    }

    public static String getTodayDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }
}
