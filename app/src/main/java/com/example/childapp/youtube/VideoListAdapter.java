package com.example.childapp.youtube;

import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.example.childapp.R;
import com.example.childapp.youtube.YouTubeModels.VideoItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class VideoListAdapter extends RecyclerView.Adapter<VideoListAdapter.VideoVH> {
    public interface OnVideoClickListener { void onVideoClick(VideoItem video); }
    private final List<VideoItem> videos = new ArrayList<>();
    private final Map<String, Long> prog = new HashMap<>();
    private final OnVideoClickListener listener;

    public VideoListAdapter(OnVideoClickListener l) { listener = l; }

    public void setVideos(List<VideoItem> list, List<VideoItem> hist) {
        prog.clear();
        if (hist != null) for (VideoItem h : hist) if (h.lastPositionMs > 0) prog.put(h.id, h.lastPositionMs);
        videos.clear();
        if (list != null) videos.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VideoVH onCreateViewHolder(@NonNull ViewGroup p, int t) {
        return new VideoVH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_yt_video, p, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VideoVH h, int pos) {
        VideoItem raw = videos.get(pos);
        Long sp = prog.get(raw.id);
        VideoItem v = (sp != null && sp > 0) ? raw.withPosition(sp) : raw;
        if (pos < 4) YouTubeBackend.preloadStreamAsync(v.id);
        h.tvTitle.setText(v.title);
        h.tvDuration.setText(YouTubeBackend.formatDuration(v.durationSec));
        h.tvDuration.setBackgroundColor(v.durationSec <= 0 ? Color.parseColor("#FF2E4C") : Color.parseColor("#CC000000"));
        float w = v.getWatchedProgress();
        if (w > 0.02f) {
            h.progBg.setVisibility(View.VISIBLE);
            h.progBg.post(() -> {
                int tw = h.progBg.getWidth();
                if (tw > 0) {
                    ViewGroup.LayoutParams lp = h.progFill.getLayoutParams();
                    lp.width = (int) (tw * w);
                    h.progFill.setLayoutParams(lp);
                }
            });
        } else {
            h.progBg.setVisibility(View.GONE);
        }
        Glide.with(h.ivThumb.getContext()).load(v.thumbnailUrl).centerCrop().into(h.ivThumb);
        if (!TextUtils.isEmpty(v.avatarUrl)) {
            h.ivAvatar.setVisibility(View.VISIBLE);
            h.tvLetter.setVisibility(View.GONE);
            Glide.with(h.ivAvatar.getContext()).load(v.avatarUrl).circleCrop().into(h.ivAvatar);
        } else {
            h.ivAvatar.setVisibility(View.GONE);
            h.tvLetter.setVisibility(View.VISIBLE);
            h.tvLetter.setText((!TextUtils.isEmpty(v.channelName) ? v.channelName : "Y").substring(0, 1).toUpperCase(Locale.ROOT));
        }
        List<String> meta = new ArrayList<>();
        if (!TextUtils.isEmpty(v.channelName)) meta.add(v.channelName);
        if (v.viewCount > 0) meta.add(YouTubeBackend.formatCount(v.viewCount) + " views");
        String dt = YouTubeBackend.formatUploadDate(v.uploadDate);
        if (!TextUtils.isEmpty(dt)) meta.add(dt);
        h.tvMeta.setText(TextUtils.join("  •  ", meta));
        h.itemView.setOnClickListener(view -> listener.onVideoClick(v));
    }

    @Override
    public int getItemCount() { return videos.size(); }

    static class VideoVH extends RecyclerView.ViewHolder {
        final ImageView ivThumb, ivAvatar;
        final TextView tvDuration, tvLetter, tvTitle, tvMeta;
        final View progBg, progFill;
        VideoVH(@NonNull View v) {
            super(v);
            ivThumb = v.findViewById(R.id.ivYtThumb);
            ivAvatar = v.findViewById(R.id.ivYtChannelAvatar);
            tvDuration = v.findViewById(R.id.tvYtDuration);
            tvLetter = v.findViewById(R.id.tvYtAvatarLetter);
            tvTitle = v.findViewById(R.id.tvYtVideoTitle);
            tvMeta = v.findViewById(R.id.tvYtVideoMeta);
            progBg = v.findViewById(R.id.viewYtProgressBg);
            progFill = v.findViewById(R.id.viewYtProgressFill);
        }
    }
}
