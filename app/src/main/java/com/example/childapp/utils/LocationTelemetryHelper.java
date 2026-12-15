package com.example.childapp.utils;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class LocationTelemetryHelper {

    public interface LocationCallback {
        void onLocationReady(double lat, double lng, float accuracy);
    }

    public static int getBatteryPercent(@NonNull Context context) {
        try {
            Intent status = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status == null) return -1;
            int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) return -1;
            return Math.round((level * 100f) / scale);
        } catch (Exception e) {
            return -1;
        }
    }

    public static boolean isCharging(@NonNull Context context) {
        try {
            Intent status = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status == null) return false;
            return status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static String getNetworkType(@NonNull Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "Unknown";
            Network active = cm.getActiveNetwork();
            if (active == null) return "Offline";
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps == null) return "Offline";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile Data";
            return "Online";
        } catch (Exception e) {
            return "Unknown";
        }
    }

    public static boolean hasLocationPermission(@NonNull Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasBackgroundLocationPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return hasLocationPermission(context);
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    public static void fetchCurrentLocation(@NonNull Context context, @NonNull LocationCallback callback) {
        if (!hasLocationPermission(context)) return;

        LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;

        List<String> providers = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            providers.add(LocationManager.FUSED_PROVIDER);
        }
        providers.add(LocationManager.NETWORK_PROVIDER);
        providers.add(LocationManager.GPS_PROVIDER);

        Location best = null;
        for (String p : providers) {
            try {
                if (lm.getAllProviders().contains(p)) {
                    Location loc = lm.getLastKnownLocation(p);
                    if (loc != null && (best == null || loc.getTime() > best.getTime())) {
                        best = loc;
                    }
                }
            } catch (Exception ignored) {}
        }

        // Deliver last known location immediately so parent map never stalls on "Waiting..."
        if (best != null) {
            callback.onLocationReady(best.getLatitude(), best.getLongitude(), best.getAccuracy());
            if ((System.currentTimeMillis() - best.getTime()) < 60_000L) {
                return;
            }
        }

        // Request fresh location from all active providers (preferring fast indoor Network/Fused first)
        final AtomicBoolean freshDelivered = new AtomicBoolean(false);
        for (String p : providers) {
            try {
                if (!lm.getAllProviders().contains(p) || !lm.isProviderEnabled(p)) continue;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    lm.getCurrentLocation(p, null, context.getMainExecutor(), loc -> {
                        if (loc != null && freshDelivered.compareAndSet(false, true)) {
                            callback.onLocationReady(loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
                        }
                    });
                } else {
                    lm.requestSingleUpdate(p, new LocationListener() {
                        @Override public void onLocationChanged(@NonNull Location loc) {
                            if (freshDelivered.compareAndSet(false, true)) {
                                callback.onLocationReady(loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
                            }
                        }
                        @Override public void onStatusChanged(String pr, int s, Bundle e) {}
                        @Override public void onProviderEnabled(@NonNull String pr) {}
                        @Override public void onProviderDisabled(@NonNull String pr) {}
                    }, Looper.getMainLooper());
                }
            } catch (Exception ignored) {}
        }
    }

    public static float distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        float[] results = new float[1];
        Location.distanceBetween(lat1, lng1, lat2, lng2, results);
        return results[0];
    }
}