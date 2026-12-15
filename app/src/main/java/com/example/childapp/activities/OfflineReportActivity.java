package com.example.childapp.activities;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.childapp.R;
import com.example.childapp.utils.OfflineQueueManager;

public class OfflineReportActivity extends AppCompatActivity {

    private TextView tvReport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline_report);

        tvReport = findViewById(R.id.tvOfflineReportBody);
        Button btnFlush = findViewById(R.id.btnFlushNow);

        refreshReport();

        btnFlush.setOnClickListener(v -> {
            if (!OfflineQueueManager.isInternetAvailable(this)) {
                Toast.makeText(this, "Internet is OFF — saved locally until online", Toast.LENGTH_SHORT).show();
                refreshReport();
                return;
            }
            OfflineQueueManager.flushToAdminIfOnline(this);
            Toast.makeText(this, "Uploading offline records to Admin...", Toast.LENGTH_SHORT).show();
            tvReport.postDelayed(this::refreshReport, 1200L);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshReport();
    }

    private void refreshReport() {
        if (tvReport != null) {
            tvReport.setText(OfflineQueueManager.buildOfflineReportText(this));
        }
    }
}
