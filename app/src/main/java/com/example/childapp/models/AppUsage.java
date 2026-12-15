package com.example.childapp.models;

/**
 * অ্যাপ ব্যবহারের ডেটা মডেল (Firebase ও লোকাল রিপোর্টের জন্য)
 */
public class AppUsage {
    private String packageName;
    private String appName;
    private long usageMinutes;
    private String date;

    public AppUsage() {
        // Firebase deserialization-এর জন্য empty constructor প্রয়োজন
    }

    public AppUsage(String packageName, String appName, long usageMinutes, String date) {
        this.packageName = packageName;
        this.appName = appName;
        this.usageMinutes = usageMinutes;
        this.date = date;
    }

    public String getPackageName() { return packageName; }
    public void setPackageName(String packageName) { this.packageName = packageName; }

    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }

    public long getUsageMinutes() { return usageMinutes; }
    public void setUsageMinutes(long usageMinutes) { this.usageMinutes = usageMinutes; }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
}
