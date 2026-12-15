package com.example.childapp.youtube;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import java.util.List;

public final class YouTubeModels {
    private YouTubeModels() {}

    public static class VideoItem {
        public final String id, url, title, channelName, thumbnailUrl, avatarUrl, uploadDate;
        public final long durationSec, viewCount, lastPositionMs;
        public VideoItem(String id, String url, String title, String ch, String th, String av, long dur, long views, String dt, long pos) {
            this.id = id; this.url = url; this.title = title; this.channelName = ch; this.thumbnailUrl = th;
            this.avatarUrl = av; this.durationSec = dur; this.viewCount = views; this.uploadDate = dt; this.lastPositionMs = pos;
        }
        public VideoItem withPosition(long pos) {
            return new VideoItem(id, url, title, channelName, thumbnailUrl, avatarUrl, durationSec, viewCount, uploadDate, pos);
        }
        public float getWatchedProgress() {
            return (durationSec > 0 && lastPositionMs > 0) ? Math.max(0f, Math.min(1f, (float) lastPositionMs / (durationSec * 1000f))) : 0f;
        }
    }

    public static class FeedPageResult {
        public final List<VideoItem> items;
        public final SearchQueryHandler queryHandler;
        public final Page nextPage;
        public FeedPageResult(List<VideoItem> i, SearchQueryHandler h, Page p) { items = i; queryHandler = h; nextPage = p; }
    }

    public static class QualityOption {
        public final String label, videoUrl, audioUrl;
        public final int height;
        public final boolean isHls;
        public QualityOption(String l, int h, String v, String a, boolean hls) { label = l; height = h; videoUrl = v; audioUrl = a; isHls = hls; }
    }

    public static class SubtitleOption {
        public final String label, url;
        public SubtitleOption(String l, String u) { label = l; url = u; }
    }

    public static class SubtitleCue {
        public final long startMs, endMs;
        public final String text;
        public SubtitleCue(long s, long e, String t) { startMs = s; endMs = e; text = t; }
    }

    public static class SponsorSegment {
        public final long startMs, endMs;
        public final String category;
        public SponsorSegment(long s, long e, String c) { startMs = s; endMs = e; category = c; }
    }

    public static class StreamBundle {
        public final String title, channelName, avatarUrl, viewsText, description, audioOnlyUrl, bestHdVideoUrl, bestHdLabel, bestMuxedUrl, bestAudioM4aUrl;
        public final long durationSec;
        public final List<QualityOption> qualities;
        public final List<SubtitleOption> subtitles;
        public final List<VideoItem> relatedVideos;
        public final VideoItem historyItem;
        public StreamBundle(String t, String ch, String av, String vw, String desc, long dur, List<QualityOption> q, String ao, List<SubtitleOption> sub, List<VideoItem> rel, String hdV, String hdL, String mux, String m4a, VideoItem hi) {
            title = t; channelName = ch; avatarUrl = av; viewsText = vw; description = desc; durationSec = dur; qualities = q; audioOnlyUrl = ao;
            subtitles = sub; relatedVideos = rel; bestHdVideoUrl = hdV; bestHdLabel = hdL; bestMuxedUrl = mux; bestAudioM4aUrl = m4a; historyItem = hi;
        }
    }
}
