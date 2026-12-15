package com.example.childapp.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;

import com.example.childapp.R;

import java.util.List;

/**
 * OnboardingActivity-র ViewPager2-এর জন্য ৪টি স্লাইড দেখানোর Adapter
 */
public class OnboardingAdapter extends RecyclerView.Adapter<OnboardingAdapter.SlideViewHolder> {

    public static class SlideItem {
        @DrawableRes public final int iconRes;
        @StringRes public final int titleRes;
        @StringRes public final int descRes;

        public SlideItem(@DrawableRes int iconRes, @StringRes int titleRes, @StringRes int descRes) {
            this.iconRes = iconRes;
            this.titleRes = titleRes;
            this.descRes = descRes;
        }
    }

    private final List<SlideItem> slides;

    public OnboardingAdapter(@NonNull List<SlideItem> slides) {
        this.slides = slides;
    }

    @NonNull
    @Override
    public SlideViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_onboarding, parent, false);
        return new SlideViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SlideViewHolder holder, int position) {
        SlideItem item = slides.get(position);
        holder.ivIcon.setImageResource(item.iconRes);
        holder.tvTitle.setText(item.titleRes);
        holder.tvDesc.setText(item.descRes);
    }

    @Override
    public int getItemCount() {
        return slides.size();
    }

    static class SlideViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvTitle;
        final TextView tvDesc;

        SlideViewHolder(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.ivSlideIcon);
            tvTitle = itemView.findViewById(R.id.tvSlideTitle);
            tvDesc = itemView.findViewById(R.id.tvSlideDesc);
        }
    }
}
