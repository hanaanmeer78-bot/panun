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
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.tasks.Tasks;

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
import java.util.concurrent.TimeUnit;

public final class AuthManager {
    private static final String PREFS = "panun_qlx_auth";
    private static final String K_UID = "uid";
    private static final String K_EMAIL = "email";
    private static final String K_NAME = "name";
    private static final String K_PHOTO = "photo";
    private static final String K_ID_TOKEN = "id_token";
    private static final String K_REFRESH = "refresh_token";
    private static final String K_EXPIRES = "expires_at";

    // Process-wide shared session cache so every Activity sees the exact same signed-in user immediately.
    private static final Object LOCK = new Object();
    private static volatile Models.AuthUser sharedCachedUser;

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

    public AuthManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.apiKey = appContext.getString(R.string.firebase_web_api_key);
        this.certSha1 = computeCertSha1Hex(appContext);
        synchronized (LOCK) {
            if (sharedCachedUser == null) {
                sharedCachedUser = loadFromPrefs();
            }
        }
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
        Models.AuthUser u = sharedCachedUser;
        if (u == null) {
            synchronized (LOCK) {
                u = sharedCachedUser;
                if (u == null) {
                    u = loadFromPrefs();
                    sharedCachedUser = u;
                }
            }
        }
        return u;
    }

    public boolean isSignedIn() {
        return getCurrentUser() != null;
    }

    public void signInWithGoogleIdToken(String googleIdToken, String fallbackName,
                                        String fallbackEmail, String fallbackPhoto,
                                        Callback<Models.AuthUser> callback) {
        executor.execute(() -> {
            try {
                Models.AuthUser user = exchangeGoogleIdTokenBlocking(
                        googleIdToken, fallbackName, fallbackEmail, fallbackPhoto);
                mainHandler.post(() -> callback.onSuccess(user));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Sign-in failed. Please try again." : e.getMessage();
                mainHandler.post(() -> callback.onError(msg));
            }
        });
    }

    public void trySilentRestoreAsync(Callback<Models.AuthUser> callback) {
        if (isSignedIn()) {
            mainHandler.post(() -> callback.onSuccess(getCurrentUser()));
            return;
        }
        executor.execute(() -> {
            Models.AuthUser restored = trySilentGoogleRestoreBlocking();
            if (restored != null) {
                mainHandler.post(() -> callback.onSuccess(restored));
            } else {
                mainHandler.post(() -> callback.onError("Not signed in."));
            }
        });
    }

    private Models.AuthUser exchangeGoogleIdTokenBlocking(String googleIdToken, String fallbackName,
                                                          String fallbackEmail, String fallbackPhoto) throws Exception {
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
        synchronized (LOCK) {
            saveToPrefsSync(user);
            sharedCachedUser = user;
        }
        return user;
    }

    /** Blocking call — invoke only from background thread. */
    public Models.AuthUser ensureFreshUser() throws Exception {
        Models.AuthUser u = getCurrentUser();
        if (u == null) {
            u = trySilentGoogleRestoreBlocking();
            if (u == null) {
                throw new IllegalStateException("Please sign in first.");
            }
            return u;
        }
        if (!u.isExpiredSoon()) {
            return u;
        }
        return forceRefreshUser();
    }

    /** Blocking call — refreshes Firebase ID token, falling back to silent Google Sign-In if needed. */
    public Models.AuthUser forceRefreshUser() throws Exception {
        Models.AuthUser u = getCurrentUser();
        if (u != null && u.refreshToken != null && !u.refreshToken.isEmpty()) {
            try {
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
                if (code >= 200 && code < 300) {
                    JSONObject resp = new JSONObject(text);
                    String newIdToken = resp.getString("id_token");
                    String newRefresh = resp.optString("refresh_token", u.refreshToken);
                    long expiresIn = Long.parseLong(resp.optString("expires_in", "3600"));
                    Models.AuthUser refreshed = new Models.AuthUser(
                            u.uid, u.email, u.displayName, u.photoUrl, newIdToken, newRefresh,
                            System.currentTimeMillis() + (expiresIn * 1000L)
                    );
                    synchronized (LOCK) {
                        saveToPrefsSync(refreshed);
                        sharedCachedUser = refreshed;
                    }
                    return refreshed;
                }
                // Only clear session if the refresh token itself was permanently rejected.
                boolean permanentReject = text.contains("INVALID_REFRESH_TOKEN")
                        || text.contains("TOKEN_EXPIRED")
                        || text.contains("USER_DISABLED")
                        || text.contains("USER_NOT_FOUND");
                if (!permanentReject) {
                    throw new Exception("Unable to refresh session (" + code + "). Check your internet and try again.");
                }
            } catch (java.io.IOException ioe) {
                // Keep existing cached session intact on transient network failure!
                throw ioe;
            }
        }

        // Try silent Google Play Services restore before giving up
        Models.AuthUser restored = trySilentGoogleRestoreBlocking();
        if (restored != null) {
            return restored;
        }
        signOutLocal();
        throw new IllegalStateException("Session expired. Please sign in again.");
    }

    private Models.AuthUser trySilentGoogleRestoreBlocking() {
        try {
            GoogleSignInAccount last = GoogleSignIn.getLastSignedInAccount(appContext);
            String token = (last != null) ? last.getIdToken() : null;
            if (token != null && !token.isEmpty()) {
                return exchangeGoogleIdTokenBlocking(
                        token, last.getDisplayName(), last.getEmail(),
                        last.getPhotoUrl() != null ? last.getPhotoUrl().toString() : ""
                );
            }
            GoogleSignInAccount acct = Tasks.await(createGoogleSignInClient().silentSignIn(), 10, TimeUnit.SECONDS);
            if (acct != null && acct.getIdToken() != null && !acct.getIdToken().isEmpty()) {
                return exchangeGoogleIdTokenBlocking(
                        acct.getIdToken(), acct.getDisplayName(), acct.getEmail(),
                        acct.getPhotoUrl() != null ? acct.getPhotoUrl().toString() : ""
                );
            }
        } catch (Exception ignored) {}
        return null;
    }

    public void signOut(Runnable onComplete) {
        signOutLocal();
        createGoogleSignInClient().signOut().addOnCompleteListener(task -> {
            if (onComplete != null) onComplete.run();
        });
    }

    public void signOutLocal() {
        synchronized (LOCK) {
            sharedCachedUser = null;
            prefs.edit().clear().commit();
        }
    }

    private void saveToPrefsSync(Models.AuthUser u) {
        prefs.edit()
                .putString(K_UID, u.uid)
                .putString(K_EMAIL, u.email)
                .putString(K_NAME, u.displayName)
                .putString(K_PHOTO, u.photoUrl)
                .putString(K_ID_TOKEN, u.idToken)
                .putString(K_REFRESH, u.refreshToken)
                .putLong(K_EXPIRES, u.expiresAtMs)
                .commit();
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
