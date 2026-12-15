package com.example.childapp.youtube;

import android.content.Context;
import androidx.annotation.NonNull;
import com.bumptech.glide.Glide;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.model.GlideUrl;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class VpnResilientNetwork {
    public static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";
    private static volatile OkHttpClient sharedClient;
    private static volatile boolean glideRegistered = false;

    private VpnResilientNetwork() {}

    public static void initGlide(@NonNull Context context) {
        if (!glideRegistered) {
            synchronized (VpnResilientNetwork.class) {
                if (!glideRegistered) {
                    try {
                        Glide.get(context.getApplicationContext())
                                .getRegistry()
                                .replace(GlideUrl.class, InputStream.class,
                                        new OkHttpUrlLoader.Factory(getSharedClient()));
                        glideRegistered = true;
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static OkHttpClient getSharedClient() {
        if (sharedClient == null) {
            synchronized (VpnResilientNetwork.class) {
                if (sharedClient == null) {
                    sharedClient = new OkHttpClient.Builder()
                            .dns(new VpnResilientDns())
                            .cookieJar(new InMemoryCookieJar())
                            .retryOnConnectionFailure(true)
                            .connectTimeout(12, TimeUnit.SECONDS)
                            .readTimeout(18, TimeUnit.SECONDS)
                            .writeTimeout(18, TimeUnit.SECONDS)
                            .addInterceptor(chain -> {
                                Request orig = chain.request();
                                Request.Builder b = orig.newBuilder();
                                if (orig.header("User-Agent") == null) b.header("User-Agent", USER_AGENT);
                                if (orig.header("Accept-Language") == null) b.header("Accept-Language", "en-US,en;q=0.9");
                                if (orig.header("Origin") == null) b.header("Origin", "https://www.youtube.com");
                                if (orig.header("Referer") == null) b.header("Referer", "https://www.youtube.com/");
                                return chain.proceed(b.build());
                            }).build();
                }
            }
        }
        return sharedClient;
    }

    public static final class InMemoryCookieJar implements CookieJar {
        private final Map<String, List<Cookie>> store = new ConcurrentHashMap<>();

        @Override
        public void saveFromResponse(@NonNull HttpUrl url, @NonNull List<Cookie> cookies) {
            if (cookies.isEmpty()) return;
            List<Cookie> list = store.computeIfAbsent(url.host(), k -> new ArrayList<>());
            synchronized (list) {
                for (Cookie c : cookies) {
                    for (int i = list.size() - 1; i >= 0; i--) {
                        if (list.get(i).name().equals(c.name())) list.remove(i);
                    }
                    list.add(c);
                }
            }
        }

        @NonNull
        @Override
        public List<Cookie> loadForRequest(@NonNull HttpUrl url) {
            List<Cookie> res = new ArrayList<>();
            String host = url.host();
            if (host.contains("youtube.com") || host.contains("google.com")) {
                HttpUrl base = HttpUrl.parse("https://www.youtube.com");
                if (base != null) {
                    Cookie c1 = Cookie.parse(base, "CONSENT=YES+cb.20210328-17-p0.en+FX+667; Domain=.youtube.com; Path=/");
                    Cookie c2 = Cookie.parse(base, "SOCS=CAI; Domain=.youtube.com; Path=/");
                    if (c1 != null) res.add(c1);
                    if (c2 != null) res.add(c2);
                }
            }
            for (Map.Entry<String, List<Cookie>> e : store.entrySet()) {
                if (host.equals(e.getKey()) || host.endsWith("." + e.getKey())) {
                    synchronized (e.getValue()) { res.addAll(e.getValue()); }
                }
            }
            return res;
        }
    }

    public static final class VpnResilientDns implements Dns {
        private static final class Entry {
            final long exp;
            final List<InetAddress> ips;
            Entry(long e, List<InetAddress> i) { exp = e; ips = i; }
        }

        private final Map<String, Entry> cache = new ConcurrentHashMap<>();
        private final OkHttpClient doh = new OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .build();

        @NonNull
        @Override
        public List<InetAddress> lookup(@NonNull String hostname) throws UnknownHostException {
            long now = System.currentTimeMillis();
            Entry cached = cache.get(hostname);
            if (cached != null && now < cached.exp && !cached.ips.isEmpty()) return cached.ips;

            try {
                List<InetAddress> sys = new ArrayList<>(Dns.SYSTEM.lookup(hostname));
                if (!sys.isEmpty()) {
                    Collections.sort(sys, (a, b) -> Integer.compare(a instanceof Inet4Address ? 0 : 1, b instanceof Inet4Address ? 0 : 1));
                    cache.put(hostname, new Entry(now + 1_800_000L, sys));
                    return sys;
                }
            } catch (Exception ignored) {}

            for (String ep : new String[]{
                    "https://1.1.1.1/dns-query?name=" + hostname + "&type=A",
                    "https://8.8.8.8/dns-query?name=" + hostname + "&type=A"
            }) {
                try (Response r = doh.newCall(new Request.Builder().url(ep).header("Accept", "application/dns-json").build()).execute()) {
                    if (r.isSuccessful() && r.body() != null) {
                        JSONArray ans = new JSONObject(r.body().string()).optJSONArray("Answer");
                        List<InetAddress> ips = new ArrayList<>();
                        if (ans != null) {
                            for (int i = 0; i < ans.length(); i++) {
                                JSONObject o = ans.optJSONObject(i);
                                if (o != null && o.optInt("type") == 1) {
                                    String ip = o.optString("data", "").trim();
                                    if (!ip.isEmpty()) ips.add(InetAddress.getByName(ip));
                                }
                            }
                        }
                        if (!ips.isEmpty()) {
                            cache.put(hostname, new Entry(now + 1_800_000L, ips));
                            return ips;
                        }
                    }
                } catch (Exception ignored) {}
            }
            throw new UnknownHostException("Unable to resolve " + hostname);
        }
    }
}
