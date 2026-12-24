package com.storageplanner.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import com.storageplanner.core.Json;
import com.storageplanner.core.Report;
import com.storageplanner.core.Takeout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The optional Google account features: sign-in (OAuth 2.0 with PKCE in the browser, no extra library), the account's
 * storage (Drive's about.get storageQuota) and the Google Photos Picker (the user picks photos in Google Photos; the
 * app downloads those, checks them on the phone and forgets them).
 *
 * <p>Needs a one-time setup that only the owner of the app can do (a Google Cloud OAuth client: docs/GOOGLE-PHOTOS.md);
 * until a client ID is saved in Settings (or built in below) these features say "Needs setup" and nothing is sent.
 * Requests go only to Google (accounts.google.com, oauth2.googleapis.com, www.googleapis.com, photospicker.googleapis.com
 * and the picked photos' addresses), only after the user signed in. The sign-in is kept on the phone only.
 */
final class GoogleAccount {
    private GoogleAccount() {}

    /** An OAuth client ID built into the app; empty: the one saved in Settings is used. */
    static final String BUILT_IN_CLIENT_ID = "";

    static final String SCOPE_PICKER = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly";
    /** The narrowest Drive scope (only files this app made; it makes none). Enough for about.get, which gives the storage. */
    static final String SCOPE_DRIVE = "https://www.googleapis.com/auth/drive.file";
    /** Android OAuth clients: the package name as the scheme (custom URI scheme turned on for the client). */
    static final String REDIRECT_APP = "com.storageplanner:/oauth2redirect";
    static final String AUTH = "https://accounts.google.com/o/oauth2/v2/auth", TOKEN = "https://oauth2.googleapis.com/token",
            REVOKE = "https://oauth2.googleapis.com/revoke";

    static volatile String status = "";
    static volatile boolean busy;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("google", Context.MODE_PRIVATE); }

    static String clientId(Context c) {
        String s = p(c).getString("client_id", "").trim();
        return s.isEmpty() ? BUILT_IN_CLIENT_ID : s;
    }

    static String clientSecret(Context c) { return p(c).getString("client_secret", "").trim(); }

    static void setClient(Context c, String id, String secret) {
        String old = clientId(c);
        p(c).edit().putString("client_id", id == null ? "" : id.trim()).putString("client_secret", secret == null ? "" : secret.trim()).apply();
        if (!old.equals(clientId(c))) forget(c);                        // another client: the old sign-in does not work with it
    }

    static boolean configured(Context c) { return clientId(c).endsWith(".apps.googleusercontent.com"); }

    static boolean signedIn(Context c) { return configured(c) && !p(c).getString("refresh", "").isEmpty(); }

    static String email(Context c) { return p(c).getString("email", ""); }

    /** Desktop-app clients (with a secret) sign in through a loopback address; Android clients through the app's scheme. */
    static boolean loopback(Context c) { return !clientSecret(c).isEmpty(); }

    // ------------------------------------------------------------------ sign in
    static void signIn(final MainActivity a) {
        if (!configured(a)) { a.toast("Set up Google sign-in first (Settings > Google account)."); return; }
        if (busy) { a.toast("Already signing in."); return; }
        SecureRandom r = new SecureRandom();
        byte[] v = new byte[48]; r.nextBytes(v);
        final String verifier = b64(v);
        byte[] st = new byte[16]; r.nextBytes(st);
        final String state = b64(st);
        final String challenge;
        try { challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))); }
        catch (Exception e) { a.toast("Cannot sign in on this phone."); return; }
        status = "Signing in… Finish in the browser, then come back here.";
        if (!loopback(a)) {
            p(a).edit().putString("verifier", verifier).putString("state", state).putString("redirect", REDIRECT_APP).apply();
            openBrowser(a, authUrl(a, REDIRECT_APP, challenge, state));
            return;
        }
        busy = true;
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                ServerSocket ss = null;
                try {
                    ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
                    ss.setSoTimeout(5 * 60 * 1000);
                    final String redirect = "http://127.0.0.1:" + ss.getLocalPort();
                    final String url = authUrl(app, redirect, challenge, state);
                    GPhotosRun.UI.post(new Runnable() { public void run() { openBrowser(a, url); } });
                    Socket s = ss.accept();
                    String line = readLine(s.getInputStream());
                    String q = line.contains("?") ? line.substring(line.indexOf('?') + 1).split(" ")[0] : "";
                    Uri u = Uri.parse("http://x/?" + q);
                    String page = "<html><body style='font-family:sans-serif;padding:2em'><h2>Storage Planner</h2><p>"
                            + (u.getQueryParameter("code") != null ? "Signed in. You can go back to Storage Planner now." : "Sign-in did not finish. Go back to Storage Planner and try again.")
                            + "</p></body></html>";
                    byte[] body = page.getBytes(StandardCharsets.UTF_8);
                    OutputStream o = s.getOutputStream();
                    o.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    o.write(body);
                    o.flush();
                    s.close();
                    finish(app, u, verifier, state, redirect);
                } catch (Throwable t) {
                    status = "Sign-in did not finish: " + msg(t);
                    LabLog.error(app, "Google sign-in (loopback)", t);
                } finally {
                    busy = false;
                    if (ss != null) try { ss.close(); } catch (Throwable ignored) {}
                    GPhotosRun.changed();
                }
            }
        }, "google-signin").start();
    }

    private static String authUrl(Context c, String redirect, String challenge, String state) {
        return AUTH + "?client_id=" + enc(clientId(c)) + "&redirect_uri=" + enc(redirect) + "&response_type=code"
                + "&scope=" + enc(SCOPE_PICKER + " " + SCOPE_DRIVE) + "&code_challenge=" + challenge + "&code_challenge_method=S256"
                + "&state=" + state + "&include_granted_scopes=true&prompt=consent";
    }

    private static void openBrowser(MainActivity a, String url) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Throwable t) { status = "No browser on this phone to sign in with."; a.refreshTop(); }
    }

    /** The browser came back to the app ({@link OAuthActivity}) with the answer of an Android-client sign-in. */
    static void onRedirect(final Context c, final Uri u) {
        final Context app = c.getApplicationContext();
        final String verifier = p(app).getString("verifier", ""), state = p(app).getString("state", ""), redirect = p(app).getString("redirect", REDIRECT_APP);
        p(app).edit().remove("verifier").remove("state").apply();
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                try { finish(app, u, verifier, state, redirect); }
                catch (Throwable t) { status = "Sign-in did not finish: " + msg(t); LabLog.error(app, "Google sign-in", t); }
                finally { busy = false; GPhotosRun.changed(); }
            }
        }, "google-signin").start();
    }

    private static void finish(Context app, Uri u, String verifier, String state, String redirect) throws Exception {
        String err = u.getQueryParameter("error");
        if (err != null) { status = "access_denied".equals(err) ? "Sign-in cancelled." : "Google said: " + err; return; }
        String code = u.getQueryParameter("code");
        if (code == null || verifier.isEmpty() || !state.equals(u.getQueryParameter("state"))) { status = "Sign-in did not finish. Try again."; return; }
        status = "Signing in…";
        GPhotosRun.changed();
        StringBuilder f = new StringBuilder("grant_type=authorization_code&code=").append(enc(code)).append("&client_id=").append(enc(clientId(app)))
                .append("&redirect_uri=").append(enc(redirect)).append("&code_verifier=").append(enc(verifier));
        if (!clientSecret(app).isEmpty()) f.append("&client_secret=").append(enc(clientSecret(app)));
        Object t = post(TOKEN, f.toString());
        String refresh = Json.str(t, "refresh_token"), access = Json.str(t, "access_token");
        if (access == null) throw new Exception("no access token in Google's answer");
        long exp = System.currentTimeMillis() + (long) (Json.num(t, "expires_in", 3600) * 1000) - 60000;
        String scope = Json.str(t, "scope");
        p(app).edit().putString("refresh", refresh == null ? p(app).getString("refresh", "") : refresh).putString("access", access)
                .putLong("expires", exp).putString("scopes", scope == null ? "" : scope).apply();
        status = "";
        LabLog.line(app, LabLog.now() + " Google: signed in (scopes: " + scope + ")");
        try { Quota q = quota(app); status = ""; LabLog.line(app, LabLog.now() + " Google: storage " + q.line()); } catch (Throwable x) { /* shown on the screen */ }
    }

    static boolean has(Context c, String scope) {
        String s = p(c).getString("scopes", "");
        return s.isEmpty() || s.contains(scope);
    }

    static void signOut(final Context c) {
        final String tok = p(c).getString("refresh", "");
        forget(c);
        status = "";
        if (tok.isEmpty()) return;
        new Thread(new Runnable() {
            public void run() { try { post(REVOKE, "token=" + enc(tok)); } catch (Throwable ignored) {} }
        }, "google-signout").start();
    }

    private static void forget(Context c) {
        p(c).edit().remove("refresh").remove("access").remove("expires").remove("email").remove("scopes").remove("quota").apply();
    }

    /** A valid access token, refreshed when it has run out (blocking: not on the main thread). */
    static synchronized String token(Context c) throws Exception {
        if (!signedIn(c)) throw new Exception("not signed in");
        String a = p(c).getString("access", "");
        if (!a.isEmpty() && System.currentTimeMillis() < p(c).getLong("expires", 0)) return a;
        StringBuilder f = new StringBuilder("grant_type=refresh_token&refresh_token=").append(enc(p(c).getString("refresh", "")))
                .append("&client_id=").append(enc(clientId(c)));
        if (!clientSecret(c).isEmpty()) f.append("&client_secret=").append(enc(clientSecret(c)));
        Object t;
        try { t = post(TOKEN, f.toString()); }
        catch (Http e) {
            if (e.code == 400 || e.code == 401) { forget(c); throw new Exception("Your Google sign-in has run out. Sign in again."); }
            throw e;
        }
        a = Json.str(t, "access_token");
        if (a == null) throw new Exception("no access token in Google's answer");
        p(c).edit().putString("access", a).putLong("expires", System.currentTimeMillis() + (long) (Json.num(t, "expires_in", 3600) * 1000) - 60000).apply();
        return a;
    }

    // ------------------------------------------------------------------ HTTP
    static final class Http extends Exception {
        final int code;
        Http(int code, String m) { super(m); this.code = code; }
    }

    private static Object post(String url, String form) throws Exception {
        HttpURLConnection h = open(url, null);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        OutputStream o = h.getOutputStream();
        o.write(form.getBytes(StandardCharsets.UTF_8));
        o.close();
        return answer(h);
    }

    /** An authorised call to a Google API; JSON in and out. Retries once with a fresh token after a 401. */
    static Object api(Context c, String method, String url, String json) throws Exception {
        for (int attempt = 0; ; attempt++) {
            HttpURLConnection h = open(url, token(c));
            h.setRequestMethod(method);
            if (json != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                OutputStream o = h.getOutputStream();
                o.write(json.getBytes(StandardCharsets.UTF_8));
                o.close();
            }
            try { return answer(h); }
            catch (Http e) {
                if (e.code == 401 && attempt == 0) { p(c).edit().remove("access").apply(); continue; }
                throw e;
            }
        }
    }

    static HttpURLConnection open(String url, String token) throws Exception {
        if (!url.startsWith("https://")) throw new Exception("not https");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(20000);
        h.setReadTimeout(60000);
        h.setRequestProperty("User-Agent", "StoragePlanner");
        if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
        return h;
    }

    private static Object answer(HttpURLConnection h) throws Exception {
        try {
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            String body = in == null ? "" : new String(readAll(in, 8 << 20), StandardCharsets.UTF_8);
            if (code >= 400) {
                String m = null;
                try {
                    Object e = Json.parse(body);
                    Object err = ((Map<?, ?>) e).get("error");
                    if (err instanceof Map) m = Json.str(err, "message");
                    else if (err instanceof String) m = err + (Json.str(e, "error_description") != null ? ": " + Json.str(e, "error_description") : "");
                } catch (Throwable ignored) {}
                throw new Http(code, "Google answered " + code + (m != null ? " (" + m + ")" : ""));
            }
            return body.trim().isEmpty() ? new java.util.LinkedHashMap<String, Object>() : Json.parse(body);
        } finally { h.disconnect(); }
    }

    static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > max) throw new Exception("answer too large"); }
        return o.toByteArray();
    }

    private static String readLine(InputStream in) throws Exception {
        StringBuilder s = new StringBuilder();
        for (int ch; (ch = in.read()) >= 0 && ch != '\n' && s.length() < 8192; ) if (ch != '\r') s.append((char) ch);
        return s.toString();
    }

    static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }

    static String msg(Throwable t) { return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(); }

    // ------------------------------------------------------------------ storage (Drive about.get)
    static final class Quota {
        long limit = -1, usage, drive, trash;
        String email = "", name = "";
        String line() { return Report.size(usage) + (limit > 0 ? " of " + Report.size(limit) : "") + " (Drive " + Report.size(drive) + ")"; }
        /** Gmail and Google Photos together (Google does not split them): all that is not Drive. */
        long photosAndMail() { return Math.max(0, usage - drive); }
    }

    static Quota quota(Context c) throws Exception {
        Object o = api(c, "GET", "https://www.googleapis.com/drive/v3/about?fields=user(displayName,emailAddress),storageQuota", null);
        Quota q = new Quota();
        Map<String, Object> s = Json.obj(o, "storageQuota");
        if (s == null) throw new Exception("Google did not give the storage");
        q.limit = num(s.get("limit"), -1); q.usage = num(s.get("usage"), 0); q.drive = num(s.get("usageInDrive"), 0); q.trash = num(s.get("usageInDriveTrash"), 0);
        Map<String, Object> u = Json.obj(o, "user");
        if (u != null) { q.email = str(u.get("emailAddress")); q.name = str(u.get("displayName")); }
        p(c).edit().putString("email", q.email).putString("quota", q.limit + "," + q.usage + "," + q.drive + "," + q.trash + "," + System.currentTimeMillis()).apply();
        return q;
    }

    /** The storage as last read ({limit, usage, drive, trash, when}), or null. */
    static long[] lastQuota(Context c) {
        String s = p(c).getString("quota", "");
        if (s.isEmpty()) return null;
        String[] f = s.split(",");
        if (f.length < 5) return null;
        long[] v = new long[5];
        try { for (int i = 0; i < 5; i++) v[i] = Long.parseLong(f[i]); } catch (NumberFormatException e) { return null; }
        return v;
    }

    private static long num(Object o, long d) {
        try { return o instanceof String ? Long.parseLong((String) o) : o instanceof Number ? ((Number) o).longValue() : d; } catch (NumberFormatException e) { return d; }
    }

    private static String str(Object o) { return o instanceof String ? (String) o : ""; }

    // ------------------------------------------------------------------ the Google Photos Picker
    static final String PICKER = "https://photospicker.googleapis.com/v1/";

    /**
     * Starts the Picker: makes a picking session, opens Google Photos (or the browser) on it, then waits in the background
     * until the user has picked, downloads the picked photos, checks them like a Takeout export, and closes the session.
     */
    static void pick(final MainActivity a) {
        if (GPhotosRun.running) { a.toast("Wait for the current check to finish."); return; }
        status = "Opening Google Photos…";
        a.refreshTop();
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try {
                    Object s = api(app, "POST", PICKER + "sessions", "{\"pickingConfig\": {\"maxItemCount\": \"2000\"}}");
                    final String id = Json.str(s, "id"), uri = Json.str(s, "pickerUri");
                    if (id == null || uri == null) throw new Exception("Google did not start a picking session");
                    final long poll = seconds(Json.str(Json.obj(s, "pollingConfig"), "pollInterval"), 5);
                    final long timeout = seconds(Json.str(Json.obj(s, "pollingConfig"), "timeoutIn"), 1800);
                    LabLog.line(app, LabLog.now() + " Google Photos Picker: session started");
                    GPhotosRun.UI.post(new Runnable() {
                        public void run() {
                            status = "";
                            GPhotosRun.startJob(app, GooglePhotos.PICKED, new Runnable() { public void run() { picked(app, id, poll, timeout); } });
                            try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri))); }
                            catch (Throwable t) { a.toast("Could not open Google Photos."); }
                        }
                    });
                } catch (Throwable t) {
                    status = "Could not open the picker: " + msg(t);
                    LabLog.error(app, "Google Photos Picker", t);
                    GPhotosRun.changed();
                }
            }
        }, "google-picker").start();
    }

    private static long seconds(String s, long d) {
        if (s == null) return d;
        try { return (long) Math.ceil(Double.parseDouble(s.replace("s", ""))); } catch (NumberFormatException e) { return d; }
    }

    /** The background part of {@link #pick} (runs in GPhotosRun's service). */
    private static void picked(Context app, String id, long poll, long timeout) {
        try {
            GPhotosRun.stage = "Waiting for you to pick photos in Google Photos";
            GPhotosRun.changed();
            long end = System.currentTimeMillis() + timeout * 1000;
            boolean set = false;
            while (!GPhotosRun.cancel && System.currentTimeMillis() < end) {
                Object s = api(app, "GET", PICKER + "sessions/" + id, null);
                if (Boolean.TRUE.equals(((Map<?, ?>) s).get("mediaItemsSet"))) { set = true; break; }
                Thread.sleep(Math.max(2, poll) * 1000);
            }
            if (!set) { GPhotosRun.error = GPhotosRun.cancel ? null : "No photos were picked in time."; return; }
            // the list of what was picked
            GPhotosRun.stage = "Getting the list of picked photos";
            GPhotosRun.changed();
            List<Object> items = new java.util.ArrayList<Object>();
            String page = null;
            do {
                Object o = api(app, "GET", PICKER + "mediaItems?sessionId=" + enc(id) + "&pageSize=100" + (page != null ? "&pageToken=" + enc(page) : ""), null);
                List<Object> l = Json.list(o, "mediaItems");
                if (l != null) items.addAll(l);
                page = Json.str(o, "nextPageToken");
            } while (page != null && !page.isEmpty() && !GPhotosRun.cancel);
            LabLog.line(app, LabLog.now() + " Google Photos Picker: " + items.size() + " picked");
            // each photo is downloaded and read as a stream (never saved whole); videos are measured by size only
            Takeout.Reader rd = new Takeout.Reader(new GPhotosRun.Measurer(app), null);
            GPhotosRun.Pipeline pl = new GPhotosRun.Pipeline(rd);
            int n = 0;
            try {
                for (Object m : items) {
                    if (GPhotosRun.cancel) break;
                    n++;
                    GPhotosRun.stage = "Checking picked photos · " + n + " of " + items.size();
                    GPhotosRun.files = n;
                    GPhotosRun.changed();
                    try { pl.offer(one(app, rd, m)); }
                    catch (Throwable t) { rd.note("could not download a picked item: " + msg(t)); LabLog.error(app, "Google Photos Picker: download", t); }
                }
            } finally { pl.finish(); }
            if (GPhotosRun.cancel) return;
            Takeout.Result r = rd.finish();
            r.created = System.currentTimeMillis();
            r.sources = items.size() + " picked in Google Photos";
            GPhotosRun.lastNote = "";
            for (String s : rd.notes()) GPhotosRun.lastNote += s + "\n";
            if (r.items.isEmpty()) { GPhotosRun.error = "None of the picked items could be read."; return; }
            GooglePhotos.save(app, GooglePhotos.PICKED, r);
            LabLog.line(app, LabLog.now() + " Google Photos Picker: " + r.items.size() + " checked, suggested " + r.suggested().size());
        } catch (Throwable t) {
            GPhotosRun.error = msg(t);
            LabLog.error(app, "Google Photos Picker", t);
        } finally {
            try { api(app, "DELETE", PICKER + "sessions/" + id, null); } catch (Throwable ignored) {}
        }
    }

    /** One picked item: a photo is downloaded ("=d") straight into the reader; a video only asks for its size. */
    private static Takeout.Pending one(Context app, Takeout.Reader rd, Object m) throws Exception {
        Map<String, Object> f = Json.obj(m, "mediaFile");
        if (f == null) return null;
        String base = Json.str(f, "baseUrl"), mime = Json.str(f, "mimeType"), name = Json.str(f, "filename");
        if (base == null) return null;
        if (name == null || name.isEmpty()) name = Json.str(m, "id");
        boolean video = "VIDEO".equals(Json.str(m, "type")) || mime != null && mime.startsWith("video/");
        if (Takeout.kind(name) == 0) name = name + (video ? ".mp4" : mime != null && mime.contains("png") ? ".png" : mime != null && mime.contains("heic") ? ".heic" : ".jpg");
        String path = "Picked/" + name;
        long taken = rfc3339(Json.str(m, "createTime"));
        Takeout.Pending p;
        if (video) {
            p = rd.known("Google Photos", path, videoSize(app, base));
            thumb(app, base, p.item);
        } else {
            HttpURLConnection h = open(base + "=d", token(app));
            try {
                if (h.getResponseCode() != 200) throw new Exception("Google answered " + h.getResponseCode());
                InputStream in = h.getInputStream();
                p = rd.read("Google Photos", path, h.getContentLengthLong(), in);
            } finally { h.disconnect(); }
        }
        if (p != null) p.item.taken = taken;
        return p;
    }

    private static long videoSize(Context app, String base) throws Exception {
        HttpURLConnection h = open(base + "=dv", token(app));
        h.setRequestProperty("Range", "bytes=0-0");
        try {
            int code = h.getResponseCode();
            String cr = h.getHeaderField("Content-Range");
            if (code == 206 && cr != null && cr.contains("/")) {
                try { return Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim()); } catch (NumberFormatException ignored) {}
            }
            return Math.max(0, h.getContentLengthLong());
        } finally { h.disconnect(); }
    }

    /** A small picture of a picked video from Google ("=w240-h240"), so the list shows something. */
    private static void thumb(Context app, String base, Takeout.Item it) {
        java.io.File f = new java.io.File(GooglePhotos.thumbDir(app), it.thumbKey() + ".jpg");
        if (f.isFile()) return;
        try {
            HttpURLConnection h = open(base + "=w240-h240", token(app));
            try {
                if (h.getResponseCode() != 200) return;
                byte[] b = readAll(h.getInputStream(), 2 << 20);
                java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                try { o.write(b); } finally { o.close(); }
            } finally { h.disconnect(); }
        } catch (Throwable ignored) {}
    }

    static long rfc3339(String s) {
        if (s == null) return 0;
        try {
            String t = s.replaceAll("\\.\\d+", "").replace("Z", "+0000").replaceAll("([+-]\\d\\d):(\\d\\d)$", "$1$2");
            return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(t).getTime();
        } catch (Throwable e) { return 0; }
    }

    // ------------------------------------------------------------------ for the setup screen
    /** SHA-1 of the certificate this copy of the app is signed with ("AB:CD:..."), as the OAuth client asks for it. */
    @SuppressWarnings("deprecation")
    static String signingSha1(Context c) {
        try {
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                sigs = pi.signingInfo.getApkContentsSigners();
            } else {
                sigs = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
            }
            byte[] d = MessageDigest.getInstance("SHA-1").digest(sigs[0].toByteArray());
            StringBuilder s = new StringBuilder();
            for (byte x : d) { if (s.length() > 0) s.append(':'); s.append(String.format(Locale.US, "%02X", x & 0xFF)); }
            return s.toString();
        } catch (Throwable t) { return "unknown"; }
    }
}
