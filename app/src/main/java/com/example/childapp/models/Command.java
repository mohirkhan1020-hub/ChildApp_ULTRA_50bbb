package com.example.childapp.models;

/**
 * Firebase থেকে প্যারেন্টের পাঠানো রিমোট কমান্ডের মডেল
 */
public class Command {
    private boolean active;
    private boolean lock;
    private long timestamp;

    public Command() {
        // Firebase deserialization-এর জন্য empty constructor
    }

    public Command(boolean active, long timestamp) {
        this.active = active;
        this.lock = active;
        this.timestamp = timestamp;
    }

    public boolean isActive() { return active || lock; }
    public void setActive(boolean active) { this.active = active; }

    public boolean isLock() { return lock; }
    public void setLock(boolean lock) { this.lock = lock; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
