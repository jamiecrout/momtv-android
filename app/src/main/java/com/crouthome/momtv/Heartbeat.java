package com.crouthome.momtv;

import android.util.Xml;

import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reports what the app is doing to Home Assistant (a small JSON POST to a webhook).
 * Everything runs on one background thread and every failure is swallowed, so reporting
 * can never disturb playback. If no webhook address was built in, it does nothing.
 */
final class Heartbeat {

    private static final long GUIDE_REFRESH_MS = 15 * 60 * 1000;
    private static final long MIN_GAP_MS = 1000;
    private static final int TIMEOUT_MS = 4000;

    private static final class Entry {
        long start;
        long stop;
        String text;
    }

    private final String url;
    private final String version;
    private final String guideUrl;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    // Only touched on the background thread.
    private List<Entry> guide = new ArrayList<>();
    private long guideFetchedAt = 0;

    // Only touched on the main thread.
    private long lastSentAt = 0;

    Heartbeat(String url, String version, String streamUrl) {
        this.url = url;
        this.version = version;
        this.guideUrl = guideUrlFrom(streamUrl);
    }

    boolean enabled() {
        return url != null && !url.isEmpty();
    }

    /** Send a report. Unless force is true, reports less than a second apart are dropped. */
    void send(boolean force, String state, boolean playing, boolean foreground,
              String error, long positionMs) {
        if (!enabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - lastSentAt < MIN_GAP_MS) {
            return;
        }
        lastSentAt = now;
        final String s = state;
        final boolean p = playing;
        final boolean f = foreground;
        final String e = error == null ? "" : error;
        final long pos = positionMs;
        try {
            exec.execute(() -> post(s, p, f, e, pos));
        } catch (RuntimeException ignored) {
            // executor already shut down
        }
    }

    /** Let queued reports finish, then stop the thread. */
    void shutdown() {
        exec.shutdown();
    }

    private void post(String state, boolean playing, boolean foreground, String error, long pos) {
        try {
            refreshGuideIfStale();
            JSONObject o = new JSONObject();
            o.put("state", state);
            o.put("playing", playing);
            o.put("foreground", foreground);
            o.put("program", currentProgram());
            o.put("version", version);
            o.put("error", error.length() > 100 ? error.substring(0, 100) : error);
            o.put("position_ms", pos);
            byte[] body = o.toString().getBytes(StandardCharsets.UTF_8);

            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
                c.getResponseCode();
            } finally {
                c.disconnect();
            }
        } catch (Exception ignored) {
            // Home Assistant unreachable: just try again at the next report.
        }
    }

    private String currentProgram() {
        long now = System.currentTimeMillis();
        for (Entry e : guide) {
            if (e.start <= now && now < e.stop) {
                return e.text;
            }
        }
        return "";
    }

    private void refreshGuideIfStale() {
        long now = System.currentTimeMillis();
        if (guideUrl == null || (guideFetchedAt != 0 && now - guideFetchedAt < GUIDE_REFRESH_MS)) {
            return;
        }
        guideFetchedAt = now; // also throttles retries after a failure
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(guideUrl).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(15000);
            try (InputStream in = c.getInputStream()) {
                List<Entry> parsed = parseGuide(in);
                if (!parsed.isEmpty()) {
                    guide = parsed;
                }
            }
        } catch (Exception ignored) {
            // keep the old guide
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    /** Reads the programmes of channel 1 (XMLTV channel ids start with "C1.") from the guide. */
    private static List<Entry> parseGuide(InputStream in) throws Exception {
        List<Entry> out = new ArrayList<>();
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
        XmlPullParser p = Xml.newPullParser();
        p.setInput(in, null);
        Entry cur = null;
        String tag = null;
        String title = null;
        String sub = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                tag = p.getName();
                if ("programme".equals(tag)) {
                    String ch = p.getAttributeValue(null, "channel");
                    if (ch != null && ch.startsWith("C1.")) {
                        cur = new Entry();
                        cur.start = fmt.parse(p.getAttributeValue(null, "start")).getTime();
                        cur.stop = fmt.parse(p.getAttributeValue(null, "stop")).getTime();
                        title = null;
                        sub = null;
                    } else {
                        cur = null;
                    }
                }
            } else if (ev == XmlPullParser.TEXT && cur != null) {
                if ("title".equals(tag) && title == null) {
                    title = p.getText().trim();
                } else if ("sub-title".equals(tag) && sub == null) {
                    sub = p.getText().trim();
                }
            } else if (ev == XmlPullParser.END_TAG) {
                if ("programme".equals(p.getName()) && cur != null) {
                    String text = (sub != null && !sub.isEmpty()) ? sub : (title == null ? "" : title);
                    cur.text = text.length() > 200 ? text.substring(0, 200) : text;
                    out.add(cur);
                    cur = null;
                }
                tag = null;
            }
        }
        return out;
    }

    /** The guide lives on the same server as the stream, at /iptv/xmltv.xml. */
    private static String guideUrlFrom(String streamUrl) {
        try {
            URL u = new URL(streamUrl);
            return u.getProtocol() + "://" + u.getAuthority() + "/iptv/xmltv.xml";
        } catch (Exception e) {
            return null;
        }
    }
}
