package com.example.childapp.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PrefsHelper {

    private static final String PREF_NAME = "child_guard_prefs";
    public static final String BYPASS_GLOBAL = "*";

    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_CHILD_EMAIL = "child_email";
    private static final String KEY_CHILD_NAME = "child_name";
    private static final String KEY_BLOCKED_APPS = "blocked_apps";
    private static final String KEY_DAILY_LIMIT_MIN = "daily_limit_min";
    private static final String KEY_DAILY_LIMIT_REACHED = "daily_limit_reached";
    private static final String KEY_TODAY_SCREEN_MIN = "today_screen_min";
    private static final String KEY_SLEEP_START = "sleep_start";
    private static final String KEY_SLEEP_END = "sleep_end";
    private static final String KEY_PARENT_PIN = "parent_pin";
    private static final String KEY_SERVICE_RUNNING = "service_running";
    private static final String KEY_LAST_SYNC_TIME = "last_sync_time";
    private static final String PREFIX_BYPASS = "bypass_expiry_";

    private static final String KEY_PER_APP_LIMITS = "per_app_limits_json";
    private static final String KEY_MULTI_SCHEDULES = "multi_schedules_json";
    private static final String KEY_STUDY_APPS = "study_apps_set";
    private static final String KEY_GUARD_SETTINGS = "guard_settings";
    private static final String KEY_GUARD_PLAYSTORE = "guard_playstore";
    private static final String KEY_AUTO_LOCK_NEW = "auto_lock_new_apps";
    private static final String KEY_BONUS_MIN = "bonus_minutes";
    private static final String KEY_BONUS_DATE = "bonus_date";
    private static final String KEY_WRONG_PIN_COUNT = "wrong_pin_count";

    private static final String KEY_BLOCK_ADULT_SITES = "block_adult_sites";
    private static final String KEY_BLOCKED_DOMAINS = "blocked_domains_set";
    private static final String KEY_BLOCKED_WEB_CATEGORIES = "blocked_web_categories_set";
    private static final String KEY_WEB_WHITELIST_MODE = "web_whitelist_mode";
    private static final String KEY_WEB_TIME_LIMIT_MIN = "web_time_limit_min";
    private static final String KEY_WEB_USED_DATE = "web_used_date";
    private static final String KEY_WEB_USED_SECONDS = "web_used_seconds";

    private static final String KEY_BLOCK_UNKNOWN_CALLS = "block_unknown_calls";
    private static final String KEY_REELS_QUOTA_MIN = "reels_quota_min";
    private static final String KEY_TODAY_REELS_MIN = "today_reels_min";
    private static final String KEY_REELS_DATE = "reels_used_date";
    private static final String KEY_REELS_SECONDS = "reels_used_seconds";
    private static final String KEY_PENDING_APPROVAL_APPS = "pending_approval_apps_set";
    private static final String KEY_SETUP_COMPLETE = "setup_complete";

    private static final String KEY_INSTANT_BLOCK = "instant_block_active";
    private static final String KEY_MONITOR_ALL_NOTIFS = "monitor_all_notifs";
    private static final String KEY_ALERT_KEYWORDS = "alert_keywords_set";
    private static final String KEY_LAST_CONTACT_ID = "last_alerted_contact_id";
    private static final String KEY_LAST_SMS_ID = "last_synced_sms_id";

    private final SharedPreferences prefs;

    public PrefsHelper(@NonNull Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public boolean isOnboardingDone() { return prefs.getBoolean(KEY_ONBOARDING_DONE, false); }
    public void setOnboardingDone(boolean done) { prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).commit(); }

    public boolean isSetupComplete() { return prefs.getBoolean(KEY_SETUP_COMPLETE, false); }
    public void setSetupComplete(boolean done) { prefs.edit().putBoolean(KEY_SETUP_COMPLETE, done).commit(); }

    public String getDeviceId() { return prefs.getString(KEY_DEVICE_ID, ""); }
    public void setDeviceId(String deviceId) {
        if (!TextUtils.isEmpty(deviceId)) {
            prefs.edit().putString(KEY_DEVICE_ID, deviceId).commit();
        }
    }
    public boolean isDeviceLinked() { return !TextUtils.isEmpty(getDeviceId()); }
    public String getChildEmail() { return prefs.getString(KEY_CHILD_EMAIL, ""); }
    public void setChildEmail(String e) { if (!TextUtils.isEmpty(e)) prefs.edit().putString(KEY_CHILD_EMAIL, e).commit(); }
    public String getChildName() { return prefs.getString(KEY_CHILD_NAME, "User"); }
    public void setChildName(String n) { if (!TextUtils.isEmpty(n)) prefs.edit().putString(KEY_CHILD_NAME, n).commit(); }

    @NonNull
    public Set<String> getBlockedApps() {
        Set<String> saved = prefs.getStringSet(KEY_BLOCKED_APPS, null);
        return saved != null ? new HashSet<>(saved) : new HashSet<>();
    }
    public void setBlockedApps(@NonNull Set<String> apps) {
        prefs.edit().putStringSet(KEY_BLOCKED_APPS, new HashSet<>(apps)).apply();
    }

    public int getDailyLimitMin() { return prefs.getInt(KEY_DAILY_LIMIT_MIN, 0); }
    public void setDailyLimitMin(int minutes) { prefs.edit().putInt(KEY_DAILY_LIMIT_MIN, minutes).apply(); }

    public boolean isDailyLimitReached() { return prefs.getBoolean(KEY_DAILY_LIMIT_REACHED, false); }
    public void setDailyLimitReached(boolean reached) { prefs.edit().putBoolean(KEY_DAILY_LIMIT_REACHED, reached).apply(); }

    public long getTodayScreenTimeMin() { return prefs.getLong(KEY_TODAY_SCREEN_MIN, 0L); }
    public void setTodayScreenTimeMin(long minutes) { prefs.edit().putLong(KEY_TODAY_SCREEN_MIN, minutes).apply(); }

    public String getSleepStart() { return prefs.getString(KEY_SLEEP_START, ""); }
    public void setSleepStart(String sleepStart) { prefs.edit().putString(KEY_SLEEP_START, sleepStart).apply(); }

    public String getSleepEnd() { return prefs.getString(KEY_SLEEP_END, ""); }
    public void setSleepEnd(String sleepEnd) { prefs.edit().putString(KEY_SLEEP_END, sleepEnd).apply(); }

    public String getParentPin() { return prefs.getString(KEY_PARENT_PIN, "1234"); }
    public void setParentPin(String pin) { prefs.edit().putString(KEY_PARENT_PIN, pin).apply(); }

    public void grantPinBypass(String packageOrGlobal, long durationMs) {
        String target = TextUtils.isEmpty(packageOrGlobal) ? BYPASS_GLOBAL : packageOrGlobal;
        long expiry = System.currentTimeMillis() + durationMs;
        prefs.edit().putLong(PREFIX_BYPASS + target, expiry).apply();
    }

    public boolean isPinBypassActive(String packageName) {
        long now = System.currentTimeMillis();
        if (now < prefs.getLong(PREFIX_BYPASS + BYPASS_GLOBAL, 0L)) {
            return true;
        }
        if (!TextUtils.isEmpty(packageName)) {
            return now < prefs.getLong(PREFIX_BYPASS + packageName, 0L);
        }
        return false;
    }

    public boolean isServiceRunning() { return prefs.getBoolean(KEY_SERVICE_RUNNING, false); }
    public void setServiceRunning(boolean running) { prefs.edit().putBoolean(KEY_SERVICE_RUNNING, running).apply(); }

    public long getLastSyncTime() { return prefs.getLong(KEY_LAST_SYNC_TIME, 0L); }
    public void setLastSyncTime(long timeMs) { prefs.edit().putLong(KEY_LAST_SYNC_TIME, timeMs).apply(); }

    public void setPerAppLimits(@NonNull Map<String, Integer> limits) {
        JSONObject obj = new JSONObject();
        try {
            for (Map.Entry<String, Integer> e : limits.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
        } catch (Exception ignored) {}
        prefs.edit().putString(KEY_PER_APP_LIMITS, obj.toString()).apply();
    }

    @NonNull
    public Map<String, Integer> getPerAppLimits() {
        Map<String, Integer> map = new HashMap<>();
        String json = prefs.getString(KEY_PER_APP_LIMITS, "{}");
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                map.put(k, obj.optInt(k, 0));
            }
        } catch (Exception ignored) {}
        return map;
    }

    public void setMultiSchedules(@NonNull List<String> schedules) {
        JSONArray arr = new JSONArray();
        for (String s : schedules) arr.put(s);
        prefs.edit().putString(KEY_MULTI_SCHEDULES, arr.toString()).apply();
    }

    @NonNull
    public List<String> getMultiSchedules() {
        List<String> list = new ArrayList<>();
        String json = prefs.getString(KEY_MULTI_SCHEDULES, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                list.add(arr.getString(i));
            }
        } catch (Exception ignored) {}
        return list;
    }

    @NonNull
    public Set<String> getStudyApps() {
        Set<String> saved = prefs.getStringSet(KEY_STUDY_APPS, null);
        return saved != null ? new HashSet<>(saved) : new HashSet<>();
    }
    public void setStudyApps(@NonNull Set<String> apps) {
        prefs.edit().putStringSet(KEY_STUDY_APPS, new HashSet<>(apps)).apply();
    }

    public boolean isGuardSettingsEnabled() { return prefs.getBoolean(KEY_GUARD_SETTINGS, false); }
    public void setGuardSettingsEnabled(boolean enabled) { prefs.edit().putBoolean(KEY_GUARD_SETTINGS, enabled).apply(); }

    public boolean isGuardPlayStoreEnabled() { return prefs.getBoolean(KEY_GUARD_PLAYSTORE, false); }
    public void setGuardPlayStoreEnabled(boolean enabled) { prefs.edit().putBoolean(KEY_GUARD_PLAYSTORE, enabled).apply(); }

    public boolean isAutoLockNewApps() { return prefs.getBoolean(KEY_AUTO_LOCK_NEW, false); }
    public void setAutoLockNewApps(boolean enabled) { prefs.edit().putBoolean(KEY_AUTO_LOCK_NEW, enabled).apply(); }

    public void setTodayBonusMin(String todayDate, int bonusMin) {
        prefs.edit().putString(KEY_BONUS_DATE, todayDate).putInt(KEY_BONUS_MIN, bonusMin).apply();
    }

    public int getTodayBonusMin(String todayDate) {
        if (!todayDate.equals(prefs.getString(KEY_BONUS_DATE, ""))) {
            return 0;
        }
        return prefs.getInt(KEY_BONUS_MIN, 0);
    }

    public void addApprovedBonusMin(String todayDate, int addMin) {
        int current = getTodayBonusMin(todayDate);
        setTodayBonusMin(todayDate, current + addMin);
    }

    public int incrementWrongPinCount() {
        int c = prefs.getInt(KEY_WRONG_PIN_COUNT, 0) + 1;
        prefs.edit().putInt(KEY_WRONG_PIN_COUNT, c).apply();
        return c;
    }

    public void resetWrongPinCount() {
        prefs.edit().putInt(KEY_WRONG_PIN_COUNT, 0).apply();
    }

    public boolean isBlockAdultSitesEnabled() {
        return prefs.getBoolean(KEY_BLOCK_ADULT_SITES, true);
    }
    public void setBlockAdultSitesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BLOCK_ADULT_SITES, enabled).apply();
    }

    @NonNull
    public Set<String> getBlockedDomains() {
        Set<String> set = prefs.getStringSet(KEY_BLOCKED_DOMAINS, null);
        return set != null ? new HashSet<>(set) : new HashSet<>();
    }
    public void setBlockedDomains(@NonNull Set<String> domains) {
        prefs.edit().putStringSet(KEY_BLOCKED_DOMAINS, new HashSet<>(domains)).apply();
    }

    @NonNull
    public Set<String> getBlockedWebCategories() {
        Set<String> set = prefs.getStringSet(KEY_BLOCKED_WEB_CATEGORIES, null);
        return set != null ? new HashSet<>(set) : new HashSet<>();
    }
    public void setBlockedWebCategories(@NonNull Set<String> categories) {
        prefs.edit().putStringSet(KEY_BLOCKED_WEB_CATEGORIES, new HashSet<>(categories)).apply();
    }

    public boolean isWebWhitelistMode() {
        return prefs.getBoolean(KEY_WEB_WHITELIST_MODE, false);
    }
    public void setWebWhitelistMode(boolean enabled) {
        prefs.edit().putBoolean(KEY_WEB_WHITELIST_MODE, enabled).apply();
    }

    public int getWebTimeLimitMin() {
        return prefs.getInt(KEY_WEB_TIME_LIMIT_MIN, 0);
    }
    public void setWebTimeLimitMin(int minutes) {
        prefs.edit().putInt(KEY_WEB_TIME_LIMIT_MIN, minutes).apply();
    }

    public long getTodayWebSeconds(String todayDate) {
        if (!todayDate.equals(prefs.getString(KEY_WEB_USED_DATE, ""))) {
            return 0L;
        }
        return prefs.getLong(KEY_WEB_USED_SECONDS, 0L);
    }

    public void addTodayWebSeconds(String todayDate, long addSec) {
        long current = getTodayWebSeconds(todayDate);
        prefs.edit()
                .putString(KEY_WEB_USED_DATE, todayDate)
                .putLong(KEY_WEB_USED_SECONDS, current + addSec)
                .apply();
    }

    public boolean isBlockUnknownCallsEnabled() {
        return prefs.getBoolean(KEY_BLOCK_UNKNOWN_CALLS, false);
    }
    public void setBlockUnknownCallsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BLOCK_UNKNOWN_CALLS, enabled).apply();
    }

    public int getReelsQuotaMin() {
        return prefs.getInt(KEY_REELS_QUOTA_MIN, 0);
    }
    public void setReelsQuotaMin(int minutes) {
        prefs.edit().putInt(KEY_REELS_QUOTA_MIN, minutes).apply();
    }

    public long getTodayReelsMin() {
        return prefs.getLong(KEY_TODAY_REELS_MIN, 0L);
    }
    public void setTodayReelsMin(long minutes) {
        prefs.edit().putLong(KEY_TODAY_REELS_MIN, minutes).apply();
    }

    public long getTodayReelsSeconds(String todayDate) {
        if (!todayDate.equals(prefs.getString(KEY_REELS_DATE, ""))) {
            return 0L;
        }
        return prefs.getLong(KEY_REELS_SECONDS, 0L);
    }

    public void addTodayReelsSeconds(String todayDate, long addSec) {
        long current = getTodayReelsSeconds(todayDate);
        long updated = current + addSec;
        prefs.edit()
                .putString(KEY_REELS_DATE, todayDate)
                .putLong(KEY_REELS_SECONDS, updated)
                .putLong(KEY_TODAY_REELS_MIN, updated / 60L)
                .apply();
    }

    @NonNull
    public Set<String> getPendingApprovalApps() {
        Set<String> set = prefs.getStringSet(KEY_PENDING_APPROVAL_APPS, null);
        return set != null ? new HashSet<>(set) : new HashSet<>();
    }
    public void addPendingApprovalApp(String packageName) {
        Set<String> set = getPendingApprovalApps();
        set.add(packageName);
        prefs.edit().putStringSet(KEY_PENDING_APPROVAL_APPS, set).apply();
    }
    public void removePendingApprovalApp(String packageName) {
        Set<String> set = getPendingApprovalApps();
        set.remove(packageName);
        prefs.edit().putStringSet(KEY_PENDING_APPROVAL_APPS, set).apply();
    }

    public boolean isInstantBlockEnabled() {
        return prefs.getBoolean(KEY_INSTANT_BLOCK, false);
    }
    public void setInstantBlockEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_INSTANT_BLOCK, enabled).commit();
    }

    public boolean isMonitorAllNotificationsEnabled() {
        return prefs.getBoolean(KEY_MONITOR_ALL_NOTIFS, true);
    }
    public void setMonitorAllNotificationsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_MONITOR_ALL_NOTIFS, enabled).apply();
    }

    @NonNull
    public Set<String> getAlertKeywords() {
        Set<String> set = prefs.getStringSet(KEY_ALERT_KEYWORDS, null);
        return set != null ? new HashSet<>(set) : new HashSet<>();
    }
    public void setAlertKeywords(@NonNull Set<String> keywords) {
        prefs.edit().putStringSet(KEY_ALERT_KEYWORDS, new HashSet<>(keywords)).apply();
    }

    public long getLastAlertedContactId() {
        return prefs.getLong(KEY_LAST_CONTACT_ID, -1L);
    }
    public void setLastAlertedContactId(long id) {
        prefs.edit().putLong(KEY_LAST_CONTACT_ID, id).apply();
    }

    public long getLastSyncedSmsId() {
        return prefs.getLong(KEY_LAST_SMS_ID, -1L);
    }
    public void setLastSyncedSmsId(long id) {
        prefs.edit().putLong(KEY_LAST_SMS_ID, id).apply();
    }
}
