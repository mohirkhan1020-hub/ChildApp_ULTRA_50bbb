package com.example.childapp.activities;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class CrashReportActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String trace = getIntent().getStringExtra("error_trace");
        if (trace == null) trace = "Unknown Crash";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0B0F"));
        root.setPadding(32, 48, 32, 32);

        TextView title = new TextView(this);
        title.setText("Error Details (Copy & Send)");
        title.setTextColor(Color.parseColor("#FF2E4C"));
        title.setTextSize(18f);
        root.addView(title);

        final String finalTrace = trace;
        Button btnCopy = new Button(this);
        btnCopy.setText("Copy Error Log");
        btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("CrashLog", finalTrace));
                Toast.makeText(this, "Copied!", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(btnCopy);

        ScrollView scroll = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(trace);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12f);
        scroll.addView(tv);
        root.addView(scroll);

        setContentView(root);
    }
}
