package com.example.childapp.youtube;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.childapp.youtube.YouTubeModels.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.SubtitlesStream;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.RequestBody;

public final class YouTubeBackend {

    private static volatile boolean initialized = false;
    private static final Map<String, CachedBundle> bundleCache = new ConcurrentHashMap<>();

    private static final class CachedBundle {
        final StreamBundle bundle;
        final long cachedAt;
        CachedBundle(StreamBundle b, long t) { bundle = b; cachedAt = t; }
    }

    public interface DownloadProgressListener { void onProgress(@Nullable String statusText, float fraction); }
    public interface OnDownloadDoneListener { void onDone(String fileName); }
    public interface OnDownloadErrorListener { void onError(String message); }

    private YouTubeBackend() {}

    public static void init() {
        if (!initialized) {
            synchronized (YouTubeBackend.class) {
                if (!initialized) {
                    NewPipe.init(OkHttpDownloader.getInstance());
                    initialized = true;
                }
            }
        }
    }

    @Nullable
    public static String extractYouTubeVideoId(@Nullable String url) {
        if (TextUtils.isEmpty(url)) return null;
        Uri uri = Uri.parse(url.trim());
        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
        if (!host.contains("youtube.com") && !host.contains("youtu.be")) return null;
        if (host.contains("youtu.be")) {
            List<String> segs = uri.getPathSegments();
            return (!segs.isEmpty() && !TextUtils.isEmpty(segs.get(0))) ? segs.get(0) : null;
        }
        String v = uri.getQueryParameter("v");
        if (!TextUtils.isEmpty(v)) return v;
        List<String> segs = uri.getPathSegments();
        if (segs.size() >= 2 && ("shorts".equals(segs.get(0)) || "embed".equals(segs.get(0)) || "live".equals(segs.get(0)))) {
            return !TextUtils.isEmpty(segs.get(1)) ? segs.get(1) : null;
        }
        return null;
    }

