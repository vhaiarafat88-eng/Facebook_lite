package smart.earning.z;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NumberPanel {

    public static final String BASE_URL = "https://api.2oo9.cloud/MXS47FLFX0U/tnevs/@public/api";
    public static final String AUTH_HEADER = "mauthapi";
    private static final String PREF_NAME = "voltx_panel_prefs";
    private static final String KEY_API = "panel_api_key";
    private static final String KEY_RANGE = "selected_range";
    private static final String KEY_SAVED = "saved_numbers_json";
    private static final long WATCH_DURATION_MS = 20L * 60L * 1000L;
    private static final long POLL_INTERVAL_MS = 4000L;

    private static final Set<String> panelUsed = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> activeWatchers = Collections.synchronizedSet(new HashSet<>());
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final String[] BLOCKED_SIDS = {"instagram", "whatsapp", "tiktok", "telegram", "snapchat", "twitter", "google", "youtube"};
    private static final String[] FB_KEYWORDS = {"facebook", "fb-", "fb ", "فيسبوك", "ফেসবুক", "फेसबुक"};

    private static final Pattern P_KEY = Pattern.compile("(?:FB[-\\s:]?|code(?:\\s+is|\\s+est\\s+le)?[:\\s]+)(\\d{4,8})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_SPLIT = Pattern.compile("\\b(\\d{3})[\\s-](\\d{3})\\b");
    private static final Pattern P_FALLBACK = Pattern.compile("\\b(\\d{4,8})\\b");

    public static class ConsoleHit {
        public String sid, range, message, otpPreview;
        public long time;
    }

    public static class SavedNum {
        public String number;
        public String otpStatus; // "Monitoring", "OTP: 123456", "Expired"
        public String otpCode;
        public long expireTime;
    }

    public interface OtpCallback {
        void onUpdate();
    }

    static {
        System.setProperty("java.net.preferIPv4Stack", "true");
    }

    public static String getApiKey(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString(KEY_API, "MJMUGO5RU9O");
    }

    public static void setApiKey(Context ctx, String key) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_API, key.trim()).apply();
    }

    public static String getSelectedRange(Context ctx) {
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_RANGE, "");
    }

    public static void setSelectedRange(Context ctx, String range) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_RANGE, range.trim().toUpperCase(Locale.US)).apply();
    }

    public static boolean isValidRange(String range) {
        if (range == null) return false;
        String up = range.trim().toUpperCase(Locale.US);
        int xCount = 0;
        for (int i = 0; i < up.length(); i++) if (up.charAt(i) == 'X') xCount++;
        return xCount >= 2 && up.replace("X", "").matches("\\d+");
    }

    // ═══════════════════════════════════════════════════════
    //   HTTP CLIENT (PURE JAVA - ZERO LIBS)
    // ═══════════════════════════════════════════════════════
    private static String httpRequest(Context ctx, String endpoint, String method, String jsonBody) throws Exception {
        URL url = new URL(BASE_URL + endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty(AUTH_HEADER, getApiKey(ctx));
        conn.setRequestProperty("Accept", "application/json");
        if (jsonBody != null) {
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            byte[] out = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(out);
            }
        }
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        conn.disconnect();
        return sb.toString();
    }

    // 1. GET /liveaccess (Facebook রেঞ্জ ফিল্টার)
    public static List<String> fetchLiveRanges(Context ctx) {
        List<String> ranges = new ArrayList<>();
        try {
            String res = httpRequest(ctx, "/liveaccess", "GET", null);
            JSONObject root = new JSONObject(res);
            JSONObject data = root.optJSONObject("data");
            JSONArray services = data != null ? data.optJSONArray("services") : null;
            if (services != null) {
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < services.length(); i++) {
                    JSONObject svc = services.optJSONObject(i);
                    if (svc == null) continue;
                    String sid = svc.optString("sid", "");
                    if (sid.equalsIgnoreCase("FACEBOOK")) {
                        JSONArray arr = svc.optJSONArray("ranges");
                        if (arr != null) {
                            for (int j = 0; j < arr.length(); j++) {
                                String r = arr.optString(j, "").trim().toUpperCase(Locale.US);
                                if (!r.isEmpty() && seen.add(r)) ranges.add(r);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return ranges;
    }

    // 2. GET /console (Facebook হিট ফিল্টার + ডি-ডুপ + ১০০ লিমিট)
    public static List<ConsoleHit> fetchConsoleHits(Context ctx) {
        List<ConsoleHit> hits = new ArrayList<>();
        try {
            String res = httpRequest(ctx, "/console", "GET", null);
            JSONObject root = new JSONObject(res);
            JSONObject data = root.optJSONObject("data");
            JSONArray arr = data != null ? data.optJSONArray("hits") : null;
            if (arr != null) {
                Map<String, ConsoleHit> dedup = new LinkedHashMap<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String sid = o.optString("sid", "");
                    String range = o.optString("range", "").toUpperCase(Locale.US);
                    String msg = o.optString("message", "");
                    long time = o.optLong("time", 0L);

                    String lowSid = sid.toLowerCase(Locale.US);
                    boolean blocked = false;
                    for (String b : BLOCKED_SIDS) {
                        if (lowSid.contains(b)) { blocked = true; break; }
                    }
                    if (blocked) continue;

                    String lowAll = (sid + " " + msg).toLowerCase(Locale.US);
                    boolean isFb = false;
                    for (String k : FB_KEYWORDS) {
                        if (lowAll.contains(k)) { isFb = true; break; }
                    }
                    if (!isFb) continue;

                    String key = sid + "|" + range + "|" + time + "|" + msg;
                    if (!dedup.containsKey(key)) {
                        ConsoleHit h = new ConsoleHit();
                        h.sid = sid; h.range = range; h.message = msg; h.time = time;
                        h.otpPreview = extractOtp(o, msg);
                        dedup.put(key, h);
                    }
                }
                hits.addAll(dedup.values());
                Collections.sort(hits, (a, b) -> Long.compare(b.time, a.time));
                if (hits.size() > 100) hits = new ArrayList<>(hits.subList(0, 100));
            }
        } catch (Exception ignored) {}
        return hits;
    }

    // 3. POST /getnum (৫ বার রিট্রাই + panelUsed চেক + অটো রেঞ্জ)
    public static String getNumber(Context ctx, String range) {
        String targetRange = (range != null && !range.trim().isEmpty()) ? range.trim() : getSelectedRange(ctx);
        if (targetRange.isEmpty()) {
            List<String> live = fetchLiveRanges(ctx);
            if (!live.isEmpty()) {
                targetRange = live.get(0);
                setSelectedRange(ctx, targetRange);
            } else {
                return null;
            }
        }
        // VOLTX API: rid থেকে শেষের XXX বাদ দিয়ে পাঠানো
        String rid = targetRange.replaceAll("[Xx]+$", "").replaceAll("\\D", "");
        if (rid.isEmpty()) rid = targetRange;

        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                String body = new JSONObject().put("rid", rid).toString();
                String res = httpRequest(ctx, "/getnum", "POST", body);
                JSONObject root = new JSONObject(res);
                JSONObject meta = root.optJSONObject("meta");
                JSONObject data = root.optJSONObject("data");
                if (meta != null && meta.optInt("code", 0) == 200 && data != null) {
                    String raw = data.optString("full_number", data.optString("no_plus_number", ""));
                    String digits = raw.replaceAll("\\D", "");
                    if (!digits.isEmpty() && panelUsed.add(digits)) {
                        return digits;
                    }
                }
            } catch (Exception ignored) {}
            try { Thread.sleep(800); } catch (InterruptedException ignored) { break; }
        }
        return null;
    }

    // 4. GET /success-otp (সব JSON ফরম্যাট সাপোর্ট)
    public static List<JSONObject> fetchOtps(Context ctx) {
        List<JSONObject> list = new ArrayList<>();
        try {
            String res = httpRequest(ctx, "/success-otp", "GET", null).trim();
            JSONArray arr = null;
            if (res.startsWith("[")) {
                arr = new JSONArray(res);
            } else if (res.startsWith("{")) {
                JSONObject root = new JSONObject(res);
                Object d = root.opt("data");
                if (d instanceof JSONArray) {
                    arr = (JSONArray) d;
                } else if (d instanceof JSONObject) {
                    JSONObject dobj = (JSONObject) d;
                    arr = dobj.optJSONArray("otps");
                    if (arr == null) arr = dobj.optJSONArray("hits");
                }
            }
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) list.add(o);
                }
            }
        } catch (Exception ignored) {}
        return list;
    }

    // 4-লেভেল স্মার্ট OTP এক্সট্রাকশন
    public static String extractOtp(JSONObject obj, String message) {
        if (obj != null) {
            String direct = obj.optString("otp", "").replaceAll("\\D", "");
            if (direct.length() >= 4 && direct.length() <= 8) return direct;
        }
        if (message == null || message.isEmpty()) return "";
        Matcher m1 = P_KEY.matcher(message);
        if (m1.find()) return m1.group(1);
        Matcher m2 = P_SPLIT.matcher(message);
        if (m2.find()) return m2.group(1) + m2.group(2);
        Matcher m3 = P_FALLBACK.matcher(message);
        if (m3.find()) return m3.group(1);
        return "";
    }

    private static String otpFingerprint(JSONObject o, String phone, String sid, String msg) {
        String id = o.optString("otp_id", "").trim();
        if (!id.isEmpty()) return id;
        return String.valueOf((phone + "|" + sid + "|" + msg).hashCode());
    }

    // 20-মিনিটের লাইভ OTP ওয়াচার
    public static void startOtpWatcher(final Context appCtx, final String rawNum, final OtpCallback cb) {
        if (rawNum == null || rawNum.isEmpty() || !activeWatchers.add(rawNum)) return;

        new Thread(() -> {
            try {
                // পুরানো মেসেজ বাদ দেওয়ার জন্য স্ন্যাপশট
                Set<String> oldPrints = new HashSet<>();
                for (JSONObject o : fetchOtps(appCtx)) {
                    String p = o.optString("number", o.optString("phone", "")).replaceAll("\\D", "");
                    String sid = o.optString("sid", o.optString("service", ""));
                    String msg = o.optString("message", o.optString("sms", o.optString("code", "")));
                    if (p.contains(rawNum) || rawNum.contains(p)) {
                        oldPrints.add(otpFingerprint(o, p, sid, msg));
                    }
                }

                long deadline = System.currentTimeMillis() + WATCH_DURATION_MS;
                boolean found = false;

                while (System.currentTimeMillis() < deadline) {
                    try { Thread.sleep(POLL_INTERVAL_MS); } catch (InterruptedException e) { break; }

                    for (JSONObject o : fetchOtps(appCtx)) {
                        String p = o.optString("number", o.optString("phone", "")).replaceAll("\\D", "");
                        if (p.isEmpty() || (!p.contains(rawNum) && !rawNum.contains(p))) continue;

                        String sid = o.optString("sid", o.optString("service", ""));
                        String msg = o.optString("message", o.optString("sms", o.optString("code", "")));
                        String fp = otpFingerprint(o, p, sid, msg);
                        if (oldPrints.contains(fp)) continue;

                        String code = extractOtp(o, msg);
                        if (!code.isEmpty()) {
                            updateSavedOtp(appCtx, rawNum, "OTP: " + code, code, 0L);
                            copyToClipboard(appCtx, code);
                            mainHandler.post(() -> {
                                Toast.makeText(appCtx, "✅ OTP পাওয়া গেছে: " + code + " (কপি হয়েছে)", Toast.LENGTH_LONG).show();
                                if (cb != null) cb.onUpdate();
                            });
                            found = true;
                            break;
                        }
                    }
                    if (found) break;
                }

                if (!found) {
                    updateSavedOtp(appCtx, rawNum, "Expired", "", 0L);
                    mainHandler.post(() -> { if (cb != null) cb.onUpdate(); });
                }
            } finally {
                activeWatchers.remove(rawNum);
            }
        }).start();
    }

    // ═══════════════════════════════════════════════════════
    //   SAVED NUMBERS (SharedPreferences)
    // ═══════════════════════════════════════════════════════
    public static synchronized List<SavedNum> loadSavedNumbers(Context ctx) {
        List<SavedNum> list = new ArrayList<>();
        try {
            String raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_SAVED, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                SavedNum s = new SavedNum();
                s.number = o.optString("number", "");
                s.otpStatus = o.optString("status", "Monitoring");
                s.otpCode = o.optString("code", "");
                s.expireTime = o.optLong("expire", 0L);
                list.add(s);
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static synchronized void writeSavedNumbers(Context ctx, List<SavedNum> list) {
        try {
            JSONArray arr = new JSONArray();
            for (SavedNum s : list) {
                JSONObject o = new JSONObject();
                o.put("number", s.number);
                o.put("status", s.otpStatus);
                o.put("code", s.otpCode);
                o.put("expire", s.expireTime);
                arr.put(o);
            }
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_SAVED, arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized void addSavedNumber(Context ctx, String digits) {
        List<SavedNum> list = loadSavedNumbers(ctx);
        SavedNum s = new SavedNum();
        s.number = digits;
        s.otpStatus = "Monitoring";
        s.otpCode = "";
        s.expireTime = System.currentTimeMillis() + WATCH_DURATION_MS;
        list.add(0, s);
        if (list.size() > 60) list = new ArrayList<>(list.subList(0, 60));
        writeSavedNumbers(ctx, list);
    }

    public static synchronized void updateSavedOtp(Context ctx, String digits, String status, String code, long expire) {
        List<SavedNum> list = loadSavedNumbers(ctx);
        for (SavedNum s : list) {
            if (s.number.equals(digits)) {
                s.otpStatus = status;
                s.otpCode = code;
                s.expireTime = expire;
                break;
            }
        }
        writeSavedNumbers(ctx, list);
    }

    public static synchronized void deleteSavedNumber(Context ctx, String digits) {
        List<SavedNum> list = loadSavedNumbers(ctx);
        list.removeIf(s -> s.number.equals(digits));
        writeSavedNumbers(ctx, list);
    }

    public static synchronized void deleteAllSaved(Context ctx) {
        writeSavedNumbers(ctx, new ArrayList<>());
    }

    public static void copyToClipboard(Context ctx, String text) {
        mainHandler.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("voltx", text));
            } catch (Exception ignored) {}
        });
    }

    // ═══════════════════════════════════════════════════════
    //   COUNTRY LOOKUP (LONGEST-PREFIX MATCH)
    // ═══════════════════════════════════════════════════════
    public static class CountryLookup {
        private static final Map<String, String> MAP = new HashMap<>();
        static {
            MAP.put("1", "🇺🇸 USA/CA"); MAP.put("7", "🇷🇺 Russia"); MAP.put("20", "🇪🇬 Egypt");
            MAP.put("27", "🇿🇦 South Africa"); MAP.put("31", "🇳🇱 Netherlands"); MAP.put("33", "🇫🇷 France");
            MAP.put("34", "🇪🇸 Spain"); MAP.put("39", "🇮🇹 Italy"); MAP.put("44", "🇬🇧 UK");
            MAP.put("48", "🇵🇱 Poland"); MAP.put("49", "🇩🇪 Germany"); MAP.put("55", "🇧🇷 Brazil");
            MAP.put("60", "🇲🇾 Malaysia"); MAP.put("62", "🇮🇩 Indonesia"); MAP.put("63", "🇵🇭 Philippines");
            MAP.put("66", "🇹🇭 Thailand"); MAP.put("84", "🇻🇳 Vietnam"); MAP.put("90", "🇹🇷 Turkey");
            MAP.put("91", "🇮🇳 India"); MAP.put("92", "🇵🇰 Pakistan"); MAP.put("93", "🇦🇫 Afghanistan");
            MAP.put("212", "🇲🇦 Morocco"); MAP.put("213", "🇩🇿 Algeria"); MAP.put("225", "🇨🇮 Ivory Coast");
            MAP.put("228", "🇹🇬 Togo"); MAP.put("234", "🇳🇬 Nigeria"); MAP.put("237", "🇨🇲 Cameroon");
            MAP.put("243", "🇨🇩 DR Congo"); MAP.put("254", "🇰🇪 Kenya"); MAP.put("255", "🇹🇿 Tanzania");
            MAP.put("256", "🇺🇬 Uganda"); MAP.put("261", "🇲🇬 Madagascar"); MAP.put("380", "🇺🇦 Ukraine");
            MAP.put("855", "🇰🇭 Cambodia"); MAP.put("880", "🇧🇩 Bangladesh"); MAP.put("964", "🇮🇶 Iraq");
            MAP.put("966", "🇸🇦 Saudi"); MAP.put("971", "🇦🇪 UAE"); MAP.put("998", "🇺🇿 Uzbekistan");
        }

        public static String lookup(String rangeOrDigits) {
            String d = rangeOrDigits.replaceAll("\\D", "");
            for (int len = Math.min(4, d.length()); len >= 1; len--) {
                String p = d.substring(0, len);
                if (MAP.containsKey(p)) return MAP.get(p);
            }
            return "🌍 Global";
        }

        public static String[] stripCountryCode(String fullDigits) {
            String d = fullDigits.replaceAll("\\D", "");
            for (int len = Math.min(4, d.length()); len >= 1; len--) {
                String p = d.substring(0, len);
                if (MAP.containsKey(p)) return new String[]{p, d.substring(len)};
            }
            return new String[]{"", d};
        }
    }
}