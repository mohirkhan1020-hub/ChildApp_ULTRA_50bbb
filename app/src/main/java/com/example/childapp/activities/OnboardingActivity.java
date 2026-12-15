package com.example.childapp.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.childapp.R;
import com.example.childapp.adapters.OnboardingAdapter;
import com.example.childapp.utils.FirebaseHelper;
import com.example.childapp.utils.PermissionHelper;
import com.example.childapp.utils.PrefsHelper;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.Arrays;
import java.util.List;

// [1] OnboardingActivity: 4 slides ViewPager2 + auto-routing
public class OnboardingActivity extends AppCompatActivity {

    private ViewPager2 viewPager;
    private MaterialButton btnSkip;
    private MaterialButton btnNext;
    private PrefsHelper prefsHelper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefsHelper = new PrefsHelper(this);

        // Firebase Anonymous Auth background login
        new FirebaseHelper(this).ensureSignedIn(null);

        if (prefsHelper.isOnboardingDone()) {
            routeToNextScreen();
            return;
        }

        setContentView(R.layout.activity_onboarding);
        viewPager = findViewById(R.id.viewPagerOnboarding);
        TabLayout tabDots = findViewById(R.id.tabDots);
        btnSkip = findViewById(R.id.btnSkip);
        btnNext = findViewById(R.id.btnNext);

        List<OnboardingAdapter.SlideItem> slides = Arrays.asList(
                new OnboardingAdapter.SlideItem(R.drawable.ic_shield_lock, R.string.onboard_title_1, R.string.onboard_desc_1),
                new OnboardingAdapter.SlideItem(R.drawable.ic_timer, R.string.onboard_title_2, R.string.onboard_desc_2),
                new OnboardingAdapter.SlideItem(R.drawable.ic_bedtime, R.string.onboard_title_3, R.string.onboard_desc_3),
                new OnboardingAdapter.SlideItem(R.drawable.ic_family_link, R.string.onboard_title_4, R.string.onboard_desc_4)
        );

        viewPager.setAdapter(new OnboardingAdapter(slides));
        new TabLayoutMediator(tabDots, viewPager, (tab, position) -> {}).attach();

        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (position == slides.size() - 1) {
                    btnNext.setText(R.string.btn_get_started);
                    btnSkip.setVisibility(View.INVISIBLE);
                } else {
                    btnNext.setText(R.string.btn_next);
                    btnSkip.setVisibility(View.VISIBLE);
                }
            }
        });

        btnSkip.setOnClickListener(v -> finishOnboarding());
        btnNext.setOnClickListener(v -> {
            int current = viewPager.getCurrentItem();
            if (current < slides.size() - 1) {
                viewPager.setCurrentItem(current + 1, true);
            } else {
                finishOnboarding();
            }
        });
    }

    private void finishOnboarding() {
        prefsHelper.setOnboardingDone(true);
        routeToNextScreen();
    }

    private void routeToNextScreen() {
        Intent intent;
        if (!PermissionHelper.hasAllPermissions(this)) {
            intent = new Intent(this, PermissionsActivity.class);
        } else if (!prefsHelper.isDeviceLinked()) {
            intent = new Intent(this, LinkDeviceActivity.class);
        } else {
            intent = new Intent(this, DashboardActivity.class);
        }
        startActivity(intent);
        finish();
    }
}