    public static List<String> fetchSearchSuggestions(String query) {
        try {
            init();
            List<String> raw = ServiceList.YouTube.getSuggestionExtractor().suggestionList(query);
            return raw.size() > 8 ? raw.subList(0, 8) : raw;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public static FeedPageResult fetchHomeFeed(String category, List<VideoItem> history, int refreshCount) throws Exception {
        init();
        StreamingService yt = ServiceList.YouTube;
        List<String> pool = new ArrayList<>();
        if ("For You".equals(category)) {
            if (history != null) {
                for (int i = 0; i < Math.min(4, history.size()); i++) {
                    String ch = history.get(i).channelName;
                    if (!TextUtils.isEmpty(ch) && !"YouTube".equals(ch) && !pool.contains(ch + " song movie")) {
                        pool.add(ch + " song movie");
                    }
                }
            }
            pool.addAll(Arrays.asList(
                    "trending bangla songs movies 2026",
                    "new hindi songs official video 2026",
                    "top english songs hits 2026",
                    "full movie action comedy drama",
                    "viral shorts comedy entertainment"
            ));
        } else if ("Music".equals(category)) {
            pool.addAll(Arrays.asList(
                    "new bangla song 2026",
                    "new hindi bollywood song 2026",
                    "top pop songs 2026",
                    "lofi chill music mix"
            ));
        } else if ("Bangla".equals(category)) {
            pool.addAll(Arrays.asList(
                    "bangla full movie natok 2026",
                    "bangla new song official 2026",
                    "bangla funny comedy video"
            ));
        } else if ("Gaming".equals(category)) {
            pool.addAll(Arrays.asList(
                    "pubg mobile bgmi gameplay 2026",
                    "free fire highlights 2026",
                    "gta 5 gaming video"
            ));
        } else if ("Tech".equals(category)) {
            pool.addAll(Arrays.asList(
                    "smartphone review 2026",
                    "ai tech news 2026",
                    "best gadgets 2026"
            ));
        } else if ("News".equals(category)) {
            pool.addAll(Arrays.asList(
                    "bangladesh news today",
                    "world news today"
            ));
        } else if ("Sports".equals(category)) {
            pool.addAll(Arrays.asList(
                    "football highlights 2026",
                    "cricket highlights 2026"
            ));
        } else {
            pool.add("trending songs movies 2026");
        }

        String q = pool.get(Math.abs(refreshCount) % pool.size());
        SearchQueryHandler h = yt.getSearchQHFactory().fromQuery(q, Collections.singletonList("videos"), "");
        SearchInfo info = SearchInfo.getInfo(yt, h);
        List<VideoItem> items = extractItems(info.getRelatedItems());
        if (refreshCount > 0) {
            Collections.shuffle(items);
        }
        return new FeedPageResult(items, h, info.getNextPage());
    }

    public static FeedPageResult searchVideosPage(String q) throws Exception {
        init();
        StreamingService yt = ServiceList.YouTube;
        SearchQueryHandler h = yt.getSearchQHFactory().fromQuery(q, Collections.singletonList("videos"), "");
        SearchInfo info = SearchInfo.getInfo(yt, h);
        return new FeedPageResult(extractItems(info.getRelatedItems()), h, info.getNextPage());
    }

    public static FeedPageResult loadMorePage(SearchQueryHandler h, Page p) throws Exception {
        init();
        ListExtractor.InfoItemsPage<InfoItem> m = SearchInfo.getMoreItems(ServiceList.YouTube, h, p);
        return new FeedPageResult(extractItems(m.getItems()), h, m.getNextPage());
    }

    public static void preloadStreamAsync(String videoId) {
        if (TextUtils.isEmpty(videoId)) return;
        CachedBundle existing = bundleCache.get(videoId);
        if (existing != null && System.currentTimeMillis() - existing.cachedAt < 600_000L) return;
        new Thread(() -> {
            try { loadStreamBundle(videoId); } catch (Throwable ignored) {}
        }).start();
    }

    public static StreamBundle loadStreamBundle(String videoId) throws Exception {
        CachedBundle cached = bundleCache.get(videoId);
        if (cached != null && System.currentTimeMillis() - cached.cachedAt < 600_000L) {
            return cached.bundle;
        }
        init();
        String url = "https://www.youtube.com/watch?v=" + videoId;
        StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, url);
        AudioStream bestAudio = null, m4aAudio = null;
        for (AudioStream a : info.getAudioStreams()) {
            if (!a.isUrl()) continue;
            if (bestAudio == null || a.getAverageBitrate() > bestAudio.getAverageBitrate()) bestAudio = a;
            if (a.getFormat() == org.schabi.newpipe.extractor.MediaFormat.M4A && (m4aAudio == null || a.getAverageBitrate() > m4aAudio.getAverageBitrate())) m4aAudio = a;
        }
        List<VideoStream> mp4s = new ArrayList<>();
        for (VideoStream v : info.getVideoOnlyStreams()) {
            if (v.isUrl() && v.getFormat() == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 && parseHeight(v.getResolution()) <= 1080) mp4s.add(v);
        }
        Collections.sort(mp4s, (a, b) -> {
            int c = Integer.compare(parseHeight(b.getResolution()), parseHeight(a.getResolution()));
            return c != 0 ? c : Boolean.compare(isH264(b.getCodec()), isH264(a.getCodec()));
        });
        VideoStream hdMp4 = null;
        for (VideoStream v : mp4s) if (isH264(v.getCodec())) { hdMp4 = v; break; }
        if (hdMp4 == null && !mp4s.isEmpty()) hdMp4 = mp4s.get(0);

        List<QualityOption> opts = new ArrayList<>();
        if (bestAudio != null) {
            List<VideoStream> sorted = new ArrayList<>();
            for (VideoStream v : info.getVideoOnlyStreams()) if (v.isUrl()) sorted.add(v);
            Collections.sort(sorted, (a, b) -> {
                int c = Integer.compare(parseHeight(b.getResolution()), parseHeight(a.getResolution()));
                return c != 0 ? c : Integer.compare(codecScore(b.getCodec(), b.getFormat()), codecScore(a.getCodec(), a.getFormat()));
            });
            Set<Integer> seen = new HashSet<>();
            for (VideoStream v : sorted) {
                int h = parseHeight(v.getResolution());
                if (h > 0 && seen.add(h)) opts.add(new QualityOption(h + "p", h, v.getContent(), bestAudio.getContent(), false));
            }
        }
        List<VideoStream> muxed = new ArrayList<>();
        for (VideoStream m : info.getVideoStreams()) if (m.isUrl()) muxed.add(m);
        Collections.sort(muxed, (a, b) -> Integer.compare(parseHeight(b.getResolution()), parseHeight(a.getResolution())));
        for (VideoStream m : muxed) {
            int h = parseHeight(m.getResolution());
            opts.add(new QualityOption(h > 0 ? (h + "p (Muxed)") : m.getResolution(), h, m.getContent(), null, false));
        }
        if (!TextUtils.isEmpty(info.getHlsUrl())) opts.add(new QualityOption("Auto (HLS)", 0, info.getHlsUrl(), null, true));

        List<SubtitleOption> subs = new ArrayList<>();
        Set<String> seenL = new HashSet<>();
        for (SubtitlesStream s : info.getSubtitles()) {
            if (s.getFormat() == org.schabi.newpipe.extractor.MediaFormat.VTT && seenL.add(s.getDisplayLanguageName())) {
                subs.add(new SubtitleOption(s.getDisplayLanguageName(), s.getContent()));
            }
        }

        String thumb = bestThumb(info.getThumbnails());
        String av = info.getUploaderAvatars().isEmpty() ? null : info.getUploaderAvatars().get(0).getUrl();
        String ch = !TextUtils.isEmpty(info.getUploaderName()) ? info.getUploaderName() : "YouTube";
        String dt = formatUploadDate(info.getTextualUploadDate());
        List<String> mp = new ArrayList<>();
        if (info.getViewCount() > 0) mp.add(formatCount(info.getViewCount()) + " views");
        if (!TextUtils.isEmpty(dt)) mp.add(dt);
        VideoItem hi = new VideoItem(videoId, url, info.getName(), ch, thumb, av, info.getDuration(), info.getViewCount(), dt, 0L);

        String descText = info.getDescription() != null ? info.getDescription().content() : "";
        StreamBundle bundle = new StreamBundle(info.getName(), ch, av, TextUtils.join("  •  ", mp), descText != null ? descText : "",
                info.getDuration(), opts, bestAudio != null ? bestAudio.getContent() : null, subs, extractItems(info.getRelatedItems()),
                (m4aAudio != null && hdMp4 != null) ? hdMp4.getContent() : null, hdMp4 != null ? hdMp4.getResolution() : "HD",
                !muxed.isEmpty() ? muxed.get(0).getContent() : null, m4aAudio != null ? m4aAudio.getContent() : (bestAudio != null ? bestAudio.getContent() : null), hi);
        bundleCache.put(videoId, new CachedBundle(bundle, System.currentTimeMillis()));
        return bundle;
    }

    private static List<VideoItem> extractItems(List<? extends InfoItem> items) {
        List<VideoItem> list = new ArrayList<>();
        if (items == null) return list;
        for (InfoItem it : items) {
            if (it instanceof StreamInfoItem) {
                StreamInfoItem s = (StreamInfoItem) it;
                String id = extractYouTubeVideoId(s.getUrl());
                if (TextUtils.isEmpty(id)) id = s.getUrl();
                list.add(new VideoItem(id, s.getUrl(), s.getName(), !TextUtils.isEmpty(s.getUploaderName()) ? s.getUploaderName() : "YouTube",
                        bestThumb(s.getThumbnails()), s.getUploaderAvatars().isEmpty() ? null : s.getUploaderAvatars().get(0).getUrl(),
                        s.getDuration(), s.getViewCount(), formatUploadDate(s.getTextualUploadDate()), 0L));
            }
        }
        return dedup(list);
    }

    private static List<VideoItem> dedup(List<VideoItem> list) {
        Map<String, VideoItem> m = new LinkedHashMap<>();
        for (VideoItem v : list) m.putIfAbsent(v.id, v);
        return new ArrayList<>(m.values());
    }

    private static String bestThumb(List<Image> t) {
        if (t == null || t.isEmpty()) return "";
        Image b = t.get(0);
        for (Image i : t) if (i.getHeight() > b.getHeight()) b = i;
        return b.getUrl() != null ? b.getUrl() : "";
    }

    private static boolean isH264(String c) {
        return c != null && (c.toLowerCase(Locale.ROOT).contains("avc") || c.toLowerCase(Locale.ROOT).contains("h264"));
    }

    private static int codecScore(String c, org.schabi.newpipe.extractor.MediaFormat f) {
        String s = c != null ? c.toLowerCase(Locale.ROOT) : "";
        if (s.contains("avc") || s.contains("h264")) return 4;
        if (f == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 && !s.contains("av01")) return 3;
        if (s.contains("vp9") || s.contains("vp09")) return 2;
        return (s.contains("av01") || s.contains("av1")) ? 0 : 1;
    }

    @Nullable
    public static String formatUploadDate(@Nullable String raw) {
        if (TextUtils.isEmpty(raw)) return null;
        String tr = raw.trim();
        try {
            LocalDate d = tr.contains("T") ? OffsetDateTime.parse(tr).toLocalDate() : (tr.matches("\\d{4}-\\d{2}-\\d{2}") ? LocalDate.parse(tr) : null);
            if (d == null) return tr;
            long days = Math.max(0L, ChronoUnit.DAYS.between(d, LocalDate.now()));
            if (days == 0) return "Today";
            if (days == 1) return "1 day ago";
            if (days < 7) return days + " days ago";
            if (days < 30) { long w = days / 7; return w == 1 ? "1 week ago" : w + " weeks ago"; }
            if (days < 365) { long m = days / 30; return m == 1 ? "1 month ago" : m + " months ago"; }
            long y = days / 365;
            return y == 1 ? "1 year ago" : y + " years ago";
        } catch (Exception e) {
            return tr;
        }
    }

    public static List<SponsorSegment> fetchSponsorSegments(String id) {
        List<SponsorSegment> l = new ArrayList<>();
        try (okhttp3.Response r = VpnResilientNetwork.getSharedClient().newCall(new okhttp3.Request.Builder()
                .url("https://sponsor.ajay.app/api/skipSegments?videoID=" + id + "&categories=%5B%22sponsor%22,%22selfpromo%22,%22interaction%22,%22intro%22,%22outro%22%5D").build()).execute()) {
            if (r.isSuccessful() && r.body() != null) {
                JSONArray a = new JSONArray(r.body().string());
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    JSONArray seg = o.getJSONArray("segment");
                    long s = (long) (seg.getDouble(0) * 1000), e = (long) (seg.getDouble(1) * 1000);
                    if (e > s + 500) l.add(new SponsorSegment(s, e, o.optString("category", "sponsor")));
                }
            }
        } catch (Exception ignored) {}
        return l;
    }

