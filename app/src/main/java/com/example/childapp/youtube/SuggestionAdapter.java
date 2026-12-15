package com.example.childapp.youtube;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.example.childapp.R;
import java.util.ArrayList;
import java.util.List;

public class SuggestionAdapter extends RecyclerView.Adapter<SuggestionAdapter.SugVH> {
    public interface OnSuggestionClickListener { void onSuggestionClick(String q); }
    private final List<String> items = new ArrayList<>();
    private final OnSuggestionClickListener listener;

    public SuggestionAdapter(OnSuggestionClickListener l) { listener = l; }

    public void setSuggestions(List<String> l) {
        items.clear();
        if (l != null) items.addAll(l);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public SugVH onCreateViewHolder(@NonNull ViewGroup p, int t) {
        return new SugVH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_yt_suggestion, p, false));
    }

    @Override
    public void onBindViewHolder(@NonNull SugVH h, int pos) {
        String s = items.get(pos);
        h.tv.setText(s);
        h.itemView.setOnClickListener(v -> listener.onSuggestionClick(s));
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class SugVH extends RecyclerView.ViewHolder {
        final TextView tv;
        SugVH(@NonNull View v) { super(v); tv = v.findViewById(R.id.tvSuggestionText); }
    }
}
