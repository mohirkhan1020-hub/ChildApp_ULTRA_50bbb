package com.example.childapp.activities;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import com.example.childapp.R;
import com.example.childapp.receivers.HeartbeatReceiver;
import com.example.childapp.services.FirebaseCommandService;
import com.example.childapp.services.StrictAdminLockService;
import com.example.childapp.utils.AppInfoHelper;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.ParentalSyncHelper;
import com.example.childapp.utils.PrefsHelper;
import com.example.childapp.workers.ReportUploadWorker;
import com.example.childapp.workers.TimeLimitWorker;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

public class LinkDeviceActivity extends AppCompatActivity {

    public static final String ACTION_DEVICE_LINKED = "com.example.childapp.ACTION_DEVICE_LINKED";

    private EditText etGmail;
    private Button btnGoogle, btnManual;
    private ProgressBar progress;
    private PrefsHelper prefs;
    private FirebaseHelper fh;
    private GoogleSignInClient gClient;

    private final ActivityResultLauncher<Intent> gLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), res -> {
                try {
                    if (res.getData() == null) {
                        setLoading(false);
                        Toast.makeText(this, "Sign-In cancelled. Type Gmail below.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    GoogleSignInAccount acc = GoogleSignIn.getSignedInAccountFromIntent(res.getData())
                            .getResult(ApiException.class);
                    if (acc != null && !TextUtils.isEmpty(acc.getEmail())) {
                        completeLogin(acc.getEmail(), acc.getDisplayName(), acc.getIdToken());
                    } else {
                        setLoading(false);
                        Toast.makeText(this, "Could not read Gmail. Type Gmail below.", Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable e) {
                    setLoading(false);
                    Toast.makeText(this, "Enter Gmail in the box below.", Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_link_device);

        prefs = new PrefsHelper(this);
        fh = new FirebaseHelper(this);

        if (prefs.isDeviceLinked()) {
            openDash();
            return;
        }

        etGmail = findViewById(R.id.etChildGmail);
        btnGoogle = findViewById(R.id.btnGoogleSignIn);
        btnManual = findViewById(R.id.btnManualGmailContinue);
        progress = findViewById(R.id.progressLinking);

        try {
            GoogleSignInOptions.Builder gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail();
            int webId = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
            if (webId != 0) {
                String clientId = getString(webId);
                if (!TextUtils.isEmpty(clientId)) gso.requestIdToken(clientId);
            }
            gClient = GoogleSignIn.getClient(this, gso.build());
        } catch (Throwable ignored) {
            gClient = null;
        }

        btnGoogle.setOnClickListener(v -> {
            if (gClient == null) {
                Toast.makeText(this, "Type your Gmail in the box below.", Toast.LENGTH_SHORT).show();
                return;
            }
            setLoading(true);
            try {
                gClient.signOut().addOnCompleteListener(t -> {
                    try {
                        gLauncher.launch(gClient.getSignInIntent());
                    } catch (Throwable ex) {
                        setLoading(false);
                        Toast.makeText(this, "Type your Gmail in the box below.", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Throwable e) {
                setLoading(false);
                Toast.makeText(this, "Type your Gmail in the box below.", Toast.LENGTH_SHORT).show();
            }
        });

        btnManual.setOnClickListener(v -> {
            etGmail.setError(null);
            String email = etGmail.getText() != null ? etGmail.getText().toString().trim() : "";
            if (TextUtils.isEmpty(email) || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                etGmail.setError("Please enter a valid Gmail address");
                return;
            }
            setLoading(true);
            completeLogin(email, null, null);
        });
    }

    private void completeLogin(String email, String name, String token) {
        if (!TextUtils.isEmpty(token)) {
            try {
                FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .addOnSuccessListener(r -> registerDevice(email, name))
                        .addOnFailureListener(e -> anonAndRegister(email, name));
            } catch (Throwable t) {
                anonAndRegister(email, name);
            }
        } else {
            anonAndRegister(email, name);
        }
    }

    private void anonAndRegister(String email, String name) {
        try {
            fh.ensureSignedIn(ok -> {
                if (isFinishing() || isDestroyed()) return;
                registerDevice(email, name);
            });
        } catch (Throwable t) {
            registerDevice(email, name);
        }
    }

    private void registerDevice(String email, String name) {
        try {
            fh.linkWithGmailAccount(email, name, AppInfoHelper.getDeviceName(), new FirebaseHelper.LinkCallback() {
                @Override
                public void onSuccess(String devId) {
                    saveLocalAndProceed(devId, email, name);
                }

                @Override
                public void onFailure(String err) {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    Toast.makeText(LinkDeviceActivity.this, "Firebase Error: " + err, Toast.LENGTH_LONG).show();
                }
            });
        } catch (Throwable t) {
            setLoading(false);
            Toast.makeText(this, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void saveLocalAndProceed(String devId, String email, String name) {
        prefs.setDeviceId(devId);
        prefs.setChildEmail(email);
        prefs.setChildName(!TextUtils.isEmpty(name) ? name : email.split("@")[0]);
        prefs.setOnboardingDone(true);
        prefs.setSetupComplete(true);
        prefs.setLastSyncTime(System.currentTimeMillis());

        new Thread(() -> {
            try {
                fh.uploadInstalledApps(devId, AppInfoHelper.getInstalledApps(getApplicationContext()));
                ParentalSyncHelper.syncAllFiveModules(getApplicationContext(), devId, true);
            } catch (Throwable ignored) {}
        }).start();

        try {
            sendBroadcast(new Intent(ACTION_DEVICE_LINKED).setPackage(getPackageName()));
            FirebaseCommandService.startService(getApplicationContext());
            StrictAdminLockService.startOrUpdate(getApplicationContext());
            HeartbeatReceiver.scheduleNext(getApplicationContext());
            TimeLimitWorker.schedule(getApplicationContext());
            ReportUploadWorker.schedule(getApplicationContext());
        } catch (Throwable ignored) {}

        if (!isFinishing() && !isDestroyed()) {
            setLoading(false);
            openDash();
        }
    }

    private void openDash() {
        Intent intent = new Intent(this, DashboardActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void setLoading(boolean l) {
        if (progress != null) progress.setVisibility(l ? View.VISIBLE : View.GONE);
        if (btnGoogle != null) btnGoogle.setEnabled(!l);
        if (btnManual != null) btnManual.setEnabled(!l);
        if (etGmail != null) etGmail.setEnabled(!l);
    }
}
