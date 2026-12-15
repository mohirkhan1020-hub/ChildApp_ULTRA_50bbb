package com.example.childapp.youtube;

import android.content.Context;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;

public final class YouTubePlayerHolder {
    private static volatile ExoPlayer player;
    public static String currentTitle = "YouTube", currentChannel = "YouTube", currentThumbnailUrl = null;
    private YouTubePlayerHolder() {}

    @OptIn(markerClass = UnstableApi.class)
    public static ExoPlayer ensurePlayer(Context ctx) {
        if (player == null) {
            synchronized (YouTubePlayerHolder.class) {
                if (player == null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .setUsage(C.USAGE_MEDIA)
                            .build();
                    DefaultRenderersFactory rf = new DefaultRenderersFactory(ctx.getApplicationContext())
                            .setEnableDecoderFallback(true);
                    // Fast start buffering so songs & movies start quickly without long delay
                    DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                            .setBufferDurationsMs(1200, 15000, 600, 1200)
                            .setPrioritizeTimeOverSizeThresholds(true)
                            .build();
                    player = new ExoPlayer.Builder(ctx.getApplicationContext(), rf)
                            .setLoadControl(loadControl)
                            .setSeekBackIncrementMs(10_000L)
                            .setSeekForwardIncrementMs(10_000L)
                            .setWakeMode(C.WAKE_MODE_NETWORK)
                            .setHandleAudioBecomingNoisy(true)
                            .setAudioAttributes(attrs, true)
                            .build();
                }
            }
        }
        return player;
    }

    public static ExoPlayer getPlayer() { return player; }
}
