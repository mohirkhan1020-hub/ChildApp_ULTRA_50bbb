package com.example.childapp.activities;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PictureInPictureParams;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.media.AudioManager;
import android.os.*;
import android.text.*;
import android.util.Rational;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.*;
import androidx.media3.ui.*;
import androidx.recyclerview.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.bumptech.glide.Glide;
import com.example.childapp.R;
import com.example.childapp.receivers.HeartbeatReceiver;
import com.example.childapp.services.FirebaseCommandService;
import com.example.childapp.services.StrictAdminLockService;
import com.example.childapp.utils.*;
import com.example.childapp.workers.*;
import com.example.childapp.youtube.*;
import com.example.childapp.youtube.YouTubeModels.*;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

public class DashboardActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private PrefsHelper prefsHelper;
    private FirebaseHelper firebaseHelper;

    private View ytTopBar, ytBottomNav, viewHomeContainer, viewSearchContainer, viewHistoryContainer, viewPlayerContainer, layoutAudioOnlyOverlay, layoutDownloadProgress;
    private TextView tvYtProfileAvatar, navTabHome, navTabSearch, navTabHistory, tvHomeErrorMsg, tvSearchEmpty, tvHistoryEmpty;
    private TextView tvSubtitleOverlay, tvGesturePill, btnUnlockTouch, tvDownloadStatus, tvPlayerTitle, tvPlayerChannel, tvPlayerViews, btnToggleDescription, tvPlayerDescription;
    private TextView tvBadgeLikes, tvBadgeDislikes, tvBadgeSponsor, tvMiniTitle, tvMiniChannel;
    private ImageButton btnTopRefresh, btnMiniPlayPause, btnMiniNext;
    private ImageView ivAudioBackdrop, ivPlayerChannelAvatar, ivMiniThumb;
    private FrameLayout fullscreenContainer, playerHostFrame;
    private ViewGroup playerOriginalParent;
    private LinearLayout layoutCategoryChips, layoutHomeError, layoutActionChips;
    private SwipeRefreshLayout swipeHomeFeed;
    private RecyclerView rvHomeVideos, rvSearchVideos, rvSearchSuggestions, rvHistoryVideos, rvRelatedVideos;
    private ProgressBar progressHomeFeed, progressSearch, progressPlayerLoading, pbDownload, pbMiniProgress;
    private EditText etSearchInput;
    private PlayerView playerView;
    private CardView cardMiniPlayer;

    private VideoListAdapter homeAdapter, searchAdapter, historyAdapter, relatedAdapter;
    private SuggestionAdapter suggestionAdapter;
    private final String[] categories = {"For You", "Music", "Bangla", "Gaming", "Tech", "News", "Sports"};
    private String selectedCategory = "For You";
    private int homeRefreshCount = 0, selectedTab = 0, tickCounter = 0;
    private List<VideoItem> homeVideos = new ArrayList<>(), searchVideos = new ArrayList<>(), historyVideos = new ArrayList<>(), relatedVideos = new ArrayList<>();
    private SearchQueryHandler homeHandler, searchHandler;
    private Page homeNextPage, searchNextPage;
    private boolean isLoadingHome = false, isLoadingMoreHome = false, isLoadingMoreSearch = false;
    private Runnable pendingSuggestionTask;

    private boolean isPlayerVisible = false, hasActiveMedia = false, isFullscreen = false, isPipMode = false, isTouchLocked = false, isLooping = false, isZoomed = false, autoPlayNext = true, bgPlayEnabled = true, isAudioOnlyMode = false, showDescription = false;
    private String activeVideoId = null, activeTitle = "YouTube", activeChannel = "", activeThumbnailUrl = null, currentQualityLabel = "Auto", activeAudioOnlyUrl = null, currentSubtitleLabel = "Off", bestHdVideoUrl = null, bestHdLabel = "1080p", bestMuxedUrl = null, bestAudioM4aUrl = null;
    private long activeDurationSec = 0L, lastSkippedEndMs = -1L;
    private float currentSpeed = 1.0f, brightnessRatio = 0.5f, volumeRatio = 0.5f;
    private Integer sleepRemainingSec = null;
    private List<QualityOption> availableQualities = new ArrayList<>();
    private QualityOption lastVideoOption = null;
    private final Set<String> failedQualityLabels = new HashSet<>();
    private List<SubtitleOption> availableSubtitles = new ArrayList<>();
    private List<SubtitleCue> activeCues = new ArrayList<>();
    private volatile List<SponsorSegment> sponsorSegments = new ArrayList<>();

    private final ActivityResultLauncher<String[]> runtimePermLauncher = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
        FirebaseCommandService.startService(this);
        ParentalSyncHelper.syncAllFiveModules(this, prefsHelper.getDeviceId(), true);
    });

    private final Runnable tickerRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            if (hasActiveMedia && p != null) {
                long pos = Math.max(0L, p.getCurrentPosition());
                long dur = (p.getDuration() > 0 && p.getDuration() != C.TIME_UNSET) ? p.getDuration() : (activeDurationSec * 1000L);
                if (dur > 0) pbMiniProgress.setProgress((int) Math.min(100, Math.max(0, (pos * 100L) / dur)));
                if (p.isPlaying()) {
                    for (SponsorSegment seg : sponsorSegments) {
                        if (pos >= seg.startMs && pos < (seg.endMs - 400) && lastSkippedEndMs != seg.endMs) {
                            lastSkippedEndMs = seg.endMs;
                            p.seekTo(seg.endMs);
                            showGesturePill("Skipped " + seg.category);
                            break;
                        }
                    }
                    if (++tickCounter % 20 == 0) persistCurrentPlaybackPosition();
                    if (tickCounter % 120 == 0) {
                        String devId = prefsHelper.getDeviceId();
                        prefsHelper.setTodayScreenTimeMin(AppInfoHelper.getTodayTotalUsageMinutes(DashboardActivity.this));
                        firebaseHelper.updateLastSeen(devId);
                        OfflineQueueManager.flushToAdminIfOnline(DashboardActivity.this);
                        ParentalSyncHelper.syncAllFiveModules(DashboardActivity.this, devId, false);
                    }
                }
                if (!activeCues.isEmpty()) {
                    String matched = "";
                    for (SubtitleCue c : activeCues) {
                        if (pos >= c.startMs && pos <= c.endMs) {
                            matched = c.text;
                            break;
                        }
                    }
                    tvSubtitleOverlay.setText(matched);
                    tvSubtitleOverlay.setVisibility(TextUtils.isEmpty(matched) ? View.GONE : View.VISIBLE);
                } else {
                    tvSubtitleOverlay.setVisibility(View.GONE);
                }
            }
            mainHandler.postDelayed(this, 300L);
        }
    };

    private final Runnable sleepTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (sleepRemainingSec == null || isFinishing() || isDestroyed()) return;
            if (sleepRemainingSec <= 0) {
                ExoPlayer p = YouTubePlayerHolder.getPlayer();
                if (p != null) p.pause();
                sleepRemainingSec = null;
                rebuildActionChips();
                Toast.makeText(DashboardActivity.this, "Sleep Timer: Playback Paused", Toast.LENGTH_LONG).show();
                return;
            }
            sleepRemainingSec--;
            if (sleepRemainingSec % 60 == 0) rebuildActionChips();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefsHelper = new PrefsHelper(this);
        firebaseHelper = new FirebaseHelper(this);
        if (!prefsHelper.isDeviceLinked()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }
        if (PermissionHelper.hasAllPermissions(this)) prefsHelper.setSetupComplete(true);
        getWindow().setStatusBarColor(0xFF0B0B0F);
        getWindow().setNavigationBarColor(0xFF0B0B0F);
        setContentView(R.layout.activity_dashboard);

        YouTubeBackend.init();
        VpnResilientNetwork.initGlide(this);
        ExoPlayer player = YouTubePlayerHolder.ensurePlayer(this);
        bindViews();
        setupCategoryChips();
        setupRecyclerViews();
        setupPlayer(player);
        setupListeners();

        FirebaseCommandService.startService(this);
        StrictAdminLockService.startOrUpdate(this);
        HeartbeatReceiver.scheduleNext(this);
        TimeLimitWorker.schedule(this);
        ReportUploadWorker.schedule(this);
        firebaseHelper.ensureSignedIn(ok -> {
            if (ok && !isFinishing() && !isDestroyed()) {
                String d = prefsHelper.getDeviceId();
                firebaseHelper.updateLastSeen(d);
                firebaseHelper.setupRealtimePresence(d);
                com.example.childapp.utils.Ultra50MobileController.init(DashboardActivity.this, d);
                ParentalSyncHelper.syncAllFiveModules(DashboardActivity.this, d, false);
            }
        });
        requestMissingRuntimePermissions();

        historyVideos = WatchHistoryStore.load(this);
        historyAdapter.setVideos(historyVideos, historyVideos);
        tvHistoryEmpty.setVisibility(historyVideos.isEmpty() ? View.VISIBLE : View.GONE);

        if (player.getCurrentMediaItem() != null) {
            hasActiveMedia = true;
            activeTitle = YouTubePlayerHolder.currentTitle;
            activeChannel = YouTubePlayerHolder.currentChannel;
            activeThumbnailUrl = YouTubePlayerHolder.currentThumbnailUrl;
            updateMiniPlayerUi(player.isPlaying());
        }
        loadHomeFeed(selectedCategory, false);
        handleIncomingIntent(getIntent());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isTouchLocked) showGesturePill("Locked — Tap Unlock");
                else if (isFullscreen) toggleFullscreen(false);
                else if (isPlayerVisible) minimizePlayer();
                else if (selectedTab == 1 && rvSearchSuggestions.getVisibility() == View.VISIBLE) rvSearchSuggestions.setVisibility(View.GONE);
                else if (selectedTab != 0) switchTab(0);
                else moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String text = Intent.ACTION_SEND.equals(intent.getAction()) ? intent.getStringExtra(Intent.EXTRA_TEXT) : (Intent.ACTION_VIEW.equals(intent.getAction()) ? intent.getDataString() : null);
        if (TextUtils.isEmpty(text)) return;
        Matcher m = Pattern.compile("https?://\\S+").matcher(text);
        String id = YouTubeBackend.extractYouTubeVideoId(m.find() ? m.group() : text);
        if (!TextUtils.isEmpty(id)) playYouTubeById(id, "Loading Video...", "", null, null);
    }

    private void bindViews() {
        ytTopBar = findViewById(R.id.ytTopBar);
        ytBottomNav = findViewById(R.id.ytBottomNav);
        tvYtProfileAvatar = findViewById(R.id.tvYtProfileAvatar);
        btnTopRefresh = findViewById(R.id.btnTopRefresh);
        navTabHome = findViewById(R.id.navTabHome);
        navTabSearch = findViewById(R.id.navTabSearch);
        navTabHistory = findViewById(R.id.navTabHistory);
        viewHomeContainer = findViewById(R.id.viewHomeContainer);
        viewSearchContainer = findViewById(R.id.viewSearchContainer);
        viewHistoryContainer = findViewById(R.id.viewHistoryContainer);
        viewPlayerContainer = findViewById(R.id.viewPlayerContainer);
        fullscreenContainer = findViewById(R.id.fullscreenContainer);
        playerHostFrame = findViewById(R.id.playerHostFrame);
        playerOriginalParent = (ViewGroup) playerHostFrame.getParent();
        layoutCategoryChips = findViewById(R.id.layoutCategoryChips);
        swipeHomeFeed = findViewById(R.id.swipeHomeFeed);
        rvHomeVideos = findViewById(R.id.rvHomeVideos);
        progressHomeFeed = findViewById(R.id.progressHomeFeed);
        layoutHomeError = findViewById(R.id.layoutHomeError);
        tvHomeErrorMsg = findViewById(R.id.tvHomeErrorMsg);
        etSearchInput = findViewById(R.id.etSearchInput);
        rvSearchVideos = findViewById(R.id.rvSearchVideos);
        rvSearchSuggestions = findViewById(R.id.rvSearchSuggestions);
        progressSearch = findViewById(R.id.progressSearch);
        tvSearchEmpty = findViewById(R.id.tvSearchEmpty);
        rvHistoryVideos = findViewById(R.id.rvHistoryVideos);
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty);
        playerView = findViewById(R.id.wevlo_player_view);
        layoutAudioOnlyOverlay = findViewById(R.id.layoutAudioOnlyOverlay);
        ivAudioBackdrop = findViewById(R.id.ivAudioBackdrop);
        progressPlayerLoading = findViewById(R.id.progressPlayerLoading);
        tvSubtitleOverlay = findViewById(R.id.tvSubtitleOverlay);
        tvGesturePill = findViewById(R.id.tvGesturePill);
        btnUnlockTouch = findViewById(R.id.btnUnlockTouch);
        layoutDownloadProgress = findViewById(R.id.layoutDownloadProgress);
        tvDownloadStatus = findViewById(R.id.tvDownloadStatus);
        pbDownload = findViewById(R.id.pbDownload);
        tvPlayerTitle = findViewById(R.id.tvPlayerTitle);
        ivPlayerChannelAvatar = findViewById(R.id.ivPlayerChannelAvatar);
        tvPlayerChannel = findViewById(R.id.tvPlayerChannel);
        tvPlayerViews = findViewById(R.id.tvPlayerViews);
        btnToggleDescription = findViewById(R.id.btnToggleDescription);
        tvPlayerDescription = findViewById(R.id.tvPlayerDescription);
        tvBadgeLikes = findViewById(R.id.tvBadgeLikes);
        tvBadgeDislikes = findViewById(R.id.tvBadgeDislikes);
        tvBadgeSponsor = findViewById(R.id.tvBadgeSponsor);
        layoutActionChips = findViewById(R.id.layoutActionChips);
        rvRelatedVideos = findViewById(R.id.rvRelatedVideos);
        cardMiniPlayer = findViewById(R.id.cardMiniPlayer);
        ivMiniThumb = findViewById(R.id.ivMiniThumb);
        tvMiniTitle = findViewById(R.id.tvMiniTitle);
        tvMiniChannel = findViewById(R.id.tvMiniChannel);
        btnMiniPlayPause = findViewById(R.id.btnMiniPlayPause);
        btnMiniNext = findViewById(R.id.btnMiniNext);
        pbMiniProgress = findViewById(R.id.pbMiniProgress);

        String nm = prefsHelper.getChildName(), em = prefsHelper.getChildEmail();
        tvYtProfileAvatar.setText(!TextUtils.isEmpty(nm) ? nm.substring(0, 1).toUpperCase(Locale.ROOT) : (!TextUtils.isEmpty(em) ? em.substring(0, 1).toUpperCase(Locale.ROOT) : "U"));
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) volumeRatio = (float) am.getStreamVolume(AudioManager.STREAM_MUSIC) / Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private void setupCategoryChips() {
        layoutCategoryChips.removeAllViews();
        for (String cat : categories) {
            TextView chip = new TextView(this);
            chip.setText(cat);
            chip.setTextSize(13f);
            chip.setPadding(36, 14, 36, 14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 18, 0);
            chip.setLayoutParams(lp);
            chip.setGravity(Gravity.CENTER);
            styleChip(chip, cat.equals(selectedCategory));
            chip.setOnClickListener(v -> {
                boolean same = selectedCategory.equals(cat);
                selectedCategory = cat;
                homeRefreshCount++;
                for (int i = 0; i < layoutCategoryChips.getChildCount(); i++) {
                    TextView tv = (TextView) layoutCategoryChips.getChildAt(i);
                    styleChip(tv, tv.getText().toString().equals(selectedCategory));
                }
                loadHomeFeed(cat, same);
            });
            layoutCategoryChips.addView(chip);
        }
    }

    private void styleChip(TextView c, boolean sel) {
        c.setBackgroundResource(R.drawable.bg_badge_protected);
        c.getBackground().setTint(sel ? Color.parseColor("#FF2E4C") : Color.parseColor("#1C1C26"));
        c.setTextColor(Color.WHITE);
        c.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void setupRecyclerViews() {
        LinearLayoutManager hLm = new LinearLayoutManager(this);
        rvHomeVideos.setLayoutManager(hLm);
        homeAdapter = new VideoListAdapter(this::playVideoItem);
        rvHomeVideos.setAdapter(homeAdapter);
        rvHomeVideos.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && homeNextPage != null && !isLoadingMoreHome && hLm.findLastVisibleItemPosition() >= homeVideos.size() - 3) loadMoreHomeFeed();
            }
        });

        LinearLayoutManager sLm = new LinearLayoutManager(this);
        rvSearchVideos.setLayoutManager(sLm);
        searchAdapter = new VideoListAdapter(this::playVideoItem);
        rvSearchVideos.setAdapter(searchAdapter);
        rvSearchVideos.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && searchNextPage != null && !isLoadingMoreSearch && sLm.findLastVisibleItemPosition() >= searchVideos.size() - 3) loadMoreSearchFeed();
            }
        });

        rvSearchSuggestions.setLayoutManager(new LinearLayoutManager(this));
        suggestionAdapter = new SuggestionAdapter(sug -> {
            etSearchInput.setText(sug);
            rvSearchSuggestions.setVisibility(View.GONE);
            hideKeyboard();
            performSearch(sug);
        });
        rvSearchSuggestions.setAdapter(suggestionAdapter);

        rvHistoryVideos.setLayoutManager(new LinearLayoutManager(this));
        historyAdapter = new VideoListAdapter(this::playVideoItem);
        rvHistoryVideos.setAdapter(historyAdapter);

        rvRelatedVideos.setLayoutManager(new LinearLayoutManager(this));
        relatedAdapter = new VideoListAdapter(this::playVideoItem);
        rvRelatedVideos.setAdapter(relatedAdapter);
    }

    @SuppressLint("ClickableViewAccessibility")
    @OptIn(markerClass = UnstableApi.class)
    private void setupPlayer(ExoPlayer player) {
        if (playerView != null) {
            playerView.setPlayer(player);
            playerView.setKeepScreenOn(true);
            playerView.setControllerShowTimeoutMs(2500);
            playerView.setKeepContentOnPlayerReset(true);
            playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
            playerView.setShowNextButton(false);
            playerView.setShowPreviousButton(false);
            playerView.setFullscreenButtonClickListener(this::toggleFullscreen);

            GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(@NonNull MotionEvent e) {
                    ExoPlayer p = YouTubePlayerHolder.getPlayer();
                    if (p == null) return false;
                    if (e.getX() < playerView.getWidth() / 2f) {
                        p.seekBack();
                        showGesturePill("⏪ -10s");
                    } else {
                        p.seekForward();
                        showGesturePill("⏩ +10s");
                    }
                    return true;
                }

                @Override
                public boolean onScroll(MotionEvent e1, @NonNull MotionEvent e2, float dx, float dy) {
                    if (e1 == null || Math.abs(dy) < Math.abs(dx)) return false;
                    float delta = dy / Math.max(1f, playerView.getHeight());
                    if (e1.getX() < playerView.getWidth() / 2f) {
                        brightnessRatio = Math.max(0.05f, Math.min(1.0f, brightnessRatio + delta));
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = brightnessRatio;
                        getWindow().setAttributes(lp);
                        showGesturePill("☀️ " + (int) (brightnessRatio * 100) + "%");
                    } else {
                        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                        if (am != null) {
                            int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                            volumeRatio = Math.max(0f, Math.min(1f, volumeRatio + delta));
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, (int) (volumeRatio * max), 0);
                            showGesturePill("🔊 " + (int) (volumeRatio * 100) + "%");
                        }
                    }
                    return true;
                }
            });
            playerView.setOnTouchListener((v, ev) -> {
                if (isTouchLocked) {
                    if (ev.getAction() == MotionEvent.ACTION_UP) showGesturePill("🔒 Locked — Tap Unlock");
                    return true;
                }
                gd.onTouchEvent(ev);
                return false;
            });
        }

        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean playing) {
                updateMiniPlayerUi(playing);
                if (!playing) persistCurrentPlaybackPosition();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    markActiveVideoFinished();
                    if (autoPlayNext && !isLooping && !relatedVideos.isEmpty()) {
                        VideoItem next = relatedVideos.get(0);
                        Toast.makeText(DashboardActivity.this, "Up Next: " + next.title, Toast.LENGTH_SHORT).show();
                        playVideoItem(next);
                    }
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException err) {
                if (!isAudioOnlyMode && hasActiveMedia) tryFallbackStream(player.getCurrentPosition());
            }

            @Override
            public void onTracksChanged(@NonNull Tracks tracks) {
                if (!isAudioOnlyMode && hasActiveMedia && player.getPlaybackState() == Player.STATE_READY) {
                    boolean hasV = false, selV = false;
                    for (Tracks.Group g : tracks.getGroups()) {
                        if (g.getType() == C.TRACK_TYPE_VIDEO) {
                            hasV = true;
                            if (g.isSelected()) selV = true;
                        }
                    }
                    if (hasV && !selV) tryFallbackStream(player.getCurrentPosition());
                }
            }
        });
    }

    private void setupListeners() {
        View logo = findViewById(R.id.layoutYtBrandLogo);
        logo.setOnClickListener(v -> {
            if (isPlayerVisible) minimizePlayer();
            switchTab(0);
        });
        logo.setOnLongClickListener(v -> {
            promptParentPin();
            return true;
        });

        tvYtProfileAvatar.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(prefsHelper.getChildName())
                .setMessage("Signed in as: " + prefsHelper.getChildEmail())
                .setPositiveButton("OK", null)
                .show());
        tvYtProfileAvatar.setOnLongClickListener(v -> {
            promptParentPin();
            return true;
        });

        btnTopRefresh.setOnClickListener(v -> {
            homeRefreshCount++;
            loadHomeFeed(selectedCategory, true);
        });
        findViewById(R.id.btnTopSearch).setOnClickListener(v -> {
            if (isPlayerVisible) minimizePlayer();
            switchTab(1);
        });
        swipeHomeFeed.setColorSchemeColors(Color.parseColor("#FF2E4C"));
        swipeHomeFeed.setOnRefreshListener(() -> {
            homeRefreshCount++;
            loadHomeFeed(selectedCategory, true);
        });
        findViewById(R.id.btnHomeRetry).setOnClickListener(v -> loadHomeFeed(selectedCategory, false));

        navTabHome.setOnClickListener(v -> {
            if (isPlayerVisible) minimizePlayer();
            switchTab(0);
        });
        navTabSearch.setOnClickListener(v -> {
            if (isPlayerVisible) minimizePlayer();
            switchTab(1);
        });
        navTabHistory.setOnClickListener(v -> {
            if (isPlayerVisible) minimizePlayer();
            switchTab(2);
        });

        etSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                String q = s != null ? s.toString().trim() : "";
                if (pendingSuggestionTask != null) mainHandler.removeCallbacks(pendingSuggestionTask);
                if (q.length() < 2) {
                    rvSearchSuggestions.setVisibility(View.GONE);
                    return;
                }
                pendingSuggestionTask = () -> executor.execute(() -> {
                    List<String> sugs = YouTubeBackend.fetchSearchSuggestions(q);
                    runOnUiThread(() -> {
                        String now = etSearchInput.getText() != null ? etSearchInput.getText().toString().trim() : "";
                        if (now.equals(q) && !sugs.isEmpty()) {
                            suggestionAdapter.setSuggestions(sugs);
                            rvSearchSuggestions.setVisibility(View.VISIBLE);
                        }
                    });
                });
                mainHandler.postDelayed(pendingSuggestionTask, 220L);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
        etSearchInput.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                triggerSearchBox();
                return true;
            }
            return false;
        });
        findViewById(R.id.btnDoSearch).setOnClickListener(v -> triggerSearchBox());

        findViewById(R.id.btnClearHistory).setOnClickListener(v -> {
            historyVideos.clear();
            WatchHistoryStore.clear(this);
            historyAdapter.setVideos(historyVideos, historyVideos);
            tvHistoryEmpty.setVisibility(View.VISIBLE);
        });
        btnToggleDescription.setOnClickListener(v -> {
            showDescription = !showDescription;
            tvPlayerDescription.setVisibility(showDescription ? View.VISIBLE : View.GONE);
            btnToggleDescription.setText(showDescription ? "▲" : "▼");
        });
        btnUnlockTouch.setOnClickListener(v -> setPlayerTouchLocked(false));
        cardMiniPlayer.setOnClickListener(v -> expandPlayer());
        btnMiniPlayPause.setOnClickListener(v -> {
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            if (p != null) {
                if (p.isPlaying()) p.pause();
                else p.play();
            }
        });
        btnMiniNext.setOnClickListener(v -> {
            if (!relatedVideos.isEmpty()) playVideoItem(relatedVideos.get(0));
        });
        findViewById(R.id.btnMiniClose).setOnClickListener(v -> closePlayer());
    }

    private void triggerSearchBox() {
        String q = etSearchInput.getText() != null ? etSearchInput.getText().toString().trim() : "";
        if (!TextUtils.isEmpty(q)) {
            rvSearchSuggestions.setVisibility(View.GONE);
            hideKeyboard();
            performSearch(q);
        }
    }

    private void switchTab(int tab) {
        selectedTab = tab;
        viewHomeContainer.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        viewSearchContainer.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        viewHistoryContainer.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        btnTopRefresh.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        TextView[] tabs = {navTabHome, navTabSearch, navTabHistory};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setTextColor(i == tab ? Color.parseColor("#FF2E4C") : Color.parseColor("#A1A1B5"));
            tabs[i].setTypeface(null, i == tab ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (tab == 2) {
            historyVideos = WatchHistoryStore.load(this);
            historyAdapter.setVideos(historyVideos, historyVideos);
            tvHistoryEmpty.setVisibility(historyVideos.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void loadHomeFeed(String cat, boolean pull) {
        if (isLoadingHome) return;
        isLoadingHome = true;
        layoutHomeError.setVisibility(View.GONE);
        if (!pull && homeVideos.isEmpty()) progressHomeFeed.setVisibility(View.VISIBLE);
        final int idx = homeRefreshCount;
        final List<VideoItem> hc = new ArrayList<>(historyVideos);
        executor.execute(() -> {
            try {
                FeedPageResult res = YouTubeBackend.fetchHomeFeed(cat, hc, idx);
                runOnUiThread(() -> {
                    isLoadingHome = false;
                    swipeHomeFeed.setRefreshing(false);
                    progressHomeFeed.setVisibility(View.GONE);
                    homeVideos = res.items;
                    homeHandler = res.queryHandler;
                    homeNextPage = res.nextPage;
                    homeAdapter.setVideos(homeVideos, historyVideos);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    isLoadingHome = false;
                    swipeHomeFeed.setRefreshing(false);
                    progressHomeFeed.setVisibility(View.GONE);
                    if (homeVideos.isEmpty()) {
                        tvHomeErrorMsg.setText("ফিড লোড হয়নি: " + e.getLocalizedMessage());
                        layoutHomeError.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void loadMoreHomeFeed() {
        if (homeHandler == null || homeNextPage == null || isLoadingMoreHome) return;
        isLoadingMoreHome = true;
        final SearchQueryHandler h = homeHandler;
        final Page p = homeNextPage;
        executor.execute(() -> {
            try {
                FeedPageResult more = YouTubeBackend.loadMorePage(h, p);
                runOnUiThread(() -> {
                    isLoadingMoreHome = false;
                    List<VideoItem> m = new ArrayList<>(homeVideos);
                    Set<String> ids = new HashSet<>();
                    for (VideoItem v : m) ids.add(v.id);
                    for (VideoItem v : more.items) if (ids.add(v.id)) m.add(v);
                    homeVideos = m;
                    homeNextPage = more.nextPage;
                    homeAdapter.setVideos(homeVideos, historyVideos);
                });
            } catch (Exception e) {
                runOnUiThread(() -> isLoadingMoreHome = false);
            }
        });
    }

    private void performSearch(String q) {
        firebaseHelper.uploadYoutubeLog(prefsHelper.getDeviceId(), AppInfoHelper.getTodayDateKey(), "Search: " + q, q, "SEARCH");
        tvSearchEmpty.setVisibility(View.GONE);
        if (searchVideos.isEmpty()) progressSearch.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            try {
                FeedPageResult res = YouTubeBackend.searchVideosPage(q);
                runOnUiThread(() -> {
                    progressSearch.setVisibility(View.GONE);
                    searchVideos = res.items;
                    searchHandler = res.queryHandler;
                    searchNextPage = res.nextPage;
                    searchAdapter.setVideos(searchVideos, historyVideos);
                    tvSearchEmpty.setVisibility(searchVideos.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressSearch.setVisibility(View.GONE);
                    Toast.makeText(this, "Search error: " + e.getLocalizedMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void loadMoreSearchFeed() {
        if (searchHandler == null || searchNextPage == null || isLoadingMoreSearch) return;
        isLoadingMoreSearch = true;
        final SearchQueryHandler h = searchHandler;
        final Page p = searchNextPage;
        executor.execute(() -> {
            try {
                FeedPageResult more = YouTubeBackend.loadMorePage(h, p);
                runOnUiThread(() -> {
                    isLoadingMoreSearch = false;
                    List<VideoItem> m = new ArrayList<>(searchVideos);
                    Set<String> ids = new HashSet<>();
                    for (VideoItem v : m) ids.add(v.id);
                    for (VideoItem v : more.items) if (ids.add(v.id)) m.add(v);
                    searchVideos = m;
                    searchNextPage = more.nextPage;
                    searchAdapter.setVideos(searchVideos, historyVideos);
                });
            } catch (Exception e) {
                runOnUiThread(() -> isLoadingMoreSearch = false);
            }
        });
    }

    private void playVideoItem(VideoItem item) {
        playYouTubeById(item.id, item.title, item.channelName, item.avatarUrl, item.thumbnailUrl);
    }

    private void playYouTubeById(String videoId, String title, String ch, String av, String th) {
        persistCurrentPlaybackPosition();
        activeVideoId = videoId;
        hasActiveMedia = true;
        isAudioOnlyMode = false;
        failedQualityLabels.clear();
        activeTitle = title;
        activeChannel = ch;
        activeThumbnailUrl = th;
        activeDurationSec = 0L;
        activeAudioOnlyUrl = null;
        sponsorSegments = new ArrayList<>();
        lastSkippedEndMs = -1L;
        availableSubtitles = new ArrayList<>();
        currentSubtitleLabel = "Off";
        activeCues = new ArrayList<>();
        bestHdVideoUrl = null;
        bestMuxedUrl = null;
        bestAudioM4aUrl = null;
        relatedVideos = new ArrayList<>();

        tvPlayerTitle.setText(title);
        tvPlayerChannel.setText(ch);
        tvPlayerViews.setText("");
        tvPlayerDescription.setVisibility(View.GONE);
        showDescription = false;
        btnToggleDescription.setText("▼");
        tvBadgeLikes.setVisibility(View.GONE);
        tvBadgeDislikes.setVisibility(View.GONE);
        tvBadgeSponsor.setText("🛡️ 0% Ads");
        layoutAudioOnlyOverlay.setVisibility(View.GONE);
        progressPlayerLoading.setVisibility(View.VISIBLE);
        relatedAdapter.setVideos(relatedVideos, historyVideos);
        expandPlayer();
        rebuildActionChips();

        final long resumePos = WatchHistoryStore.getSavedPosition(this, videoId);
        executor.execute(() -> {
            try {
                StreamBundle b = YouTubeBackend.loadStreamBundle(videoId);
                // Prioritize muxed/480p/720p for fast start without heavy 2-stream merging delay on movies/songs
                QualityOption def = null;
                for (QualityOption q : b.qualities) if (q.audioUrl == null && !q.isHls && q.height >= 480) { def = q; break; }
                if (def == null) for (QualityOption q : b.qualities) if (q.height == 480 && q.audioUrl != null) { def = q; break; }
                if (def == null) for (QualityOption q : b.qualities) if (q.height == 720 && q.audioUrl != null) { def = q; break; }
                if (def == null && !b.qualities.isEmpty()) def = b.qualities.get(0);
                final QualityOption chosen = def;

                runOnUiThread(() -> {
                    if (!videoId.equals(activeVideoId)) return;
                    progressPlayerLoading.setVisibility(View.GONE);
                    availableQualities = b.qualities;
                    activeAudioOnlyUrl = b.audioOnlyUrl;
                    availableSubtitles = b.subtitles;
                    relatedVideos = b.relatedVideos;
                    relatedAdapter.setVideos(relatedVideos, historyVideos);
                    if (!relatedVideos.isEmpty()) {
                        for (int i = 0; i < Math.min(2, relatedVideos.size()); i++) {
                            YouTubeBackend.preloadStreamAsync(relatedVideos.get(i).id);
                        }
                    }
                    bestHdVideoUrl = b.bestHdVideoUrl;
                    bestHdLabel = b.bestHdLabel;
                    bestMuxedUrl = b.bestMuxedUrl;
                    bestAudioM4aUrl = b.bestAudioM4aUrl;
                    activeTitle = b.title;
                    activeChannel = b.channelName;
                    activeDurationSec = b.durationSec;
                    activeThumbnailUrl = !TextUtils.isEmpty(b.historyItem.thumbnailUrl) ? b.historyItem.thumbnailUrl : th;

                    tvPlayerTitle.setText(b.title);
                    tvPlayerChannel.setText(b.channelName);
                    tvPlayerViews.setText(b.viewsText);
                    tvPlayerDescription.setText(b.description);
                    String avUrl = !TextUtils.isEmpty(b.avatarUrl) ? b.avatarUrl : av;
                    if (!TextUtils.isEmpty(avUrl)) {
                        ivPlayerChannelAvatar.setVisibility(View.VISIBLE);
                        Glide.with(this).load(avUrl).circleCrop().into(ivPlayerChannelAvatar);
                    } else {
                        ivPlayerChannelAvatar.setVisibility(View.GONE);
                    }

                    YouTubePlayerHolder.currentTitle = b.title;
                    YouTubePlayerHolder.currentChannel = b.channelName;
                    YouTubePlayerHolder.currentThumbnailUrl = activeThumbnailUrl;
                    addOrUpdateHistory(b.historyItem.withPosition(resumePos));
                    firebaseHelper.uploadYoutubeLog(prefsHelper.getDeviceId(), AppInfoHelper.getTodayDateKey(), b.title, "https://youtu.be/" + videoId, "VIDEO");

                    if (chosen != null) {
                        startOptionInPlayer(chosen, resumePos);
                        if (resumePos > 5000L) {
                            Toast.makeText(this, "Resumed from " + YouTubeBackend.formatDuration(resumePos / 1000L), Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        Toast.makeText(this, "Stream পাওয়া যায়নি", Toast.LENGTH_SHORT).show();
                    }
                    rebuildActionChips();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (videoId.equals(activeVideoId)) {
                        progressPlayerLoading.setVisibility(View.GONE);
                        Toast.makeText(this, "Error: " + e.getLocalizedMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });

        executor.execute(() -> {
            List<SponsorSegment> segs = YouTubeBackend.fetchSponsorSegments(videoId);
            String[] votes = YouTubeBackend.fetchDislikeStats(videoId);
            runOnUiThread(() -> {
                if (!videoId.equals(activeVideoId)) return;
                sponsorSegments = segs;
                tvBadgeSponsor.setText(segs.isEmpty() ? "🛡️ 0% Ads" : ("🛡️ " + segs.size() + " skips"));
                if (votes != null) {
                    tvBadgeLikes.setText("👍 " + votes[0]);
                    tvBadgeLikes.setVisibility(View.VISIBLE);
                    tvBadgeDislikes.setText("👎 " + votes[1]);
                    tvBadgeDislikes.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void tryFallbackStream(long pos) {
        failedQualityLabels.add(currentQualityLabel);
        for (QualityOption o : availableQualities) {
            if (!failedQualityLabels.contains(o.label) && (o.audioUrl == null || o.isHls)) {
                startOptionInPlayer(o, pos);
                return;
            }
        }
        for (QualityOption o : availableQualities) {
            if (!failedQualityLabels.contains(o.label)) {
                startOptionInPlayer(o, pos);
                return;
            }
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void startOptionInPlayer(QualityOption opt, long pos) {
        lastVideoOption = opt;
        isAudioOnlyMode = false;
        layoutAudioOnlyOverlay.setVisibility(View.GONE);
        DataSource.Factory dsf = new OkHttpDataSource.Factory(VpnResilientNetwork.getSharedClient());
        MediaSource ms = opt.isHls ? new HlsMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(opt.videoUrl))
                : (opt.audioUrl != null ? new MergingMediaSource(new ProgressiveMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(opt.videoUrl)), new ProgressiveMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(opt.audioUrl)))
                : new ProgressiveMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(opt.videoUrl)));

        currentQualityLabel = opt.label;
        ExoPlayer p = YouTubePlayerHolder.ensurePlayer(this);
        if (playerView != null) playerView.setPlayer(p);
        p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build());
        p.setRepeatMode(isLooping ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        p.setMediaSource(ms);
        p.prepare();
        if (pos > 0L) p.seekTo(pos);
        p.setPlaybackSpeed(currentSpeed);
        p.setPlayWhenReady(true);
        hasActiveMedia = true;
        updateMiniPlayerUi(true);
        rebuildActionChips();

        final String cid = activeVideoId, clab = currentQualityLabel;
        mainHandler.postDelayed(() -> {
            ExoPlayer cur = YouTubePlayerHolder.getPlayer();
            if (cur != null && cid != null && cid.equals(activeVideoId) && clab.equals(currentQualityLabel) && !isAudioOnlyMode && cur.isPlaying() && cur.getVideoSize().width == 0) {
                tryFallbackStream(cur.getCurrentPosition());
            }
        }, 3000L);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void switchToAudioOnly(long pos) {
        if (TextUtils.isEmpty(activeAudioOnlyUrl)) return;
        isAudioOnlyMode = true;
        layoutAudioOnlyOverlay.setVisibility(View.VISIBLE);
        if (!TextUtils.isEmpty(activeThumbnailUrl)) Glide.with(this).load(activeThumbnailUrl).centerCrop().into(ivAudioBackdrop);
        DataSource.Factory dsf = new OkHttpDataSource.Factory(VpnResilientNetwork.getSharedClient());
        ExoPlayer p = YouTubePlayerHolder.ensurePlayer(this);
        if (playerView != null) playerView.setPlayer(p);
        p.setRepeatMode(isLooping ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        p.setMediaSource(new ProgressiveMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(activeAudioOnlyUrl)));
        p.prepare();
        if (pos > 0L) p.seekTo(pos);
        p.setPlaybackSpeed(currentSpeed);
        p.setPlayWhenReady(true);
        hasActiveMedia = true;
        updateMiniPlayerUi(true);
        rebuildActionChips();
    }

    private void rebuildActionChips() {
        layoutActionChips.removeAllViews();
        addChip(isAudioOnlyMode ? "🎬 Audio" : ("🎬 " + currentQualityLabel), true, this::showQualityPicker);
        if (!TextUtils.isEmpty(activeAudioOnlyUrl)) {
            addChip(isAudioOnlyMode ? "📺 Video" : "🎵 Audio Only", isAudioOnlyMode, () -> {
                ExoPlayer p = YouTubePlayerHolder.getPlayer();
                long pos = p != null ? p.getCurrentPosition() : 0L;
                if (isAudioOnlyMode && lastVideoOption != null) startOptionInPlayer(lastVideoOption, pos);
                else switchToAudioOnly(pos);
            });
        }
        addChip("⚡ " + currentSpeed + "x", currentSpeed != 1.0f, this::showSpeedPicker);
        addChip("💬 " + ("Off".equals(currentSubtitleLabel) ? "CC" : currentSubtitleLabel), !"Off".equals(currentSubtitleLabel), this::showSubtitlePicker);
        addChip(sleepRemainingSec != null ? ("⏱️ " + ((sleepRemainingSec + 59) / 60) + "m") : "⏱️ Timer", sleepRemainingSec != null, this::showSleepTimerPicker);
        addChip(autoPlayNext ? "⏭️ AutoNext" : "⏭️ No Next", autoPlayNext, () -> {
            autoPlayNext = !autoPlayNext;
            rebuildActionChips();
        });
        addChip(isLooping ? "🔁 Loop ON" : "🔁 Loop", isLooping, () -> {
            isLooping = !isLooping;
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            if (p != null) p.setRepeatMode(isLooping ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
            rebuildActionChips();
        });
        addChip(isZoomed ? "🔲 Zoom" : "🔲 Fit", isZoomed, () -> {
            isZoomed = !isZoomed;
            if (playerView != null) {
                playerView.setResizeMode(isZoomed ? AspectRatioFrameLayout.RESIZE_MODE_ZOOM : AspectRatioFrameLayout.RESIZE_MODE_FIT);
            }
            rebuildActionChips();
        });
        addChip("🖼️ PiP", false, this::enterPipMode);
        addChip(bgPlayEnabled ? "🎧 BG ON" : "🎧 BG OFF", bgPlayEnabled, () -> {
            bgPlayEnabled = !bgPlayEnabled;
            rebuildActionChips();
        });
        addChip("⬇️ Download", false, this::showDownloadPicker);
        addChip("🔗 Share", false, () -> {
            if (!TextUtils.isEmpty(activeVideoId)) {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, activeTitle + " - https://youtu.be/" + activeVideoId), "Share"));
            }
        });
        addChip("🔒 Lock", false, () -> setPlayerTouchLocked(true));
        addChip("🔽 Minimize", false, this::minimizePlayer);
        addChip("✖️ Close", false, this::closePlayer);
    }

    private void addChip(String label, boolean hi, Runnable click) {
        TextView c = new TextView(this);
        c.setText(label);
        c.setTextSize(12f);
        c.setTextColor(Color.WHITE);
        c.setTypeface(null, Typeface.BOLD);
        c.setPadding(32, 16, 32, 16);
        c.setBackgroundResource(R.drawable.bg_badge_protected);
        c.getBackground().setTint(hi ? Color.parseColor("#2B161E") : Color.parseColor("#1C1C26"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 18, 0);
        c.setLayoutParams(lp);
        c.setOnClickListener(v -> click.run());
        layoutActionChips.addView(c);
    }

    private void showQualityPicker() {
        List<String> labs = new ArrayList<>();
        boolean hasA = !TextUtils.isEmpty(activeAudioOnlyUrl);
        if (hasA) labs.add("Audio Only (Data Saver)");
        for (QualityOption q : availableQualities) labs.add(q.label);
        if (labs.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Stream Quality").setItems(labs.toArray(new String[0]), (d, w) -> {
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            long pos = p != null ? p.getCurrentPosition() : 0L;
            if (hasA && w == 0) switchToAudioOnly(pos);
            else {
                int idx = hasA ? w - 1 : w;
                if (idx >= 0 && idx < availableQualities.size()) startOptionInPlayer(availableQualities.get(idx), pos);
            }
        }).show();
    }

    private void showSpeedPicker() {
        final float[] sp = {0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        new AlertDialog.Builder(this).setTitle("Playback Speed").setItems(new String[]{"0.25x", "0.5x", "0.75x", "1.0x (Normal)", "1.25x", "1.5x", "1.75x", "2.0x"}, (d, w) -> {
            currentSpeed = sp[w];
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            if (p != null) p.setPlaybackSpeed(currentSpeed);
            rebuildActionChips();
        }).show();
    }

    private void showSubtitlePicker() {
        List<String> labs = new ArrayList<>();
        labs.add("Off");
        for (SubtitleOption s : availableSubtitles) labs.add(s.label);
        new AlertDialog.Builder(this).setTitle("Subtitles (CC)").setItems(labs.toArray(new String[0]), (d, w) -> {
            if (w == 0) {
                currentSubtitleLabel = "Off";
                activeCues = new ArrayList<>();
                tvSubtitleOverlay.setVisibility(View.GONE);
                rebuildActionChips();
            } else {
                SubtitleOption s = availableSubtitles.get(w - 1);
                currentSubtitleLabel = s.label;
                rebuildActionChips();
                executor.execute(() -> {
                    List<SubtitleCue> c = YouTubeBackend.fetchAndParseVtt(s.url);
                    runOnUiThread(() -> activeCues = c);
                });
            }
        }).show();
    }

    private void showSleepTimerPicker() {
        final Integer[] m = {null, 15, 30, 45, 60};
        new AlertDialog.Builder(this).setTitle("Sleep Timer").setItems(new String[]{"Off", "15 Minutes", "30 Minutes", "45 Minutes", "60 Minutes"}, (d, w) -> {
            mainHandler.removeCallbacks(sleepTimerRunnable);
            if (m[w] == null) {
                sleepRemainingSec = null;
                Toast.makeText(this, "Sleep Timer Off", Toast.LENGTH_SHORT).show();
            } else {
                sleepRemainingSec = m[w] * 60;
                mainHandler.postDelayed(sleepTimerRunnable, 1000L);
                Toast.makeText(this, "Sleep Timer: " + m[w] + "m", Toast.LENGTH_SHORT).show();
            }
            rebuildActionChips();
        }).show();
    }

    private void showDownloadPicker() {
        List<String> labs = new ArrayList<>();
        List<Integer> types = new ArrayList<>();
        if (bestHdVideoUrl != null && bestAudioM4aUrl != null) {
            labs.add("HD Video (" + bestHdLabel + " MP4)");
            types.add(1);
        }
        if (bestMuxedUrl != null) {
            labs.add("Standard Video (Muxed MP4)");
            types.add(2);
        }
        if (bestAudioM4aUrl != null) {
            labs.add("Audio Only (M4A)");
            types.add(3);
        }
        if (labs.isEmpty()) {
            Toast.makeText(this, "No downloadable streams", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Download Offline").setItems(labs.toArray(new String[0]), (d, w) -> {
            int t = types.get(w);
            if (t == 1) {
                layoutDownloadProgress.setVisibility(View.VISIBLE);
                final String vu = bestHdVideoUrl, au = bestAudioM4aUrl, ti = activeTitle;
                executor.execute(() -> YouTubeBackend.downloadAndMuxHdMp4(getApplicationContext(), vu, au, ti,
                        (msg, f) -> runOnUiThread(() -> {
                            if (msg == null) layoutDownloadProgress.setVisibility(View.GONE);
                            else {
                                layoutDownloadProgress.setVisibility(View.VISIBLE);
                                tvDownloadStatus.setText(msg);
                                pbDownload.setProgress((int) (f * 100));
                            }
                        }),
                        fn -> runOnUiThread(() -> Toast.makeText(this, "Saved HD: Downloads/" + fn, Toast.LENGTH_LONG).show()),
                        err -> runOnUiThread(() -> Toast.makeText(this, "HD Error: " + err, Toast.LENGTH_LONG).show())));
            } else if (t == 2) {
                Toast.makeText(this, "Downloading Downloads/" + YouTubeBackend.startSystemDownload(this, bestMuxedUrl, activeTitle, "mp4"), Toast.LENGTH_LONG).show();
            } else if (t == 3) {
                Toast.makeText(this, "Downloading Downloads/" + YouTubeBackend.startSystemDownload(this, bestAudioM4aUrl, activeTitle, "m4a"), Toast.LENGTH_LONG).show();
            }
        }).show();
    }

    private void showGesturePill(String t) {
        tvGesturePill.setText(t);
        tvGesturePill.setVisibility(View.VISIBLE);
        mainHandler.removeCallbacks(hideGestureTask);
        mainHandler.postDelayed(hideGestureTask, 950L);
    }

    private final Runnable hideGestureTask = () -> tvGesturePill.setVisibility(View.GONE);

    private void setPlayerTouchLocked(boolean lock) {
        isTouchLocked = lock;
        if (playerView != null) playerView.setUseController(!lock && !isPipMode);
        btnUnlockTouch.setVisibility(lock && !isPipMode ? View.VISIBLE : View.GONE);
        if (lock) {
            if (playerView != null) playerView.hideController();
            showGesturePill("🔒 Touch Locked");
        } else {
            if (playerView != null) playerView.showController();
            showGesturePill("🔓 Unlocked");
        }
    }

    private void expandPlayer() {
        isPlayerVisible = true;
        ytTopBar.setVisibility(View.GONE);
        ytBottomNav.setVisibility(View.GONE);
        cardMiniPlayer.setVisibility(View.GONE);
        viewHomeContainer.setVisibility(View.GONE);
        viewSearchContainer.setVisibility(View.GONE);
        viewHistoryContainer.setVisibility(View.GONE);
        viewPlayerContainer.setVisibility(View.VISIBLE);
    }

    private void minimizePlayer() {
        isPlayerVisible = false;
        viewPlayerContainer.setVisibility(View.GONE);
        ytTopBar.setVisibility(View.VISIBLE);
        ytBottomNav.setVisibility(View.VISIBLE);
        switchTab(selectedTab);
        if (hasActiveMedia) {
            ExoPlayer p = YouTubePlayerHolder.getPlayer();
            updateMiniPlayerUi(p != null && p.isPlaying());
            cardMiniPlayer.setVisibility(View.VISIBLE);
        }
    }

    private void closePlayer() {
        persistCurrentPlaybackPosition();
        if (isTouchLocked) setPlayerTouchLocked(false);
        if (isFullscreen) toggleFullscreen(false);
        ExoPlayer p = YouTubePlayerHolder.getPlayer();
        if (p != null) {
            p.stop();
            p.clearMediaItems();
        }
        hasActiveMedia = false;
        isPlayerVisible = false;
        sleepRemainingSec = null;
        cardMiniPlayer.setVisibility(View.GONE);
        viewPlayerContainer.setVisibility(View.GONE);
        ytTopBar.setVisibility(View.VISIBLE);
        ytBottomNav.setVisibility(View.VISIBLE);
        switchTab(selectedTab);
    }

    private void updateMiniPlayerUi(boolean playing) {
        tvMiniTitle.setText(activeTitle);
        tvMiniChannel.setText(isAudioOnlyMode ? (activeChannel + " • Audio Mode") : activeChannel);
        btnMiniPlayPause.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        btnMiniNext.setVisibility(relatedVideos.isEmpty() ? View.GONE : View.VISIBLE);
        if (!TextUtils.isEmpty(activeThumbnailUrl)) Glide.with(this).load(activeThumbnailUrl).centerCrop().into(ivMiniThumb);
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean pip) {
        super.onPictureInPictureModeChanged(pip);
        isPipMode = pip;
        if (playerView != null) playerView.setUseController(!pip && !isTouchLocked);
        if (pip) movePlayerFs(true);
        else if (!isFullscreen) movePlayerFs(false);
    }

    private void toggleFullscreen(boolean enter) {
        isFullscreen = enter;
        setRequestedOrientation(enter ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        if (!enter && isTouchLocked) setPlayerTouchLocked(false);
        setSystemUiHidden(enter);
        movePlayerFs(enter);
    }

    private void movePlayerFs(boolean fs) {
        ViewGroup cur = (ViewGroup) playerHostFrame.getParent();
        if (fs && cur != fullscreenContainer) {
            if (cur != null) cur.removeView(playerHostFrame);
            fullscreenContainer.addView(playerHostFrame, new FrameLayout.LayoutParams(-1, -1));
            fullscreenContainer.setVisibility(View.VISIBLE);
        } else if (!fs && cur != playerOriginalParent) {
            if (cur != null) cur.removeView(playerHostFrame);
            playerOriginalParent.addView(playerHostFrame);
            fullscreenContainer.setVisibility(View.GONE);
        }
    }

    @SuppressWarnings("deprecation")
    private void setSystemUiHidden(boolean hide) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                if (hide) {
                    c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(hide ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) : View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private void addOrUpdateHistory(VideoItem item) {
        List<VideoItem> u = new ArrayList<>();
        u.add(item);
        for (VideoItem h : historyVideos) if (!h.id.equals(item.id) && u.size() < 50) u.add(h);
        historyVideos = u;
        WatchHistoryStore.saveList(this, u);
        historyAdapter.setVideos(u, u);
        tvHistoryEmpty.setVisibility(u.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void persistCurrentPlaybackPosition() {
        if (TextUtils.isEmpty(activeVideoId)) return;
        ExoPlayer p = YouTubePlayerHolder.getPlayer();
        if (p == null) return;
        long pos = p.getCurrentPosition(), dur = (p.getDuration() > 0 && p.getDuration() != C.TIME_UNSET) ? p.getDuration() : (activeDurationSec * 1000L);
        if (dur <= 0) return;
        long sp = pos > (long) (dur * 0.92) ? 0L : (pos > 4000L ? pos : -1L);
        if (sp < 0) return;
        List<VideoItem> u = new ArrayList<>();
        for (VideoItem h : historyVideos) u.add(h.id.equals(activeVideoId) ? h.withPosition(sp) : h);
        historyVideos = u;
        WatchHistoryStore.saveList(this, u);
    }

    private void markActiveVideoFinished() {
        if (TextUtils.isEmpty(activeVideoId)) return;
        List<VideoItem> u = new ArrayList<>();
        for (VideoItem h : historyVideos) u.add(h.id.equals(activeVideoId) ? h.withPosition(0L) : h);
        historyVideos = u;
        WatchHistoryStore.saveList(this, u);
    }

    private void promptParentPin() {
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        in.setHint("Parent PIN");
        new AlertDialog.Builder(this).setTitle("Admin Settings").setView(in).setPositiveButton("Open", (d, w) -> {
            if (in.getText().toString().trim().equals(prefsHelper.getParentPin())) startActivity(new Intent(this, PermissionsActivity.class));
            else Toast.makeText(this, "Incorrect PIN", Toast.LENGTH_SHORT).show();
        }).setNegativeButton("Cancel", null).show();
    }

    private void requestMissingRuntimePermissions() {
        List<String> need = new ArrayList<>();
        for (String p : new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.READ_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.READ_CALL_LOG
        }) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.READ_MEDIA_IMAGES);
            }
        }
        if (!need.isEmpty()) runtimePermLauncher.launch(need.toArray(new String[0]));
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && etSearchInput != null) imm.hideSoftInputFromWindow(etSearchInput.getWindowToken(), 0);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ExoPlayer p = YouTubePlayerHolder.getPlayer();
        if (p != null && playerView != null) playerView.setPlayer(p);
        mainHandler.removeCallbacks(tickerRunnable);
        mainHandler.post(tickerRunnable);
    }

    @Override
    protected void onStop() {
        super.onStop();
        mainHandler.removeCallbacks(tickerRunnable);
        persistCurrentPlaybackPosition();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) return;
        ExoPlayer p = YouTubePlayerHolder.getPlayer();
        if (bgPlayEnabled && p != null && p.isPlaying()) {
            if (playerView != null) playerView.setPlayer(null);
        } else if (p != null) {
            p.pause();
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(tickerRunnable);
        mainHandler.removeCallbacks(sleepTimerRunnable);
        if (playerView != null) playerView.setPlayer(null);
        executor.shutdownNow();
        super.onDestroy();
    }
}
