package com.panunqlx.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AuthManager {
    private static final String PREFS = "panun_qlx_auth";
    private static final String K_UID = "uid";
    private static final String K_EMAIL = "email";
    private static final String K_NAME = "name";
    private static final String K_PHOTO = "photo";
    private static final String K_ID_TOKEN = "id_token";
    private static final String K_REFRESH = "refresh_token";
    private static final String K_EXPIRES = "expires_at";

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final String apiKey;
    private final String certSha1;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Models.AuthUser cachedUser;

    public AuthManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.apiKey = appContext.getString(R.string.firebase_web_api_key);
        this.certSha1 = computeCertSha1Hex(appContext);
        this.cachedUser = loadFromPrefs();
    }

    public GoogleSignInClient createGoogleSignInClient() {
        String serverClientId = appContext.getString(R.string.google_server_client_id);
        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(serverClientId)
                .requestEmail()
                .build();
        return GoogleSignIn.getClient(appContext, gso);
    }

    public Models.AuthUser getCurrentUser() {
        if (cachedUser == null) {
            cachedUser = loadFromPrefs();
        }
        return cachedUser;
    }

    public boolean isSignedIn() {
        return getCurrentUser() != null;
    }

    public void signInWithGoogleIdToken(String googleIdToken, String fallbackName,
                                        String fallbackEmail, String fallbackPhoto,
                                        Callback<Models.AuthUser> callback) {
        executor.execute(() -> {
            try {
                String postBody = "id_token=" + URLEncoder.encode(googleIdToken, "UTF-8")
                        + "&providerId=google.com";
                JSONObject payload = new JSONObject();
                payload.put("postBody", postBody);
                payload.put("requestUri", "http://localhost");
                payload.put("returnIdpCredential", true);
                payload.put("returnSecureToken", true);

                String url = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=" + apiKey;
                JSONObject resp = postJson(url, payload.toString());

                String uid = resp.getString("localId");
                String idToken = resp.getString("idToken");
                String refreshToken = resp.getString("refreshToken");
                long expiresIn = Long.parseLong(resp.optString("expiresIn", "3600"));
                String email = resp.optString("email", fallbackEmail == null ? "" : fallbackEmail);
                String name = resp.optString("displayName", fallbackName == null ? "" : fallbackName);
                String photo = resp.optString("photoUrl", fallbackPhoto == null ? "" : fallbackPhoto);

                Models.AuthUser user = new Models.AuthUser(
                        uid, email, name, photo, idToken, refreshToken,
                        System.currentTimeMillis() + (expiresIn * 1000L)
                );
                saveToPrefs(user);
                cachedUser = user;
                mainHandler.post(() -> callback.onSuccess(user));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Sign-in failed. Please try again." : e.getMessage();
                mainHandler.post(() -> callback.onError(msg));
            }
        });
    }

    /** Blocking call — invoke only from background thread. */
    public Models.AuthUser ensureFreshUser() throws Exception {
        Models.AuthUser u = getCurrentUser();
        if (u == null) {
            throw new IllegalStateException("Please sign in first.");
        }
        if (!u.isExpiredSoon()) {
            return u;
        }
        String body = "grant_type=refresh_token&refresh_token="
                + URLEncoder.encode(u.refreshToken, "UTF-8");
        String url = "https://securetoken.googleapis.com/v1/token?key=" + apiKey;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        attachAndroidHeaders(conn);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        String text = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code < 200 || code >= 300) {
            signOutLocal();
            throw new IllegalStateException("Session expired. Please sign in again.");
        }
        JSONObject resp = new JSONObject(text);
        String newIdToken = resp.getString("id_token");
        String newRefresh = resp.optString("refresh_token", u.refreshToken);
        long expiresIn = Long.parseLong(resp.optString("expires_in", "3600"));
        Models.AuthUser refreshed = new Models.AuthUser(
                u.uid, u.email, u.displayName, u.photoUrl, newIdToken, newRefresh,
                System.currentTimeMillis() + (expiresIn * 1000L)
        );
        saveToPrefs(refreshed);
        cachedUser = refreshed;
        return refreshed;
    }

    public void signOut(Runnable onComplete) {
        signOutLocal();
        createGoogleSignInClient().signOut().addOnCompleteListener(task -> {
            if (onComplete != null) onComplete.run();
        });
    }

    public void signOutLocal() {
        cachedUser = null;
        prefs.edit().clear().apply();
    }

    private void saveToPrefs(Models.AuthUser u) {
        prefs.edit()
                .putString(K_UID, u.uid)
                .putString(K_EMAIL, u.email)
                .putString(K_NAME, u.displayName)
                .putString(K_PHOTO, u.photoUrl)
                .putString(K_ID_TOKEN, u.idToken)
                .putString(K_REFRESH, u.refreshToken)
                .putLong(K_EXPIRES, u.expiresAtMs)
                .apply();
    }

    private Models.AuthUser loadFromPrefs() {
        String uid = prefs.getString(K_UID, null);
        String idToken = prefs.getString(K_ID_TOKEN, null);
        String refresh = prefs.getString(K_REFRESH, null);
        if (uid == null || idToken == null || refresh == null) return null;
        return new Models.AuthUser(
                uid,
                prefs.getString(K_EMAIL, ""),
                prefs.getString(K_NAME, ""),
                prefs.getString(K_PHOTO, ""),
                idToken,
                refresh,
                prefs.getLong(K_EXPIRES, 0L)
        );
    }

    private JSONObject postJson(String url, String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        attachAndroidHeaders(conn);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        String text = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code < 200 || code >= 300) {
            String errMsg = "Sign-in failed (" + code + ")";
            try {
                JSONObject eObj = new JSONObject(text);
                if (eObj.has("error")) {
                    errMsg = eObj.getJSONObject("error").optString("message", errMsg);
                }
            } catch (Exception ignored) {}
            throw new Exception(errMsg);
        }
        return new JSONObject(text);
    }

    private void attachAndroidHeaders(HttpURLConnection conn) {
        conn.setRequestProperty("X-Android-Package", appContext.getPackageName());
        if (certSha1 != null && !certSha1.isEmpty()) {
            conn.setRequestProperty("X-Android-Cert", certSha1);
        }
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private static String computeCertSha1Hex(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo info = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = info.signingInfo;
                if (si == null) return "";
                sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            } else {
                PackageInfo info = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
                sigs = info.signatures;
            }
            if (sigs == null || sigs.length == 0) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(sigs[0].toByteArray());
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02X", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