    @Nullable
    public static String[] fetchDislikeStats(String id) {
        try (okhttp3.Response r = VpnResilientNetwork.getSharedClient().newCall(new okhttp3.Request.Builder()
                .url("https://returnyoutubedislikeapi.com/votes?videoId=" + id).build()).execute()) {
            if (r.isSuccessful() && r.body() != null) {
                JSONObject o = new JSONObject(r.body().string());
                return new String[]{formatCount(o.optLong("likes", 0)), formatCount(o.optLong("dislikes", 0))};
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static List<SubtitleCue> fetchAndParseVtt(String url) {
        try (okhttp3.Response r = VpnResilientNetwork.getSharedClient().newCall(new okhttp3.Request.Builder().url(url).build()).execute()) {
            if (r.isSuccessful() && r.body() != null) {
                List<SubtitleCue> cues = new ArrayList<>();
                String norm = r.body().string().replace("\r\n", "\n");
                for (String block : norm.split("\n\n")) {
                    List<String> lines = new ArrayList<>();
                    for (String ln : block.split("\n")) if (!ln.trim().isEmpty()) lines.add(ln);
                    int idx = -1;
                    for (int i = 0; i < lines.size(); i++) if (lines.get(i).contains("-->")) { idx = i; break; }
                    if (idx == -1) continue;
                    String[] p = lines.get(idx).split("-->");
                    if (p.length < 2) continue;
                    long s = parseVttTime(p[0].trim()), e = parseVttTime(p[1].trim().split(" ")[0]);
                    StringBuilder sb = new StringBuilder();
                    for (int i = idx + 1; i < lines.size(); i++) {
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(lines.get(i).replaceAll("<[^>]*>", "").trim());
                    }
                    if (e > s && sb.length() > 0) cues.add(new SubtitleCue(s, e, sb.toString()));
                }
                return cues;
            }
        } catch (Exception ignored) {}
        return Collections.emptyList();
    }

    private static long parseVttTime(String t) {
        String[] p = t.replace(",", ".").trim().split(":");
        try {
            if (p.length == 3) return (Long.parseLong(p[0]) * 3600 + Long.parseLong(p[1]) * 60) * 1000 + (long) (Double.parseDouble(p[2]) * 1000);
            if (p.length == 2) return (Long.parseLong(p[0]) * 60) * 1000 + (long) (Double.parseDouble(p[1]) * 1000);
        } catch (Exception ignored) {}
        return 0L;
    }

    @SuppressLint({"WakelockTimeout", "WrongConstant"})
    public static void downloadAndMuxHdMp4(Context ctx, String vUrl, String aUrl, String title,
                                            DownloadProgressListener pl, OnDownloadDoneListener done, OnDownloadErrorListener err) {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = pm != null ? pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YT:DL") : null;
        if (wl != null) wl.acquire(15 * 60 * 1000L);
        File tv = new File(ctx.getCacheDir(), "v_" + System.currentTimeMillis() + ".mp4");
        File ta = new File(ctx.getCacheDir(), "a_" + System.currentTimeMillis() + ".m4a");
        File to = new File(ctx.getCacheDir(), "o_" + System.currentTimeMillis() + ".mp4");
        try {
            pl.onProgress("Downloading HD Video...", 0.03f);
            downloadChunked(vUrl, tv, "Video", (m, p) -> pl.onProgress(m, p * 0.60f));
            pl.onProgress("Downloading Audio...", 0.62f);
            downloadChunked(aUrl, ta, "Audio", (m, p) -> pl.onProgress(m, 0.60f + p * 0.25f));
            pl.onProgress("Merging HD MP4...", 0.90f);

            MediaMuxer mux = new MediaMuxer(to.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaExtractor ve = new MediaExtractor(); ve.setDataSource(tv.getAbsolutePath());
            MediaExtractor ae = new MediaExtractor(); ae.setDataSource(ta.getAbsolutePath());
            int vt = -1, at = -1;
            for (int i = 0; i < ve.getTrackCount(); i++) {
                MediaFormat f = ve.getTrackFormat(i);
                if (String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("video/")) { ve.selectTrack(i); vt = mux.addTrack(f); break; }
            }
            for (int i = 0; i < ae.getTrackCount(); i++) {
                MediaFormat f = ae.getTrackFormat(i);
                if (String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("audio/")) { ae.selectTrack(i); at = mux.addTrack(f); break; }
            }
            mux.start();
            ByteBuffer buf = ByteBuffer.allocate(1024 * 1024);
            MediaCodec.BufferInfo inf = new MediaCodec.BufferInfo();
            if (vt != -1) {
                while (true) {
                    int sz = ve.readSampleData(buf, 0);
                    if (sz < 0) break;
                    inf.set(0, sz, ve.getSampleTime(), ve.getSampleFlags());
                    mux.writeSampleData(vt, buf, inf);
                    ve.advance();
                }
            }
            if (at != -1) {
                while (true) {
                    int sz = ae.readSampleData(buf, 0);
                    if (sz < 0) break;
                    inf.set(0, sz, ae.getSampleTime(), ae.getSampleFlags());
                    mux.writeSampleData(at, buf, inf);
                    ae.advance();
                }
            }
            mux.stop(); mux.release(); ve.release(); ae.release();

            String safe = title.replaceAll("[^a-zA-Z0-9._ -]", "_");
            if (safe.length() > 50) safe = safe.substring(0, 50);
            String fn = safe + "_HD_" + System.currentTimeMillis() + ".mp4";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fn);
                cv.put(MediaStore.Downloads.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri u = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u != null) {
                    try (OutputStream out = ctx.getContentResolver().openOutputStream(u); FileInputStream in = new FileInputStream(to)) {
                        if (out != null) {
                            byte[] b = new byte[16384];
                            int r;
                            while ((r = in.read(b)) != -1) out.write(b, 0, r);
                        }
                    }
                    cv.clear();
                    cv.put(MediaStore.Downloads.IS_PENDING, 0);
                    ctx.getContentResolver().update(u, cv, null, null);
                }
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                dir.mkdirs();
                try (FileInputStream in = new FileInputStream(to); FileOutputStream out = new FileOutputStream(new File(dir, fn))) {
                    byte[] b = new byte[16384];
                    int r;
                    while ((r = in.read(b)) != -1) out.write(b, 0, r);
                }
            }
            pl.onProgress(null, 1f);
            done.onDone(fn);
        } catch (Exception e) {
            pl.onProgress(null, 0f);
            err.onError(e.getLocalizedMessage() != null ? e.getLocalizedMessage() : "Download failed");
        } finally {
            tv.delete(); ta.delete(); to.delete();
            if (wl != null && wl.isHeld()) wl.release();
        }
    }

    private static void downloadChunked(String url, File dest, String lbl, DownloadProgressListener pl) throws Exception {
        OkHttpClient cl = VpnResilientNetwork.getSharedClient();
        long total = -1L;
        try (okhttp3.Response pr = cl.newCall(new okhttp3.Request.Builder().url(url).header("Range", "bytes=0-0").build()).execute()) {
            String cr = pr.header("Content-Range");
            if (cr != null && cr.contains("/")) {
                try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) {}
            }
        }
        try (FileOutputStream out = new FileOutputStream(dest, false)) {
            if (total <= 0) {
                try (okhttp3.Response r = cl.newCall(new okhttp3.Request.Builder().url(url).build()).execute()) {
                    if (!r.isSuccessful() || r.body() == null) throw new IOException("HTTP " + r.code());
                    InputStream in = r.body().byteStream();
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) != -1) out.write(b, 0, n);
                }
                return;
            }
            long off = 0, chunk = 2L * 1024 * 1024;
            byte[] b = new byte[16384];
            while (off < total) {
                long end = Math.min(off + chunk - 1, total - 1);
                try (okhttp3.Response r = cl.newCall(new okhttp3.Request.Builder().url(url).header("Range", "bytes=" + off + "-" + end).build()).execute()) {
                    if ((!r.isSuccessful() && r.code() != 206) || r.body() == null) throw new IOException("HTTP " + r.code());
                    InputStream in = r.body().byteStream();
                    int n;
                    while ((n = in.read(b)) != -1) {
                        out.write(b, 0, n);
                        off += n;
                        pl.onProgress(lbl + ": " + ((off * 100) / total) + "%", (float) off / total);
                    }
                }
            }
        }
    }

    public static String startSystemDownload(Context ctx, String url, String title, String ext) {
        String safe = title.replaceAll("[^a-zA-Z0-9._ -]", "_");
        if (safe.length() > 50) safe = safe.substring(0, 50);
        String fn = safe + "_" + System.currentTimeMillis() + "." + ext;
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url))
                .addRequestHeader("User-Agent", VpnResilientNetwork.USER_AGENT)
                .setTitle(title)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn);
        DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm != null) dm.enqueue(req);
        return fn;
    }

    private static int parseHeight(String r) {
        if (TextUtils.isEmpty(r)) return 0;
        Matcher m = Pattern.compile("(\\d+)").matcher(r);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    public static String formatCount(long n) {
        return n >= 1_000_000L ? String.format(Locale.US, "%.1fM", n / 1e6) : (n >= 1_000L ? String.format(Locale.US, "%.1fK", n / 1e3) : String.valueOf(n));
    }

    public static String formatDuration(long s) {
        return s <= 0 ? "LIVE" : (s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60));
    }

    public static final class OkHttpDownloader extends Downloader {
        private static volatile OkHttpDownloader inst;
        public static OkHttpDownloader getInstance() {
            if (inst == null) synchronized (OkHttpDownloader.class) { if (inst == null) inst = new OkHttpDownloader(); }
            return inst;
        }
        @Override
        public Response execute(@NonNull Request req) throws IOException, ReCaptchaException {
            byte[] raw = req.dataToSend();
            RequestBody body = raw != null ? RequestBody.create(raw) : ("POST".equalsIgnoreCase(req.httpMethod()) ? RequestBody.create(new byte[0]) : null);
            okhttp3.Request.Builder b = new okhttp3.Request.Builder().method(req.httpMethod(), body).url(req.url());
            for (Map.Entry<String, List<String>> e : req.headers().entrySet()) {
                b.removeHeader(e.getKey());
                for (String v : e.getValue()) b.addHeader(e.getKey(), v);
            }
            try (okhttp3.Response res = VpnResilientNetwork.getSharedClient().newCall(b.build()).execute()) {
                if (res.code() == 429) throw new ReCaptchaException("reCaptcha", req.url());
                return new Response(res.code(), res.message(), res.headers().toMultimap(), res.body() != null ? res.body().string() : null, res.request().url().toString());
            }
        }
    }
}
