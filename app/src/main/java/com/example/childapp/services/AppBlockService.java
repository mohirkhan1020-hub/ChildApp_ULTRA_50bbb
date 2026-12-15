package com.example.childapp.services;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.ObjectAnimator;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.example.childapp.R;
import com.example.childapp.activities.BlockScreenActivity;
import com.example.childapp.activities.LinkDeviceActivity;
import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.MediaWatcherHelper;
import com.example.childapp.utils.PermissionHelper;
import com.example.childapp.utils.PrefsHelper;
import com.google.android.material.button.MaterialButton;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.io.ByteArrayOutputStream;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AppBlockService extends AccessibilityService {

    private static final String TAG = "AppBlockService";

    public static final String EXTRA_BLOCKED_PACKAGE = "extra_blocked_package";
    public static final String EXTRA_BLOCK_REASON = "extra_block_reason";

    public static final String REASON_APP_BLOCKED = "APP_BLOCKED";
    public static final String REASON_SLEEP_SCHEDULE = "SLEEP_SCHEDULE";
    public static final String REASON_DAILY_LIMIT = "DAILY_LIMIT";
    public static final String REASON_APP_TIME_LIMIT = "APP_TIME_LIMIT";
    public static final String REASON_TAMPER_GUARD = "TAMPER_GUARD";
    public static final String REASON_WEB_BLOCKED = "WEB_BLOCKED";
    public static final String REASON_WEB_TIME_LIMIT = "WEB_TIME_LIMIT";
    public static final String REASON_INSTANT_BLOCK = "INSTANT_BLOCK";
    public static final String REASON_APP_APPROVAL_PENDING = "APP_APPROVAL_PENDING";
    public static final String REASON_REELS_QUOTA_EXCEEDED = "REELS_QUOTA_EXCEEDED";

    private static final long BLOCK_COOLDOWN_MS = 1200L;
    private static final long USAGE_CHECK_INTERVAL_MS = 30_000L;

    private static final List<String> DEFAULT_SOCIAL_KEYWORDS = Arrays.asList(
            "suicide", "kill myself", "want to die", "self harm", "cut myself",
            "send nudes", "nude", "porn", "xxx", "sex video", "drug", "weed",
            "cocaine", "meth", "bully", "kill you", "hate you", "die",
            "আত্মহত্যা", "মরে যাব", "বাঁচতে চাই না", "গালি", "নেশা", "মাদক"
    );

    private static volatile boolean mediaProjectionStreaming = false;
    private static volatile AppBlockService activeInstance = null;

    public static void setMediaProjectionStreaming(boolean active) {
        mediaProjectionStreaming = active;
    }

    public static AppBlockService getInstance() {
        return activeInstance;
    }

    private PrefsHelper prefsHelper;
    private FirebaseHelper firebaseHelper;
    private MediaWatcherHelper mediaWatcherHelper;
    private WindowManager windowManager;
    private PowerManager powerManager;

    private ValueEventListener settingsListener;
    private ValueEventListener requestListener;
    private ValueEventListener approvalsListener;
    private ValueEventListener commandsListener;
    private DatabaseReference approvalsRef;
    private BroadcastReceiver linkReceiver;
    private boolean listenersAttached = false;

    private final Set<String> blockedAppsCache = new HashSet<>();
    private final Set<String> studyAppsCache = new HashSet<>();
    private final Map<String, Integer> perAppLimitsCache = new HashMap<>();
    private final List<String> multiSchedulesCache = new ArrayList<>();
    private final Map<String, Long> appUsageCache = new HashMap<>();
    private final Set<String> essentialWhitelist = new HashSet<>();

    private final Set<String> blockedDomainsCache = new HashSet<>();
    private final Set<String> allowedDomainsCache = new HashSet<>();
    private final Set<String> blockedCategoriesCache = new HashSet<>();
    private final Set<String> alertKeywordsCache = new HashSet<>();
    private boolean blockAdultSites = true;
    private boolean webWhitelistMode = false;

    private String lastCapturedTypedText = "";
    private String activeChatPartner = "";
    private String seededChatPartner = "";
    private long lastTypedTime = 0L;
    private String lastSentMessageText = "";
    private long lastOutgoingSentTime = 0L;
    private long lastWaScreenScanTime = 0L;

    private String lastBlockedUrl = "";
    private long lastBlockedUrlTime = 0L;
    private String lastLoggedWebUrl = "";
    private long lastWebLogTime = 0L;

    private String lastLoggedYtTitle = "";
    private String lastLoggedYtSearch = "";
    private long lastYtLogTime = 0L;
    private long lastShortsActionTime = 0L;
    private long lastReelsCheckEventTime = 0L;
    private long lastSocialScanTime = 0L;
    private String currentForegroundPkg = "";

    private String lastBlockedPackage = "";
    private long lastBlockLaunchTime = 0L;
    private long lastUsageCheckTime = 0L;
    private long lastTamperAlertTime = 0L;
    private int dynamicStudyBonusMin = 0;

    private volatile boolean accessibilityScreenMirror = false;
    private long lastScreenshotTime = 0L;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private final Set<String> seenOnScreenMessages = Collections.newSetFromMap(
            new LinkedHashMap<String, Boolean>(160, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > 150;
                }
            });

    private final Map<String, Long> recentSocialAlerts = new LinkedHashMap<String, Long>(30, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 25;
        }
    };

    private View overlayView = null;
    private String currentOverlayKey = "";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Runnable mediaWatcherRunnable = new Runnable() {
        @Override
        public void run() {
            if (mediaWatcherHelper != null && prefsHelper != null && prefsHelper.isDeviceLinked()) {
                mediaWatcherHelper.scanRecentWhatsAppMedia();
            }
            mainHandler.postDelayed(this, 15_000L);
        }
    };

    private final Runnable liveTickerRunnable = new Runnable() {
        @Override
        public void run() {
            boolean screenOn = powerManager == null || powerManager.isInteractive();
            if (screenOn && prefsHelper != null && prefsHelper.isDeviceLinked()) {
                String today = AppInfoHelper.getTodayDateKey();

                if (isReelsOrShortsApp(currentForegroundPkg)) {
                    checkShortsAndReelsLive(true);
                }

                if (AppInfoHelper.isBrowserPackage(currentForegroundPkg)
                        && !prefsHelper.isPinBypassActive(currentForegroundPkg)) {
                    prefsHelper.addTodayWebSeconds(today, 2L);
                    int webLimitMin = prefsHelper.getWebTimeLimitMin();
                    if (webLimitMin > 0 && (prefsHelper.getTodayWebSeconds(today) / 60L) >= webLimitMin) {
                        blockAppNow(currentForegroundPkg, REASON_WEB_TIME_LIMIT);
                    }
                }

                if (accessibilityScreenMirror && !mediaProjectionStreaming) {
                    captureAccessibilityScreenFrame();
                }
            }
            mainHandler.postDelayed(this, 2000L);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        activeInstance = this;
        prefsHelper = new PrefsHelper(this);
        firebaseHelper = new FirebaseHelper(this);
        mediaWatcherHelper = new MediaWatcherHelper(this);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        initEssentialWhitelist();
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        | AccessibilityEvent.TYPE_WINDOWS_CHANGED
                        | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                        | AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                        | AccessibilityEvent.TYPE_VIEW_CLICKED
                        | AccessibilityEvent.TYPE_VIEW_SCROLLED;
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
                info.flags = AccessibilityServiceInfo.DEFAULT
                        | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                        | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
                info.notificationTimeout = 100;
                setServiceInfo(info);
            }
        } catch (Exception e) {
            Log.e(TAG, "setServiceInfo failed: " + e.getMessage());
        }

        prefsHelper.setServiceRunning(true);
        loadCachesFromPrefs();
        FirebaseCommandService.startService(this);
        com.example.childapp.receivers.HeartbeatReceiver.scheduleNext(this);

        if (linkReceiver == null) {
            linkReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    firebaseHelper.ensureSignedIn(ok -> {
                        if (ok) {
                            attachAllListeners(true);
                        }
                    });
                }
            };
            ContextCompat.registerReceiver(this, linkReceiver,
                    new IntentFilter(LinkDeviceActivity.ACTION_DEVICE_LINKED),
                    ContextCompat.RECEIVER_NOT_EXPORTED);
        }

        mainHandler.removeCallbacks(mediaWatcherRunnable);
        mainHandler.postDelayed(mediaWatcherRunnable, 10_000L);

        mainHandler.removeCallbacks(liveTickerRunnable);
        mainHandler.postDelayed(liveTickerRunnable, 2000L);

        firebaseHelper.ensureSignedIn(ok -> {
            if (ok) {
                attachAllListeners(false);
            }
        });
    }

    private void attachAllListeners(boolean forceReattach) {
        if (!prefsHelper.isDeviceLinked()) return;
        if (listenersAttached && !forceReattach) return;
        listenersAttached = true;
        attachSettingsListener();
        attachRequestListener();
        attachAppApprovalListener();
        attachCommandsListener();
        com.example.childapp.utils.Ultra50MobileController.init(this, prefsHelper.getDeviceId());
    }

    private void loadCachesFromPrefs() {
        blockedAppsCache.clear();
        blockedAppsCache.addAll(prefsHelper.getBlockedApps());
        studyAppsCache.clear();
        studyAppsCache.addAll(prefsHelper.getStudyApps());
        perAppLimitsCache.clear();
        perAppLimitsCache.putAll(prefsHelper.getPerAppLimits());
        multiSchedulesCache.clear();
        multiSchedulesCache.addAll(prefsHelper.getMultiSchedules());
        blockAdultSites = prefsHelper.isBlockAdultSitesEnabled();
        webWhitelistMode = prefsHelper.isWebWhitelistMode();
        blockedDomainsCache.clear();
        blockedDomainsCache.addAll(prefsHelper.getBlockedDomains());
        blockedCategoriesCache.clear();
        blockedCategoriesCache.addAll(prefsHelper.getBlockedWebCategories());
        alertKeywordsCache.clear();
        alertKeywordsCache.addAll(prefsHelper.getAlertKeywords());
    }

    private void initEssentialWhitelist() {
        essentialWhitelist.add(getPackageName());
        essentialWhitelist.add("com.android.systemui");
        essentialWhitelist.add("com.android.dialer");
        essentialWhitelist.add("com.google.android.dialer");
        essentialWhitelist.add("com.samsung.android.dialer");
        essentialWhitelist.add("com.samsung.android.incallui");
        essentialWhitelist.add("com.android.server.telecom");
        essentialWhitelist.add("com.android.phone");
        essentialWhitelist.add("com.google.android.inputmethod.latin");
        essentialWhitelist.add("com.samsung.android.honeyboard");
        essentialWhitelist.add("com.android.permissioncontroller");
        essentialWhitelist.add("com.google.android.permissioncontroller");
        essentialWhitelist.add("com.samsung.android.permissioncontroller");
    }

    private void attachCommandsListener() {
        if (!prefsHelper.isDeviceLinked()) return;
        String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        if (commandsListener != null) {
            firebaseHelper.removeCommandsListener(deviceId, commandsListener);
        }

        commandsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                boolean instant = Boolean.TRUE.equals(snapshot.child("instantBlock").getValue(Boolean.class));
                boolean prevInstant = prefsHelper.isInstantBlockEnabled();
                prefsHelper.setInstantBlockEnabled(instant);
                if (instant && !prevInstant) {
                    firebaseHelper.uploadEvent(deviceId, AppInfoHelper.getTodayDateKey(),
                            "INSTANT_BLOCK", "Instant Block Enabled", "Parent froze device remotely");
                    if (!isEssentialPackage(currentForegroundPkg)) {
                        blockAppNow(TextUtils.isEmpty(currentForegroundPkg) ? "device" : currentForegroundPkg,
                                REASON_INSTANT_BLOCK);
                    } else {
                        mainHandler.post(() -> showBlockOverlay("device", REASON_INSTANT_BLOCK));
                    }
                } else if (!instant && prevInstant) {
                    mainHandler.post(() -> {
                        if (overlayView != null && currentOverlayKey.endsWith("|" + REASON_INSTANT_BLOCK)) {
                            removeBlockOverlay();
                        }
                    });
                }

                DataSnapshot mirrorSnap = snapshot.child("screenMirror");
                boolean mirrorActive = false;
                String mirrorMode = "AUTO";
                if (mirrorSnap.getValue() instanceof Boolean) {
                    mirrorActive = Boolean.TRUE.equals(mirrorSnap.getValue(Boolean.class));
                } else if (mirrorSnap.exists()) {
                    mirrorActive = Boolean.TRUE.equals(mirrorSnap.child("active").getValue(Boolean.class));
                    String m = mirrorSnap.child("mode").getValue(String.class);
                    if (!TextUtils.isEmpty(m)) mirrorMode = m;
                }

                boolean shouldUseAccessibility = mirrorActive && !"PROJECTION".equalsIgnoreCase(mirrorMode);
                accessibilityScreenMirror = shouldUseAccessibility;

                if (shouldUseAccessibility && !mediaProjectionStreaming) {
                    captureAccessibilityScreenFrame();
                } else if (!mirrorActive && !mediaProjectionStreaming) {
                    firebaseHelper.updateStreamStatus(deviceId, "screen", "STOPPED", "Idle");
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        firebaseHelper.listenToCommands(deviceId, commandsListener);
    }

    private void attachSettingsListener() {
        if (!prefsHelper.isDeviceLinked()) return;
        String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        if (settingsListener != null) {
            firebaseHelper.removeSettingsListener(deviceId, settingsListener);
        }

        settingsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Set<String> newBlocked = parsePackageSet(snapshot.child("blockedApps"));
                blockedAppsCache.clear();
                blockedAppsCache.addAll(newBlocked);
                prefsHelper.setBlockedApps(newBlocked);

                Set<String> newStudy = parsePackageSet(snapshot.child("studyApps"));
                studyAppsCache.clear();
                studyAppsCache.addAll(newStudy);
                prefsHelper.setStudyApps(newStudy);

                Map<String, Integer> newLimits = new HashMap<>();
                for (DataSnapshot c : snapshot.child("perAppLimits").getChildren()) {
                    if (c.getKey() != null && c.getValue() instanceof Number) {
                        int min = ((Number) c.getValue()).intValue();
                        if (min > 0) newLimits.put(FirebaseHelper.unsanitizePackageKey(c.getKey()), min);
                    }
                }
                perAppLimitsCache.clear();
                perAppLimitsCache.putAll(newLimits);
                prefsHelper.setPerAppLimits(newLimits);

                List<String> newSchedules = new ArrayList<>();
                for (DataSnapshot c : snapshot.child("schedules").getChildren()) {
                    Object start = c.child("start").getValue();
                    Object end = c.child("end").getValue();
                    Object days = c.child("days").getValue();
                    if (start != null && end != null) {
                        newSchedules.add(start.toString() + "|" + end.toString() + "|" + (days != null ? days.toString() : "ALL"));
                    }
                }
                multiSchedulesCache.clear();
                multiSchedulesCache.addAll(newSchedules);
                prefsHelper.setMultiSchedules(newSchedules);

                DataSnapshot tamperSnap = snapshot.child("antiTamper");
                if (tamperSnap.exists()) {
                    Boolean gs = tamperSnap.child("guardSettings").getValue(Boolean.class);
                    Boolean gp = tamperSnap.child("guardPlayStore").getValue(Boolean.class);
                    Boolean al = tamperSnap.child("autoLockNewApps").getValue(Boolean.class);
                    if (gs != null) prefsHelper.setGuardSettingsEnabled(gs);
                    if (gp != null) prefsHelper.setGuardPlayStoreEnabled(gp);
                    if (al != null) prefsHelper.setAutoLockNewApps(al);
                }

                DataSnapshot webSnap = snapshot.child("webSafety");
                if (webSnap.exists()) {
                    Boolean adult = webSnap.child("blockAdultSites").getValue(Boolean.class);
                    blockAdultSites = (adult == null) || adult;
                    prefsHelper.setBlockAdultSitesEnabled(blockAdultSites);

                    Boolean wl = webSnap.child("whitelistMode").getValue(Boolean.class);
                    webWhitelistMode = Boolean.TRUE.equals(wl);
                    prefsHelper.setWebWhitelistMode(webWhitelistMode);

                    Set<String> domains = new HashSet<>();
                    for (DataSnapshot d : webSnap.child("blockedDomains").getChildren()) {
                        Object val = d.getValue();
                        if (val instanceof String) domains.add(((String) val).trim().toLowerCase(Locale.ROOT));
                    }
                    blockedDomainsCache.clear();
                    blockedDomainsCache.addAll(domains);
                    prefsHelper.setBlockedDomains(domains);

                    Set<String> allowed = new HashSet<>();
                    for (DataSnapshot d : webSnap.child("allowedDomains").getChildren()) {
                        Object val = d.getValue();
                        if (val instanceof String) allowed.add(((String) val).trim().toLowerCase(Locale.ROOT));
                    }
                    allowedDomainsCache.clear();
                    allowedDomainsCache.addAll(allowed);

                    Set<String> cats = new HashSet<>();
                    for (DataSnapshot c : webSnap.child("categories").getChildren()) {
                        Object val = c.getValue();
                        if (val instanceof String) cats.add(((String) val).trim().toUpperCase(Locale.US));
                        else if (val instanceof Boolean && Boolean.TRUE.equals(val) && c.getKey() != null) {
                            cats.add(c.getKey().trim().toUpperCase(Locale.US));
                        }
                    }
                    blockedCategoriesCache.clear();
                    blockedCategoriesCache.addAll(cats);
                    prefsHelper.setBlockedWebCategories(cats);
                }

                Object webLimitObj = snapshot.child("webTimeLimitMin").getValue();
                prefsHelper.setWebTimeLimitMin(webLimitObj instanceof Number ? ((Number) webLimitObj).intValue() : 0);

                Boolean monitorAll = snapshot.child("monitorAllNotifications").getValue(Boolean.class);
                if (monitorAll != null) prefsHelper.setMonitorAllNotificationsEnabled(monitorAll);

                Set<String> customKw = new HashSet<>();
                for (DataSnapshot k : snapshot.child("alertKeywords").getChildren()) {
                    Object val = k.getValue();
                    if (val instanceof String && !TextUtils.isEmpty(((String) val).trim())) {
                        customKw.add(((String) val).trim().toLowerCase(Locale.ROOT));
                    }
                }
                alertKeywordsCache.clear();
                alertKeywordsCache.addAll(customKw);
                prefsHelper.setAlertKeywords(customKw);

                Boolean unknownCall = snapshot.child("blockUnknownCalls").getValue(Boolean.class);
                if (unknownCall != null) prefsHelper.setBlockUnknownCallsEnabled(unknownCall);

                Object reelsObj = snapshot.child("reelsQuotaMin").getValue();
                if (reelsObj instanceof Number) {
                    prefsHelper.setReelsQuotaMin(((Number) reelsObj).intValue());
                }

                Object limitObj = snapshot.child("dailyLimitMin").getValue();
                prefsHelper.setDailyLimitMin(limitObj instanceof Number ? ((Number) limitObj).intValue() : 0);

                Object startObj = snapshot.child("sleepStart").getValue();
                Object endObj = snapshot.child("sleepEnd").getValue();
                prefsHelper.setSleepStart(startObj != null ? startObj.toString() : "");
                prefsHelper.setSleepEnd(endObj != null ? endObj.toString() : "");

                Object pinObj = snapshot.child("pin").getValue();
                if (pinObj != null && !TextUtils.isEmpty(pinObj.toString())) {
                    prefsHelper.setParentPin(pinObj.toString());
                }

                prefsHelper.setLastSyncTime(System.currentTimeMillis());
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Settings listener error: " + error.getMessage());
            }
        };
        firebaseHelper.listenToSettings(deviceId, settingsListener);
    }

    private void attachRequestListener() {
        if (!prefsHelper.isDeviceLinked()) return;
        String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        if (requestListener != null) {
            firebaseHelper.removeTimeRequestsListener(deviceId, requestListener);
        }

        requestListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String today = AppInfoHelper.getTodayDateKey();
                for (DataSnapshot req : snapshot.getChildren()) {
                    if ("appApprovals".equals(req.getKey())) continue;
                    String status = req.child("status").getValue(String.class);
                    if ("APPROVED".equals(status) && req.getKey() != null) {
                        String pkg = req.child("packageName").getValue(String.class);
                        String reason = req.child("reason").getValue(String.class);
                        Object minsObj = req.child("minutes").getValue();
                        int mins = minsObj instanceof Number ? ((Number) minsObj).intValue() : 15;

                        if (REASON_DAILY_LIMIT.equals(reason) || REASON_SLEEP_SCHEDULE.equals(reason)
                                || REASON_INSTANT_BLOCK.equals(reason)) {
                            prefsHelper.grantPinBypass(PrefsHelper.BYPASS_GLOBAL, mins * 60_000L);
                            prefsHelper.addApprovedBonusMin(today, mins);
                        } else if (!TextUtils.isEmpty(pkg)) {
                            prefsHelper.grantPinBypass(pkg, mins * 60_000L);
                        } else {
                            prefsHelper.grantPinBypass(PrefsHelper.BYPASS_GLOBAL, mins * 60_000L);
                        }

                        firebaseHelper.markRequestConsumed(deviceId, req.getKey());
                        mainHandler.post(() -> {
                            removeBlockOverlay();
                            Toast.makeText(AppBlockService.this,
                                    "প্যারেন্ট +" + mins + " মিনিট অনুমোদন করেছেন!", Toast.LENGTH_LONG).show();
                        });
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        firebaseHelper.listenToTimeRequests(deviceId, requestListener);
    }

    private void attachAppApprovalListener() {
        if (!prefsHelper.isDeviceLinked()) return;
        String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        if (approvalsRef != null && approvalsListener != null) {
            approvalsRef.removeEventListener(approvalsListener);
        }

        approvalsRef = FirebaseDatabase.getInstance()
                .getReference("requests").child(deviceId).child("appApprovals");

        approvalsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot c : snapshot.getChildren()) {
                    String status = c.child("status").getValue(String.class);
                    String pkg = c.child("packageName").getValue(String.class);
                    if ("APPROVED".equals(status) && !TextUtils.isEmpty(pkg)) {
                        prefsHelper.removePendingApprovalApp(pkg);
                        mainHandler.post(() -> removeBlockOverlay());
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        approvalsRef.addValueEventListener(approvalsListener);
    }

    private Set<String> parsePackageSet(DataSnapshot snap) {
        Set<String> set = new HashSet<>();
        if (snap == null || !snap.exists()) return set;
        for (DataSnapshot child : snap.getChildren()) {
            Object val = child.getValue();
            if (val instanceof String) {
                String s = ((String) val).trim();
                if (!TextUtils.isEmpty(s)) set.add(s);
            } else if (val instanceof Boolean && Boolean.TRUE.equals(val) && child.getKey() != null) {
                set.add(FirebaseHelper.unsanitizePackageKey(child.getKey()));
            }
        }
        return set;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || prefsHelper == null || !prefsHelper.isDeviceLinked()) return;

        if (!listenersAttached) {
            firebaseHelper.ensureSignedIn(ok -> {
                if (ok) attachAllListeners(false);
            });
        }

        int eventType = event.getEventType();
        String packageName = extractForegroundPackage(event);
        if (TextUtils.isEmpty(packageName)) return;

        currentForegroundPkg = packageName;

        if (isEssentialPackage(packageName)) {
            return;
        }

        if (prefsHelper.isInstantBlockEnabled() && !prefsHelper.isPinBypassActive(packageName)) {
            blockAppNow(packageName, REASON_INSTANT_BLOCK);
            return;
        }

        if (prefsHelper.getPendingApprovalApps().contains(packageName)) {
            blockAppNow(packageName, REASON_APP_APPROVAL_PENDING);
            return;
        }

        if (isReelsOrShortsApp(packageName)) {
            long now = System.currentTimeMillis();
            if (now - lastReelsCheckEventTime > 700L) {
                lastReelsCheckEventTime = now;
                checkShortsAndReelsLive(false);
            }
        }

        if (isMessagingApp(packageName)) {
            handleMessagingAppCapture(event, packageName);
            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
                    || eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                return;
            }
        }

        if (isSocialOrContentApp(packageName)) {
            long now = System.currentTimeMillis();
            if (now - lastSocialScanTime > 2500L) {
                lastSocialScanTime = now;
                scanOnScreenSocialContent(packageName);
            }
        }

        if (AppInfoHelper.isBrowserPackage(packageName)) {
            int webLimitMin = prefsHelper.getWebTimeLimitMin();
            if (webLimitMin > 0 && !prefsHelper.isPinBypassActive(packageName)) {
                long usedWebMin = prefsHelper.getTodayWebSeconds(AppInfoHelper.getTodayDateKey()) / 60L;
                if (usedWebMin >= webLimitMin) {
                    blockAppNow(packageName, REASON_WEB_TIME_LIMIT);
                    return;
                }
            }
            if (checkAndFilterBrowserUrl(packageName)) {
                return;
            }
        }

        if (prefsHelper.isPinBypassActive(packageName)) {
            return;
        }

        if (isTamperScreen(packageName)) {
            long now = System.currentTimeMillis();
            if (now - lastTamperAlertTime > 10_000L) {
                lastTamperAlertTime = now;
                firebaseHelper.logTamperAudit(prefsHelper.getDeviceId(),
                        "TAMPER_SETTINGS_ACCESS", "সুরক্ষিত সেটিংস বা প্লে স্টোর খোলার চেষ্টা (" + packageName + ")");
            }
            blockAppNow(packageName, REASON_TAMPER_GUARD);
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                || eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            return;
        }

        String blockReason = checkBlockCondition(packageName);
        if (blockReason != null) {
            blockAppNow(packageName, blockReason);
        }
    }

    private void captureAccessibilityScreenFrame() {
        final String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR",
                    "Silent mirror needs Android 11+. Switch to HD Cast mode.");
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastScreenshotTime < 1200L) return;
        lastScreenshotTime = now;

        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(@NonNull ScreenshotResult screenshot) {
                    HardwareBuffer buffer = screenshot.getHardwareBuffer();
                    ColorSpace colorSpace = screenshot.getColorSpace();
                    imageExecutor.execute(() -> {
                        Bitmap hwBitmap = null;
                        Bitmap swBitmap = null;
                        Bitmap scaled = null;
                        try {
                            hwBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace);
                            if (hwBitmap == null) {
                                firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", "Empty screen buffer");
                                return;
                            }
                            swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
                            if (swBitmap == null) {
                                firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", "Bitmap copy failed");
                                return;
                            }
                            int targetW = 360;
                            int targetH = Math.max(240, (int) (swBitmap.getHeight() * (targetW / (float) swBitmap.getWidth())));
                            scaled = Bitmap.createScaledBitmap(swBitmap, targetW, targetH, true);
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            scaled.compress(Bitmap.CompressFormat.JPEG, 35, baos);
                            String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);

                            Map<String, Object> extra = new HashMap<>();
                            extra.put("mode", "ACCESSIBILITY");
                            extra.put("foreground", currentForegroundPkg);
                            firebaseHelper.pushLiveFrame(deviceId, "screen", b64, extra);
                            firebaseHelper.updateStreamStatus(deviceId, "screen", "STREAMING", "Accessibility Mirror");
                        } catch (Exception e) {
                            Log.w(TAG, "Screenshot encode error: " + e.getMessage());
                            firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", "Encode: " + e.getMessage());
                        } finally {
                            if (scaled != null && scaled != swBitmap) scaled.recycle();
                            if (swBitmap != null) swBitmap.recycle();
                            if (hwBitmap != null) hwBitmap.recycle();
                            try { buffer.close(); } catch (Exception ignored) {}
                        }
                    });
                }

                @Override
                public void onFailure(int errorCode) {
                    Log.w(TAG, "takeScreenshot failed code=" + errorCode);
                    firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", "Screenshot error code " + errorCode);
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "takeScreenshot exception: " + e.getMessage());
            firebaseHelper.updateStreamStatus(deviceId, "screen", "ERROR", e.getMessage());
        }
    }

    private void scanOnScreenSocialContent(String packageName) {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return;
            StringBuilder buffer = new StringBuilder();
            collectNodeTexts(root, buffer, new int[]{0});
            String fullText = buffer.toString().trim();
            if (fullText.length() < 3) return;

            String matched = findMatchedKeyword(fullText);
            if (matched != null) {
                String appName = getCleanMessagingAppName(packageName);
                String dedupKey = appName + "|" + matched;
                long now = System.currentTimeMillis();
                Long prev = recentSocialAlerts.get(dedupKey);
                if (prev == null || (now - prev) > 120_000L) {
                    recentSocialAlerts.put(dedupKey, now);
                    String snippet = fullText.length() > 160 ? fullText.substring(0, 160) + "..." : fullText;
                    String partner = !TextUtils.isEmpty(activeChatPartner) ? activeChatPartner : appName;
                    firebaseHelper.uploadSocialAlert(prefsHelper.getDeviceId(),
                            AppInfoHelper.getTodayDateKey(), appName, partner,
                            snippet, matched, "ON_SCREEN", now);
                }
            }
        } catch (Exception ignored) {
        } finally {
            safeRecycle(root);
        }
    }

    private void collectNodeTexts(AccessibilityNodeInfo node, StringBuilder out, int[] visited) {
        if (node == null || visited[0] > 55 || out.length() > 1200) return;
        visited[0]++;
        CharSequence t = node.getText();
        if (!TextUtils.isEmpty(t) && t.length() > 2) {
            out.append(t).append(' ');
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectNodeTexts(child, out, visited);
                safeRecycle(child);
            }
        }
    }

    private String findMatchedKeyword(String text) {
        if (TextUtils.isEmpty(text)) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String kw : alertKeywordsCache) {
            if (!TextUtils.isEmpty(kw) && containsWholeOrPhrase(lower, kw)) return kw;
        }
        for (String kw : DEFAULT_SOCIAL_KEYWORDS) {
            if (containsWholeOrPhrase(lower, kw)) return kw;
        }
        return null;
    }

    private boolean containsWholeOrPhrase(String haystack, String needle) {
        if (needle.contains(" ")) return haystack.contains(needle);
        int idx = haystack.indexOf(needle);
        while (idx >= 0) {
            boolean leftOk = (idx == 0) || !Character.isLetterOrDigit(haystack.charAt(idx - 1));
            int end = idx + needle.length();
            boolean rightOk = (end >= haystack.length()) || !Character.isLetterOrDigit(haystack.charAt(end));
            if (leftOk && rightOk) return true;
            idx = haystack.indexOf(needle, idx + 1);
        }
        return false;
    }

    private boolean isReelsOrShortsApp(String pkg) {
        return "com.google.android.youtube".equals(pkg)
                || "com.instagram.android".equals(pkg)
                || "com.facebook.katana".equals(pkg);
    }

    private boolean isSocialOrContentApp(String pkg) {
        return isMessagingApp(pkg)
                || "com.google.android.youtube".equals(pkg)
                || "com.facebook.katana".equals(pkg)
                || "com.zhiliaoapp.musically".equals(pkg)
                || "com.ss.android.ugc.trill".equals(pkg)
                || "com.snapchat.android".equals(pkg)
                || AppInfoHelper.isBrowserPackage(pkg);
    }

    private void checkShortsAndReelsLive(boolean fromTicker) {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Exception ignored) {}
        if (root == null) return;

        try {
            String pkg = root.getPackageName() != null ? root.getPackageName().toString() : "";
            if (!isReelsOrShortsApp(pkg)) return;

            if ("com.google.android.youtube".equals(pkg)) {
                logYouTubeActivity(root);
            }

            if (prefsHelper.isPinBypassActive(pkg)) {
                return;
            }

            boolean inShortsPlayer = false;
            if ("com.google.android.youtube".equals(pkg)) {
                inShortsPlayer = isYouTubeShortsPlayerActive(root);
            } else if ("com.instagram.android".equals(pkg)) {
                inShortsPlayer = isInstagramReelsActive(root);
            } else if ("com.facebook.katana".equals(pkg)) {
                inShortsPlayer = isFacebookReelsActive(root);
            }

            if (inShortsPlayer) {
                String today = AppInfoHelper.getTodayDateKey();
                long quotaMin = prefsHelper.getReelsQuotaMin();
                long usedSec = prefsHelper.getTodayReelsSeconds(today);

                if (fromTicker) {
                    prefsHelper.addTodayReelsSeconds(today, 2L);
                    usedSec += 2L;
                }

                long now = System.currentTimeMillis();
                if (quotaMin <= 0 || usedSec >= (quotaMin * 60L)) {
                    if (now - lastShortsActionTime > 1500L) {
                        lastShortsActionTime = now;
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        mainHandler.post(() -> {
                            Toast.makeText(AppBlockService.this,
                                    "শর্ট ভিডিও/রিলস দেখার অনুমতি নেই!", Toast.LENGTH_SHORT).show();
                            showBlockOverlay(pkg, REASON_REELS_QUOTA_EXCEEDED);
                        });
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Reels check error: " + e.getMessage());
        } finally {
            safeRecycle(root);
        }
    }

    private void logYouTubeActivity(AccessibilityNodeInfo root) {
        long now = System.currentTimeMillis();
        String foundTitle = findTextByIds(root, new String[]{
                "com.google.android.youtube:id/video_title",
                "com.google.android.youtube:id/title"
        });

        if (!TextUtils.isEmpty(foundTitle) && foundTitle.length() > 4
                && !foundTitle.equals(lastLoggedYtTitle) && (now - lastYtLogTime > 5000L)) {
            lastLoggedYtTitle = foundTitle;
            lastYtLogTime = now;
            firebaseHelper.uploadYoutubeLog(prefsHelper.getDeviceId(), AppInfoHelper.getTodayDateKey(),
                    foundTitle, "YouTube Video", "WATCHED");

            String matched = findMatchedKeyword(foundTitle);
            if (matched != null) {
                firebaseHelper.uploadSocialAlert(prefsHelper.getDeviceId(),
                        AppInfoHelper.getTodayDateKey(), "YouTube", "Video Title",
                        foundTitle, matched, "YOUTUBE_WATCH", now);
            }
        }

        String searchQuery = findTextByIds(root, new String[]{
                "com.google.android.youtube:id/search_edit_text"
        });
        if (!TextUtils.isEmpty(searchQuery) && searchQuery.length() > 2
                && !searchQuery.equals("Search YouTube") && !searchQuery.equals(lastLoggedYtSearch)) {
            lastLoggedYtSearch = searchQuery;
            firebaseHelper.uploadYoutubeLog(prefsHelper.getDeviceId(), AppInfoHelper.getTodayDateKey(),
                    "Searched: " + searchQuery, searchQuery, "SEARCHED");

            String matched = findMatchedKeyword(searchQuery);
            if (matched != null) {
                firebaseHelper.uploadSocialAlert(prefsHelper.getDeviceId(),
                        AppInfoHelper.getTodayDateKey(), "YouTube", "Search Query",
                        searchQuery, matched, "YOUTUBE_SEARCH", now);
            }
        }
    }

    private String findTextByIds(AccessibilityNodeInfo root, String[] ids) {
        if (root == null) return null;
        for (String id : ids) {
            try {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes != null && !nodes.isEmpty()) {
                    CharSequence txt = nodes.get(0).getText();
                    for (AccessibilityNodeInfo n : nodes) safeRecycle(n);
                    if (txt != null) return txt.toString().trim();
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private AccessibilityNodeInfo findUrlNode(AccessibilityNodeInfo root) {
        String[] urlIds = {
                "com.android.chrome:id/url_bar",
                "com.chrome.beta:id/url_bar",
                "com.sec.android.app.sbrowser:id/location_bar_edit_text",
                "com.microsoft.emmx:id/url_bar",
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "com.opera.browser:id/url_field",
                "com.opera.mini.native:id/url_field",
                "com.brave.browser:id/url_bar",
                "com.duckduckgo.mobile.android:id/omnibarTextInput",
                "com.kiwibrowser.browser:id/url_bar",
                "com.UCMobile.intl:id/url_text"
        };
        for (String id : urlIds) {
            try {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes != null && !nodes.isEmpty()) {
                    AccessibilityNodeInfo first = nodes.get(0);
                    for (int i = 1; i < nodes.size(); i++) safeRecycle(nodes.get(i));
                    return first;
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private boolean isYouTubeShortsPlayerActive(AccessibilityNodeInfo root) {
        String[] shortsPlayerIds = {
                "com.google.android.youtube:id/reel_watch_player",
                "com.google.android.youtube:id/reel_player_page_container",
                "com.google.android.youtube:id/reel_recycler",
                "com.google.android.youtube:id/reel_dyn_like",
                "com.google.android.youtube:id/reel_dyn_comment",
                "com.google.android.youtube:id/reel_dyn_share",
                "com.google.android.youtube:id/reel_progress_bar",
                "com.google.android.youtube:id/reel_main_container",
                "com.google.android.youtube:id/shorts_player_view_container"
        };
        for (String id : shortsPlayerIds) {
            try {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes != null && !nodes.isEmpty()) {
                    for (AccessibilityNodeInfo n : nodes) safeRecycle(n);
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return scanShortsIndicators(root, new int[]{0});
    }

    private boolean scanShortsIndicators(AccessibilityNodeInfo node, int[] visited) {
        if (node == null || visited[0] > 70) return false;
        visited[0]++;

        String viewId = node.getViewIdResourceName();
        if (viewId != null && (viewId.contains("reel_watch") || viewId.contains("reel_player") || viewId.contains("reel_recycler"))) {
            return true;
        }

        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();

        if (node.isSelected() && ((text != null && "shorts".equalsIgnoreCase(text.toString().trim()))
                || (desc != null && "shorts".equalsIgnoreCase(desc.toString().trim())))) {
            return true;
        }

        if (desc != null) {
            String d = desc.toString().toLowerCase(Locale.US);
            if (d.contains("remix this short") || d.equals("remix") || d.contains("comment on this short")) {
                return true;
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = scanShortsIndicators(child, visited);
                safeRecycle(child);
                if (found) return true;
            }
        }
        return false;
    }

    private boolean isInstagramReelsActive(AccessibilityNodeInfo root) {
        String[] instaIds = {
                "com.instagram.android:id/clips_viewer_view_pager",
                "com.instagram.android:id/clips_video_container"
        };
        for (String id : instaIds) {
            try {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes != null && !nodes.isEmpty()) {
                    for (AccessibilityNodeInfo n : nodes) safeRecycle(n);
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private boolean isFacebookReelsActive(AccessibilityNodeInfo root) {
        return scanFacebookReels(root, new int[]{0});
    }

    private boolean scanFacebookReels(AccessibilityNodeInfo node, int[] visited) {
        if (node == null || visited[0] > 45) return false;
        visited[0]++;
        CharSequence desc = node.getContentDescription();
        if (desc != null && desc.toString().toLowerCase(Locale.US).contains("reels player")) {
            return true;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = scanFacebookReels(child, visited);
                safeRecycle(child);
                if (found) return true;
            }
        }
        return false;
    }

    private boolean checkAndFilterBrowserUrl(String browserPkg) {
        AccessibilityNodeInfo root = null;
        AccessibilityNodeInfo urlNode = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return false;
            urlNode = findUrlNode(root);
            if (urlNode == null) return false;

            boolean isFocused = urlNode.isFocused();
            CharSequence txt = urlNode.getText();
            if (txt == null) return false;
            String currentUrl = txt.toString().trim().toLowerCase(Locale.ROOT);

            if (isFocused || TextUtils.isEmpty(currentUrl) || currentUrl.contains(" ") || !currentUrl.contains(".")) {
                return false;
            }
            if (currentUrl.startsWith("about:") || currentUrl.startsWith("chrome://")) {
                return false;
            }

            return evaluateAndBlockUrl(browserPkg, currentUrl);
        } catch (Exception ignored) {
            return false;
        } finally {
            safeRecycle(urlNode);
            safeRecycle(root);
        }
    }

    private boolean evaluateAndBlockUrl(String browserPkg, String url) {
        if (prefsHelper.isPinBypassActive(browserPkg)) {
            logAllowedUrlIfChanged(url);
            return false;
        }

        boolean isBlocked = false;
        String reason = "";

        if (webWhitelistMode && !allowedDomainsCache.isEmpty()) {
            boolean allowed = false;
            for (String okDomain : allowedDomainsCache) {
                if (!TextUtils.isEmpty(okDomain) && url.contains(okDomain)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                isBlocked = true;
                reason = "NOT_IN_WHITELIST";
            }
        }

        if (!isBlocked) {
            for (String domain : blockedDomainsCache) {
                if (!TextUtils.isEmpty(domain) && url.contains(domain)) {
                    isBlocked = true;
                    reason = "BLOCKED_DOMAIN";
                    break;
                }
            }
        }

        if (!isBlocked && (blockAdultSites || blockedCategoriesCache.contains("ADULT"))) {
            String[] adultKeywords = {"xxx", "porn", "xvideos", "xnxx", "pornhub", "redtube", "brazzers", "sex"};
            for (String kw : adultKeywords) {
                if (url.contains(kw)) {
                    isBlocked = true;
                    reason = "ADULT_CONTENT";
                    break;
                }
            }
        }

        if (!isBlocked && blockedCategoriesCache.contains("GAMBLING")) {
            String[] gamblingKeywords = {"bet365", "1xbet", "melbet", "mostbet", "casino", "poker", "gambling", "betting"};
            for (String kw : gamblingKeywords) {
                if (url.contains(kw)) {
                    isBlocked = true;
                    reason = "GAMBLING_SITE";
                    break;
                }
            }
        }

        if (!isBlocked && blockedCategoriesCache.contains("SOCIAL")) {
            String[] socialDomains = {"facebook.com", "instagram.com", "tiktok.com", "snapchat.com", "twitter.com", "x.com", "reddit.com"};
            for (String kw : socialDomains) {
                if (url.contains(kw)) {
                    isBlocked = true;
                    reason = "SOCIAL_MEDIA_SITE";
                    break;
                }
            }
        }

        if (!isBlocked && blockedCategoriesCache.contains("GAMING")) {
            String[] gamingDomains = {"poki.com", "crazygames.com", "miniclip.com", "roblox.com", "y8.com", "friv.com"};
            for (String kw : gamingDomains) {
                if (url.contains(kw)) {
                    isBlocked = true;
                    reason = "GAMING_SITE";
                    break;
                }
            }
        }

        String deviceId = prefsHelper.getDeviceId();
        String today = AppInfoHelper.getTodayDateKey();

        if (isBlocked) {
            long now = System.currentTimeMillis();
            if (!url.equals(lastBlockedUrl) || (now - lastBlockedUrlTime) > 5000L) {
                lastBlockedUrl = url;
                lastBlockedUrlTime = now;
                if (!TextUtils.isEmpty(deviceId)) {
                    firebaseHelper.uploadWebLog(deviceId, today, url, true, reason);
                    firebaseHelper.sendAlert(deviceId, "WEB_BLOCKED", "ক্ষতিকর সাইট ব্লক (" + reason + "): " + url);
                }
            }
            performGlobalAction(GLOBAL_ACTION_BACK);
            mainHandler.postDelayed(() -> blockAppNow(browserPkg, REASON_WEB_BLOCKED), 180L);
            return true;
        } else {
            logAllowedUrlIfChanged(url);
            return false;
        }
    }

    private void logAllowedUrlIfChanged(String url) {
        long now = System.currentTimeMillis();
        if (!url.equals(lastLoggedWebUrl) || (now - lastWebLogTime) > 60_000L) {
            lastLoggedWebUrl = url;
            lastWebLogTime = now;
            String deviceId = prefsHelper.getDeviceId();
            if (!TextUtils.isEmpty(deviceId)) {
                firebaseHelper.uploadWebLog(deviceId, AppInfoHelper.getTodayDateKey(), url, false, "VISITED");
            }
        }
    }

    private void handleMessagingAppCapture(AccessibilityEvent event, String packageName) {
        int eventType = event.getEventType();

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null) {
                String detectedPartner = extractChatHeaderName(root);
                if (!TextUtils.isEmpty(detectedPartner)) {
                    activeChatPartner = detectedPartner;
                    if (mediaWatcherHelper != null) {
                        mediaWatcherHelper.setActiveChatPartner(detectedPartner);
                    }
                    if ("com.whatsapp".equals(packageName) || "com.whatsapp.w4b".equals(packageName)) {
                        long now = System.currentTimeMillis();
                        if (now - lastWaScreenScanTime > 2000L) {
                            lastWaScreenScanTime = now;
                            scanVisibleWhatsAppMessages(root, packageName, detectedPartner);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            safeRecycle(root);
        }

        if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            AccessibilityNodeInfo source = null;
            try {
                source = event.getSource();
                if (source != null) {
                    String viewId = source.getViewIdResourceName() != null
                            ? source.getViewIdResourceName().toLowerCase(Locale.US) : "";
                    boolean isSearchBox = viewId.contains("search");
                    boolean isEditable = source.isEditable();

                    if (isEditable && !isSearchBox) {
                        List<CharSequence> texts = event.getText();
                        String str = (texts != null && !texts.isEmpty() && texts.get(0) != null)
                                ? texts.get(0).toString().trim() : "";

                        boolean isClearedPlaceholder = TextUtils.isEmpty(str)
                                || str.equals("Message")
                                || str.equals("Type a message");

                        long now = System.currentTimeMillis();
                        if (isClearedPlaceholder) {
                            // If box jumped from >=2 chars straight to empty/placeholder, message was likely sent via Enter/Send
                            if (lastCapturedTypedText.length() >= 2 && (now - lastTypedTime < 15_000L)) {
                                uploadOutgoingMessageOnce(packageName, lastCapturedTypedText);
                            }
                        } else {
                            lastCapturedTypedText = str;
                            lastTypedTime = now;
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                safeRecycle(source);
            }
        } else if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            AccessibilityNodeInfo clickedNode = null;
            boolean isSendButton = false;
            try {
                clickedNode = event.getSource();
                if (clickedNode == null) return;
                isSendButton = isSendButtonNodeOrParent(clickedNode);
            } catch (Exception ignored) {
            } finally {
                safeRecycle(clickedNode);
            }

            long now = System.currentTimeMillis();
            if (isSendButton && !TextUtils.isEmpty(lastCapturedTypedText) && (now - lastTypedTime < 20_000L)) {
                uploadOutgoingMessageOnce(packageName, lastCapturedTypedText);
            }
        }
    }

    private void uploadOutgoingMessageOnce(String packageName, String messageToSend) {
        long now = System.currentTimeMillis();
        if (messageToSend.equals(lastSentMessageText) && (now - lastOutgoingSentTime) < 2500L) {
            return;
        }
        lastSentMessageText = messageToSend;
        lastOutgoingSentTime = now;
        lastCapturedTypedText = "";

        String partner = !TextUtils.isEmpty(activeChatPartner)
                ? activeChatPartner : getCleanMessagingAppName(packageName);
        seenOnScreenMessages.add(partner + "|" + messageToSend);

        String deviceId = prefsHelper.getDeviceId();
        if (!TextUtils.isEmpty(deviceId)) {
            String today = AppInfoHelper.getTodayDateKey();
            String appName = getCleanMessagingAppName(packageName);
            firebaseHelper.uploadChatMessage(deviceId, today, appName, packageName,
                    partner, "Child", messageToSend, "OUTGOING", "TEXT", null, now);

            String matched = findMatchedKeyword(messageToSend);
            if (matched != null) {
                firebaseHelper.uploadSocialAlert(deviceId, today, appName, partner,
                        messageToSend, matched, "OUTGOING_CHAT", now);
            }
        }
    }

    private void scanVisibleWhatsAppMessages(AccessibilityNodeInfo root, String pkg, String partner) {
        String[] msgIds = {"com.whatsapp:id/message_text", "com.whatsapp.w4b:id/message_text"};
        List<String> visibleTexts = new ArrayList<>();
        for (String id : msgIds) {
            try {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes != null) {
                    for (AccessibilityNodeInfo n : nodes) {
                        CharSequence txt = n.getText();
                        if (!TextUtils.isEmpty(txt)) {
                            visibleTexts.add(txt.toString().trim());
                        }
                        safeRecycle(n);
                    }
                }
            } catch (Exception ignored) {}
        }
        if (visibleTexts.isEmpty()) return;

        // First time entering this partner's chat -> seed old visible history without re-uploading
        if (!partner.equals(seededChatPartner)) {
            seededChatPartner = partner;
            for (String m : visibleTexts) {
                seenOnScreenMessages.add(partner + "|" + m);
            }
            return;
        }

        String deviceId = prefsHelper.getDeviceId();
        if (TextUtils.isEmpty(deviceId)) return;
        String today = AppInfoHelper.getTodayDateKey();
        long now = System.currentTimeMillis();

        for (String m : visibleTexts) {
            String key = partner + "|" + m;
            if (!seenOnScreenMessages.contains(key)) {
                seenOnScreenMessages.add(key);
                firebaseHelper.uploadChatMessage(deviceId, today, "WhatsApp", pkg,
                        partner, partner, m, "INCOMING", "TEXT", null, now);

                String matched = findMatchedKeyword(m);
                if (matched != null) {
                    firebaseHelper.uploadSocialAlert(deviceId, today, "WhatsApp", partner,
                            m, matched, "WHATSAPP_LIVE_CHAT", now);
                }
            }
        }
    }

    private boolean isSendButtonNodeOrParent(AccessibilityNodeInfo node) {
        if (isSendButtonNode(node)) return true;
        AccessibilityNodeInfo parent = null;
        try {
            parent = node.getParent();
            if (parent != null && isSendButtonNode(parent)) return true;
        } catch (Exception ignored) {
        } finally {
            safeRecycle(parent);
        }
        return false;
    }

    private boolean isSendButtonNode(AccessibilityNodeInfo node) {
        String id = node.getViewIdResourceName() != null ? node.getViewIdResourceName().toLowerCase(Locale.US) : "";
        String desc = node.getContentDescription() != null ? node.getContentDescription().toString().toLowerCase(Locale.US) : "";
        String text = node.getText() != null ? node.getText().toString().toLowerCase(Locale.US) : "";
        return id.contains("send") || desc.equals("send") || desc.contains("send message")
                || text.equals("send") || desc.contains("পাঠান");
    }

    private String extractChatHeaderName(AccessibilityNodeInfo root) {
        return findTextByIds(root, new String[]{
                "com.whatsapp:id/conversation_contact_name",
                "com.whatsapp.w4b:id/conversation_contact_name",
                "com.facebook.orca:id/thread_title_name",
                "com.instagram.android:id/thread_title",
                "org.telegram.messenger:id/action_bar_title"
        });
    }

    private boolean isMessagingApp(String pkg) {
        return pkg.equals("com.whatsapp")
                || pkg.equals("com.whatsapp.w4b")
                || pkg.equals("com.facebook.orca")
                || pkg.equals("org.telegram.messenger")
                || pkg.equals("com.instagram.android")
                || pkg.equals("com.google.android.apps.messaging")
                || pkg.equals("com.samsung.android.messaging");
    }

    private String getCleanMessagingAppName(String pkg) {
        if (pkg.contains("whatsapp")) return "WhatsApp";
        if (pkg.contains("orca")) return "Messenger";
        if (pkg.contains("telegram")) return "Telegram";
        if (pkg.contains("instagram")) return "Instagram";
        if (pkg.contains("messaging")) return "SMS";
        if (pkg.contains("youtube")) return "YouTube";
        if (pkg.contains("katana")) return "Facebook";
        if (pkg.contains("snapchat")) return "Snapchat";
        if (pkg.contains("musically") || pkg.contains("trill")) return "TikTok";
        return pkg;
    }

    private boolean isTamperScreen(String packageName) {
        if (!prefsHelper.isSetupComplete() && !PermissionHelper.hasAllPermissions(this)) {
            return false;
        }

        if (prefsHelper.isGuardPlayStoreEnabled() && "com.android.vending".equals(packageName)) {
            return true;
        }
        if (!prefsHelper.isGuardSettingsEnabled()) return false;

        boolean isSettingsOrInstaller = packageName.equals("com.android.settings")
                || packageName.contains("packageinstaller")
                || packageName.contains("miui.securitycenter")
                || packageName.contains("coloros.safecenter")
                || packageName.contains("oplus.safecenter");

        if (!isSettingsOrInstaller) return false;

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return false;
            return containsSensitiveText(root, new int[]{0});
        } catch (Exception ignored) {
            return false;
        } finally {
            safeRecycle(root);
        }
    }

    private boolean containsSensitiveText(AccessibilityNodeInfo node, int[] visitedCount) {
        if (node == null || visitedCount[0] > 45) return false;
        visitedCount[0]++;

        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        if (matchesSensitiveKeyword(text) || matchesSensitiveKeyword(desc)) return true;

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = containsSensitiveText(child, visitedCount);
                safeRecycle(child);
                if (found) return true;
            }
        }
        return false;
    }

    private boolean matchesSensitiveKeyword(CharSequence cs) {
        if (TextUtils.isEmpty(cs)) return false;
        String s = cs.toString().toLowerCase(Locale.US);
        return s.contains("child guard")
                || s.contains("childapp")
                || s.contains("deactivate & uninstall")
                || s.contains("force stop")
                || s.contains("developer options");
    }

    private String extractForegroundPackage(AccessibilityEvent event) {
        if (event.getPackageName() != null) return event.getPackageName().toString();
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                return root.getPackageName().toString();
            }
        } catch (Exception ignored) {
        } finally {
            safeRecycle(root);
        }
        return null;
    }

    private boolean isEssentialPackage(String packageName) {
        if (TextUtils.isEmpty(packageName)) return true;
        if (essentialWhitelist.contains(packageName)) return true;
        if (packageName.equals(getDefaultLauncherPackage())) return true;
        try {
            String defaultIme = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (!TextUtils.isEmpty(defaultIme)) {
                ComponentName imeComponent = ComponentName.unflattenFromString(defaultIme);
                return imeComponent != null && packageName.equals(imeComponent.getPackageName());
            }
        } catch (Exception ignored) {}
        return false;
    }

    private String getDefaultLauncherPackage() {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolveInfo = getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolveInfo != null && resolveInfo.activityInfo != null) {
                return resolveInfo.activityInfo.packageName;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private String checkBlockCondition(String packageName) {
        refreshUsageIfNeeded();

        if (isWithinAnySchedule()) return REASON_SLEEP_SCHEDULE;
        if (!studyAppsCache.contains(packageName) && isDailyLimitExceeded()) return REASON_DAILY_LIMIT;
        if (isPerAppLimitExceeded(packageName)) return REASON_APP_TIME_LIMIT;

        Set<String> currentBlocked = blockedAppsCache.isEmpty() ? prefsHelper.getBlockedApps() : blockedAppsCache;
        if (currentBlocked.contains(packageName)) return REASON_APP_BLOCKED;

        return null;
    }

    private void refreshUsageIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - lastUsageCheckTime > USAGE_CHECK_INTERVAL_MS) {
            lastUsageCheckTime = now;
            long todayTotal = AppInfoHelper.getTodayTotalUsageMinutes(this);
            prefsHelper.setTodayScreenTimeMin(todayTotal);

            Map<String, Long> perApp = AppInfoHelper.getTodayAppUsageMinutes(this);
            appUsageCache.clear();
            appUsageCache.putAll(perApp);

            long studyTotal = 0L;
            for (String studyPkg : studyAppsCache) {
                Long u = appUsageCache.get(studyPkg);
                if (u != null) studyTotal += u;
            }
            dynamicStudyBonusMin = (int) (studyTotal / 2L);
        }
    }

    private boolean isWithinAnySchedule() {
        String sleepStart = prefsHelper.getSleepStart();
        String sleepEnd = prefsHelper.getSleepEnd();
        if (isNowWithinTimeRange(sleepStart, sleepEnd)) return true;

        String todayShort = new SimpleDateFormat("EEE", Locale.US).format(new Date()).toUpperCase(Locale.US);
        for (String slot : multiSchedulesCache) {
            String[] parts = slot.split("\\|");
            if (parts.length >= 2) {
                String days = parts.length >= 3 ? parts[2].toUpperCase(Locale.US) : "ALL";
                if (days.contains("ALL") || days.contains(todayShort)) {
                    if (isNowWithinTimeRange(parts[0], parts[1])) return true;
                }
            }
        }
        return false;
    }

    private boolean isNowWithinTimeRange(String startStr, String endStr) {
        if (TextUtils.isEmpty(startStr) || TextUtils.isEmpty(endStr)) return false;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm", Locale.US);
            Date startTime = sdf.parse(startStr);
            Date endTime = sdf.parse(endStr);
            Calendar nowCal = Calendar.getInstance();
            String nowStr = String.format(Locale.US, "%02d:%02d",
                    nowCal.get(Calendar.HOUR_OF_DAY), nowCal.get(Calendar.MINUTE));
            Date nowTime = sdf.parse(nowStr);
            if (startTime == null || endTime == null || nowTime == null) return false;

            long s = startTime.getTime(), e = endTime.getTime(), n = nowTime.getTime();
            if (s < e) return n >= s && n < e;
            if (s > e) return n >= s || n < e;
        } catch (ParseException ignored) {}
        return false;
    }

    private boolean isDailyLimitExceeded() {
        int baseLimit = prefsHelper.getDailyLimitMin();
        if (baseLimit <= 0) return false;
        int approvedBonus = prefsHelper.getTodayBonusMin(AppInfoHelper.getTodayDateKey());
        int effectiveLimit = baseLimit + dynamicStudyBonusMin + approvedBonus;
        boolean exceeded = prefsHelper.getTodayScreenTimeMin() >= effectiveLimit;
        prefsHelper.setDailyLimitReached(exceeded);
        return exceeded;
    }

    private boolean isPerAppLimitExceeded(String packageName) {
        Integer appLimit = perAppLimitsCache.get(packageName);
        if (appLimit == null || appLimit <= 0) return false;
        Long used = appUsageCache.get(packageName);
        return used != null && used >= appLimit;
    }

    private void blockAppNow(String packageName, String reason) {
        long now = System.currentTimeMillis();
        if (packageName.equals(lastBlockedPackage) && (now - lastBlockLaunchTime) < BLOCK_COOLDOWN_MS) {
            return;
        }
        lastBlockedPackage = packageName;
        lastBlockLaunchTime = now;

        performGlobalAction(GLOBAL_ACTION_HOME);
        mainHandler.post(() -> showBlockOverlay(packageName, reason));
    }

    private void showBlockOverlay(String packageName, String reason) {
        String key = packageName + "|" + reason;
        if (overlayView != null && overlayView.isAttachedToWindow() && key.equals(currentOverlayKey)) {
            return;
        }

        removeBlockOverlay();
        if (windowManager == null) return;

        try {
            Context themedContext = new ContextThemeWrapper(this, R.style.Theme_ChildApp);
            overlayView = LayoutInflater.from(themedContext).inflate(R.layout.activity_block_screen, null);
            currentOverlayKey = key;

            TextView tvTitle = overlayView.findViewById(R.id.tvBlockTitle);
            TextView tvSubtitle = overlayView.findViewById(R.id.tvBlockSubtitle);
            TextView tvPinError = overlayView.findViewById(R.id.tvPinError);
            LinearLayout pinDotsContainer = overlayView.findViewById(R.id.pinDotsContainer);
            MaterialButton btnRequestTime = overlayView.findViewById(R.id.btnRequestTime);

            View[] pinDots = new View[]{
                    overlayView.findViewById(R.id.dot1),
                    overlayView.findViewById(R.id.dot2),
                    overlayView.findViewById(R.id.dot3),
                    overlayView.findViewById(R.id.dot4)
            };

            String appName = "device".equals(packageName) ? "Device" : AppInfoHelper.getAppName(this, packageName);
            if (REASON_INSTANT_BLOCK.equals(reason)) {
                tvTitle.setText("ফোন সাময়িকভাবে লক করা হয়েছে 🔒");
                tvSubtitle.setText("প্যারেন্ট ইনস্ট্যান্ট ব্লক চালু করেছেন। আনলক করতে PIN দিন অথবা প্যারেন্টকে অনুরোধ করুন।");
            } else if (REASON_WEB_TIME_LIMIT.equals(reason)) {
                tvTitle.setText("ব্রাউজার সময়সীমা শেষ 🌐");
                tvSubtitle.setText("আজকের ওয়েব ব্রাউজিং লিমিট পূর্ণ হয়েছে।");
            } else if (REASON_APP_APPROVAL_PENDING.equals(reason)) {
                tvTitle.setText("অ্যাপটি অনুমোদনের অপেক্ষায় ⏳");
                tvSubtitle.setText("প্যারেন্ট এই অ্যাপটি অনুমোদন দিলে তবেই ব্যবহার করা যাবে।");
                btnRequestTime.setVisibility(View.GONE);
            } else if (REASON_REELS_QUOTA_EXCEEDED.equals(reason)) {
                tvTitle.setText("রিলস/শর্টস ভিডিও নিষিদ্ধ 🎬");
                tvSubtitle.setText("শর্ট ভিডিও দেখার লিমিট শেষ। Back চেপে সাধারণ ভিডিও দেখুন।");
                btnRequestTime.setVisibility(View.GONE);
            } else if (REASON_WEB_BLOCKED.equals(reason)) {
                tvTitle.setText("ওয়েবসাইট ব্লক করা হয়েছে 🛡️");
                tvSubtitle.setText(TextUtils.isEmpty(lastBlockedUrl)
                        ? "নিরাপত্তাজনিত কারণে নিষেধ।"
                        : "সুরক্ষার জন্য ব্লক: " + lastBlockedUrl);
                btnRequestTime.setVisibility(View.GONE);
            } else if (REASON_TAMPER_GUARD.equals(reason)) {
                tvTitle.setText(R.string.block_title_tamper);
                tvSubtitle.setText(R.string.block_desc_tamper);
                btnRequestTime.setVisibility(View.GONE);
            } else if (REASON_SLEEP_SCHEDULE.equals(reason)) {
                tvTitle.setText(R.string.block_title_sleep);
                tvSubtitle.setText(R.string.block_desc_sleep);
            } else if (REASON_DAILY_LIMIT.equals(reason)) {
                tvTitle.setText(R.string.block_title_limit);
                tvSubtitle.setText(R.string.block_desc_limit);
            } else if (REASON_APP_TIME_LIMIT.equals(reason)) {
                tvTitle.setText(R.string.block_title_app_limit);
                tvSubtitle.setText(getString(R.string.block_desc_app_limit, appName));
            } else {
                tvTitle.setText(R.string.block_title_app);
                tvSubtitle.setText(TextUtils.isEmpty(appName)
                        ? getString(R.string.block_desc_app_generic)
                        : getString(R.string.block_desc_app_named, appName));
            }

            btnRequestTime.setOnClickListener(v -> {
                btnRequestTime.setEnabled(false);
                firebaseHelper.sendTimeRequest(prefsHelper.getDeviceId(), packageName, appName, reason);
                Toast.makeText(this, R.string.msg_request_sent, Toast.LENGTH_SHORT).show();
            });

            final StringBuilder enteredPin = new StringBuilder();
            int[] keyIds = {
                    R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                    R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9
            };

            Runnable refreshDots = () -> {
                int len = enteredPin.length();
                for (int i = 0; i < 4; i++) {
                    if (pinDots[i] != null) {
                        pinDots[i].setBackgroundResource(
                                i < len ? R.drawable.bg_pin_dot_filled : R.drawable.bg_pin_dot_empty);
                    }
                }
            };

            for (int i = 0; i < keyIds.length; i++) {
                final String digit = String.valueOf(i);
                MaterialButton btn = overlayView.findViewById(keyIds[i]);
                if (btn != null) {
                    btn.setOnClickListener(v -> {
                        if (enteredPin.length() >= 4) return;
                        tvPinError.setVisibility(View.INVISIBLE);
                        enteredPin.append(digit);
                        refreshDots.run();

                        if (enteredPin.length() == 4) {
                            if (enteredPin.toString().equals(prefsHelper.getParentPin())) {
                                prefsHelper.resetWrongPinCount();
                                String target = (REASON_APP_BLOCKED.equals(reason) || REASON_APP_TIME_LIMIT.equals(reason))
                                        ? packageName : PrefsHelper.BYPASS_GLOBAL;
                                prefsHelper.grantPinBypass(target, 5 * 60_000L);
                                Toast.makeText(this, R.string.msg_pin_bypass_granted, Toast.LENGTH_SHORT).show();
                                removeBlockOverlay();
                            } else {
                                int wrongCount = prefsHelper.incrementWrongPinCount();
                                if (wrongCount >= 3 && prefsHelper.isDeviceLinked()) {
                                    prefsHelper.resetWrongPinCount();
                                    firebaseHelper.logTamperAudit(prefsHelper.getDeviceId(),
                                            "TAMPER_WRONG_PIN", "শিশুর ফোনে ৩ বার ভুল PIN!");
                                }
                                tvPinError.setVisibility(View.VISIBLE);
                                ObjectAnimator.ofFloat(pinDotsContainer, "translationX",
                                                0f, 25f, -25f, 25f, -25f, 15f, -15f, 6f, -6f, 0f)
                                        .setDuration(450).start();
                                mainHandler.postDelayed(() -> {
                                    enteredPin.setLength(0);
                                    refreshDots.run();
                                }, 350);
                            }
                        }
                    });
                }
            }

            MaterialButton btnBackspace = overlayView.findViewById(R.id.btnKeyBackspace);
            if (btnBackspace != null) {
                btnBackspace.setOnClickListener(v -> {
                    if (enteredPin.length() > 0) {
                        enteredPin.deleteCharAt(enteredPin.length() - 1);
                        refreshDots.run();
                    }
                });
            }

            overlayView.setFocusableInTouchMode(true);
            overlayView.requestFocus();
            overlayView.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    if (!REASON_INSTANT_BLOCK.equals(reason)) {
                        removeBlockOverlay();
                    }
                    return true;
                }
                return false;
            });

            int layoutType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
                    ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.CENTER;
            windowManager.addView(overlayView, params);
        } catch (Exception e) {
            Log.e(TAG, "Overlay failed, launching BlockScreenActivity: " + e.getMessage());
            removeBlockOverlay();
            try {
                Intent intent = new Intent(this, BlockScreenActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                intent.putExtra(EXTRA_BLOCKED_PACKAGE, packageName);
                intent.putExtra(EXTRA_BLOCK_REASON, reason);
                startActivity(intent);
            } catch (Exception ignored) {}
        }
    }

    private void removeBlockOverlay() {
        currentOverlayKey = "";
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(overlayView);
            } catch (Exception ignored) {}
            overlayView = null;
        }
    }

    private void safeRecycle(AccessibilityNodeInfo node) {
        if (node != null) {
            try {
                node.recycle();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onInterrupt() {
        removeBlockOverlay();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanupOnStop();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanupOnStop();
        imageExecutor.shutdownNow();
        if (mediaWatcherHelper != null) mediaWatcherHelper.shutdown();
        activeInstance = null;
        super.onDestroy();
    }

    private void cleanupOnStop() {
        removeBlockOverlay();
        mainHandler.removeCallbacks(mediaWatcherRunnable);
        mainHandler.removeCallbacks(liveTickerRunnable);
        if (prefsHelper != null) {
            prefsHelper.setServiceRunning(false);
        }

        if (linkReceiver != null) {
            try { unregisterReceiver(linkReceiver); } catch (Exception ignored) {}
            linkReceiver = null;
        }

        if (prefsHelper != null && prefsHelper.isDeviceLinked()) {
            String deviceId = prefsHelper.getDeviceId();
            if (settingsListener != null) firebaseHelper.removeSettingsListener(deviceId, settingsListener);
            if (requestListener != null) firebaseHelper.removeTimeRequestsListener(deviceId, requestListener);
            if (commandsListener != null) firebaseHelper.removeCommandsListener(deviceId, commandsListener);
            if (approvalsRef != null && approvalsListener != null) {
                approvalsRef.removeEventListener(approvalsListener);
            }
        }
        listenersAttached = false;
    }
}