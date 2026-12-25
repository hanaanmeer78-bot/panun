package com.panunqlx.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MarketplaceApi {
    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    private final AuthManager authManager;
    private final String firestoreBase;
    private final String apiBase;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public MarketplaceApi(Context context, AuthManager authManager) {
        this.authManager = authManager;
        String projectId = context.getString(R.string.firebase_project_id);
        String dbId = context.getString(R.string.firestore_database_id);
        this.firestoreBase = "https://firestore.googleapis.com/v1/projects/"
                + projectId + "/databases/" + dbId + "/documents";
        this.apiBase = context.getString(R.string.api_base_url);
    }

    // --- Public Cloud Run Catalog API ---

    public void fetchPublicListings(String q, String category, String district, String sort,
                                    Callback<List<Models.Listing>> cb) {
        executor.execute(() -> {
            try {
                StringBuilder sb = new StringBuilder(apiBase).append("/api/listings?");
                if (q != null && !q.trim().isEmpty()) {
                    sb.append("q=").append(URLEncoder.encode(q.trim(), "UTF-8")).append("&");
                }
                if (category != null && !category.equals("All")) {
                    sb.append("category=").append(URLEncoder.encode(category, "UTF-8")).append("&");
                }
                if (district != null && !district.equals("All J&K")) {
                    sb.append("district=").append(URLEncoder.encode(district, "UTF-8")).append("&");
                }
                if (sort != null && !sort.equals("newest")) {
                    sb.append("sort=").append(URLEncoder.encode(sort, "UTF-8")).append("&");
                }
                JSONObject json = new JSONObject(http("GET", sb.toString(), null, null));
                JSONArray arr = json.optJSONArray("items");
                List<Models.Listing> out = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        out.add(Models.Listing.fromApiJson(arr.getJSONObject(i)));
                    }
                }
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Unable to load listings right now.")));
            }
        });
    }

    public void fetchListingById(String id, Callback<Models.Listing> cb) {
        executor.execute(() -> {
            try {
                String url = apiBase + "/api/listings/" + URLEncoder.encode(id, "UTF-8");
                JSONObject json = new JSONObject(http("GET", url, null, null));
                Models.Listing item = Models.Listing.fromApiJson(json.getJSONObject("item"));
                mainHandler.post(() -> cb.onSuccess(item));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Listing not found.")));
            }
        });
    }

    public void fetchListingsByIds(List<String> ids, Callback<List<Models.Listing>> cb) {
        executor.execute(() -> {
            try {
                if (ids == null || ids.isEmpty()) {
                    mainHandler.post(() -> cb.onSuccess(new ArrayList<>()));
                    return;
                }
                StringBuilder joined = new StringBuilder();
                int count = 0;
                for (String id : ids) {
                    if (id == null || id.isEmpty()) continue;
                    if (count > 0) joined.append(",");
                    joined.append(id);
                    count++;
                    if (count >= 100) break;
                }
                String url = apiBase + "/api/listings?ids=" + URLEncoder.encode(joined.toString(), "UTF-8");
                JSONObject json = new JSONObject(http("GET", url, null, null));
                JSONArray arr = json.optJSONArray("items");
                List<Models.Listing> out = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        out.add(Models.Listing.fromApiJson(arr.getJSONObject(i)));
                    }
                }
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not load saved items.")));
            }
        });
    }

    // --- Direct Authenticated Firestore REST API (enforces firestore.rules) ---

    public void fetchMyListings(Callback<List<Models.Listing>> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONArray docs = runEqQuery(u.idToken, "listings", "ownerId", u.uid);
                List<Models.Listing> out = new ArrayList<>();
                for (int i = 0; i < docs.length(); i++) {
                    out.add(Models.Listing.fromFirestoreDoc(docs.getJSONObject(i)));
                }
                Collections.sort(out, (a, b) -> String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt)));
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not load your listings.")));
            }
        });
    }

    public void createListing(Models.Listing draft, Callback<Models.Listing> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String now = Constants.nowIsoUtc();
                JSONObject f = new JSONObject();
                f.put("ownerId", Models.strVal(u.uid));
                f.put("sellerName", Models.strVal(trimMax(u.displayName, 80)));
                f.put("title", Models.strVal(trimMax(draft.title, 100)));
                f.put("description", Models.strVal(trimMax(draft.description, 2000)));
                f.put("category", Models.strVal(draft.category));
                f.put("price", Models.intVal(Math.round(draft.price)));
                f.put("condition", Models.strVal(draft.condition));
                f.put("district", Models.strVal(draft.district));
                f.put("locality", Models.strVal(trimMax(draft.locality, 80)));
                f.put("imageUrl", Models.strVal(Constants.sanitizeImageUrl(draft.imageUrl)));
                f.put("negotiable", Models.boolVal(draft.negotiable));
                f.put("isFeatured", Models.boolVal(false));
                f.put("isPublic", Models.boolVal(true));
                f.put("status", Models.strVal("active"));
                f.put("createdAt", Models.strVal(now));
                f.put("updatedAt", Models.strVal(now));

                JSONObject doc = new JSONObject(http(
                        "POST",
                        firestoreBase + "/listings",
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                ));
                Models.Listing created = Models.Listing.fromFirestoreDoc(doc);
                mainHandler.post(() -> cb.onSuccess(created));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Unable to publish listing.")));
            }
        });
    }

    public void updateListing(String id, Models.Listing draft, Callback<Models.Listing> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String now = Constants.nowIsoUtc();
                JSONObject f = new JSONObject();
                f.put("title", Models.strVal(trimMax(draft.title, 100)));
                f.put("description", Models.strVal(trimMax(draft.description, 2000)));
                f.put("category", Models.strVal(draft.category));
                f.put("price", Models.intVal(Math.round(draft.price)));
                f.put("condition", Models.strVal(draft.condition));
                f.put("district", Models.strVal(draft.district));
                f.put("locality", Models.strVal(trimMax(draft.locality, 80)));
                f.put("imageUrl", Models.strVal(Constants.sanitizeImageUrl(draft.imageUrl)));
                f.put("negotiable", Models.boolVal(draft.negotiable));
                f.put("updatedAt", Models.strVal(now));

                String mask = buildMask(
                        "title", "description", "category", "price", "condition",
                        "district", "locality", "imageUrl", "negotiable", "updatedAt"
                );
                JSONObject doc = new JSONObject(http(
                        "PATCH",
                        firestoreBase + "/listings/" + URLEncoder.encode(id, "UTF-8") + "?" + mask,
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                ));
                Models.Listing updated = Models.Listing.fromFirestoreDoc(doc);
                mainHandler.post(() -> cb.onSuccess(updated));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Unable to update listing.")));
            }
        });
    }

    public void setListingSold(String id, boolean sold, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String now = Constants.nowIsoUtc();
                JSONObject f = new JSONObject();
                f.put("status", Models.strVal(sold ? "sold" : "active"));
                f.put("isPublic", Models.boolVal(!sold));
                f.put("updatedAt", Models.strVal(now));
                String mask = buildMask("status", "isPublic", "updatedAt");
                http(
                        "PATCH",
                        firestoreBase + "/listings/" + URLEncoder.encode(id, "UTF-8") + "?" + mask,
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not update listing status.")));
            }
        });
    }

    public void deleteListing(String id, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                http("DELETE", firestoreBase + "/listings/" + URLEncoder.encode(id, "UTF-8"), null, u.idToken);
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not delete listing.")));
            }
        });
    }

    public void fetchFavoriteIds(Callback<Set<String>> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONArray docs = runEqQuery(u.idToken, "favorites", "ownerId", u.uid);
                Set<String> ids = new HashSet<>();
                for (int i = 0; i < docs.length(); i++) {
                    JSONObject f = docs.getJSONObject(i).optJSONObject("fields");
                    if (f != null) {
                        String lid = Models.readString(f, "listingId", "");
                        if (!lid.isEmpty()) ids.add(lid);
                    }
                }
                mainHandler.post(() -> cb.onSuccess(ids));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not sync saved items.")));
            }
        });
    }

    public void addFavorite(String listingId, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String favId = u.uid + "_" + listingId;
                JSONObject f = new JSONObject();
                f.put("ownerId", Models.strVal(u.uid));
                f.put("listingId", Models.strVal(listingId));
                f.put("createdAt", Models.strVal(Constants.nowIsoUtc()));
                http(
                        "PATCH",
                        firestoreBase + "/favorites/" + URLEncoder.encode(favId, "UTF-8"),
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not save listing.")));
            }
        });
    }

    public void removeFavorite(String listingId, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String favId = u.uid + "_" + listingId;
                http("DELETE", firestoreBase + "/favorites/" + URLEncoder.encode(favId, "UTF-8"), null, u.idToken);
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not remove saved item.")));
            }
        });
    }

    public void fetchInquiries(boolean received, Callback<List<Models.Inquiry>> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONArray docs = runEqQuery(u.idToken, "inquiries", received ? "sellerId" : "buyerId", u.uid);
                List<Models.Inquiry> out = new ArrayList<>();
                for (int i = 0; i < docs.length(); i++) {
                    out.add(Models.Inquiry.fromFirestoreDoc(docs.getJSONObject(i)));
                }
                Collections.sort(out, (a, b) -> String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt)));
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not load offers & messages.")));
            }
        });
    }

    public void createInquiry(Models.Listing item, long offerPrice, String message, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                if (u.uid.equals(item.ownerId)) {
                    throw new IllegalStateException("You cannot send an offer on your own listing.");
                }
                String now = Constants.nowIsoUtc();
                JSONObject f = new JSONObject();
                f.put("listingId", Models.strVal(item.id));
                f.put("listingTitle", Models.strVal(trimMax(item.title, 100)));
                f.put("sellerId", Models.strVal(item.ownerId));
                f.put("sellerName", Models.strVal(trimMax(item.sellerName, 80)));
                f.put("buyerId", Models.strVal(u.uid));
                f.put("buyerName", Models.strVal(trimMax(u.displayName, 80)));
                f.put("offerPrice", Models.intVal(Math.max(0, offerPrice)));
                f.put("message", Models.strVal(trimMax(message, 1000)));
                f.put("sellerReply", Models.strVal(""));
                f.put("status", Models.strVal("open"));
                f.put("createdAt", Models.strVal(now));
                f.put("updatedAt", Models.strVal(now));
                http(
                        "POST",
                        firestoreBase + "/inquiries",
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not send your message.")));
            }
        });
    }

    public void replyInquiry(String inquiryId, String reply, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONObject f = new JSONObject();
                f.put("sellerReply", Models.strVal(trimMax(reply, 1000)));
                f.put("status", Models.strVal("replied"));
                f.put("updatedAt", Models.strVal(Constants.nowIsoUtc()));
                String mask = buildMask("sellerReply", "status", "updatedAt");
                http(
                        "PATCH",
                        firestoreBase + "/inquiries/" + URLEncoder.encode(inquiryId, "UTF-8") + "?" + mask,
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not send reply.")));
            }
        });
    }

    public void closeInquiry(String inquiryId, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONObject f = new JSONObject();
                f.put("status", Models.strVal("closed"));
                f.put("updatedAt", Models.strVal(Constants.nowIsoUtc()));
                String mask = buildMask("status", "updatedAt");
                http(
                        "PATCH",
                        firestoreBase + "/inquiries/" + URLEncoder.encode(inquiryId, "UTF-8") + "?" + mask,
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not close inquiry.")));
            }
        });
    }

    // --- Boost / Feature Ad via UPI (backed by boostRequests + admin review) ---

    public void createBoostRequest(Models.Listing item, String planId, int amount, String utrNumber,
                                   Callback<Models.BoostRequest> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String now = Constants.nowIsoUtc();
                JSONObject f = new JSONObject();
                f.put("listingId", Models.strVal(item.id));
                f.put("listingTitle", Models.strVal(trimMax(item.title, 100)));
                f.put("ownerId", Models.strVal(u.uid));
                f.put("ownerName", Models.strVal(trimMax(u.displayName, 80)));
                f.put("planId", Models.strVal(planId));
                f.put("amount", Models.intVal(amount));
                f.put("utrNumber", Models.strVal(utrNumber.trim()));
                f.put("upiId", Models.strVal(Constants.OWNER_UPI_ID));
                f.put("status", Models.strVal("pending"));
                f.put("createdAt", Models.strVal(now));
                f.put("updatedAt", Models.strVal(now));
                JSONObject doc = new JSONObject(http(
                        "POST",
                        firestoreBase + "/boostRequests",
                        new JSONObject().put("fields", f).toString(),
                        u.idToken
                ));
                Models.BoostRequest created = Models.BoostRequest.fromFirestoreDoc(doc);
                mainHandler.post(() -> cb.onSuccess(created));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not submit boost request.")));
            }
        });
    }

    public void fetchMyBoostRequests(Callback<List<Models.BoostRequest>> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONArray docs = runEqQuery(u.idToken, "boostRequests", "ownerId", u.uid);
                List<Models.BoostRequest> out = new ArrayList<>();
                for (int i = 0; i < docs.length(); i++) {
                    out.add(Models.BoostRequest.fromFirestoreDoc(docs.getJSONObject(i)));
                }
                Collections.sort(out, (a, b) -> String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt)));
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not load boost requests.")));
            }
        });
    }

    public void fetchAllBoostRequestsAdmin(Callback<List<Models.BoostRequest>> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                JSONArray pendingDocs = runEqQuery(u.idToken, "boostRequests", "status", "pending");
                List<Models.BoostRequest> out = new ArrayList<>();
                Set<String> seenIds = new HashSet<>();
                for (int i = 0; i < pendingDocs.length(); i++) {
                    Models.BoostRequest r = Models.BoostRequest.fromFirestoreDoc(pendingDocs.getJSONObject(i));
                    if (seenIds.add(r.id)) out.add(r);
                }
                Collections.sort(out, (a, b) -> String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt)));

                JSONObject resp = new JSONObject(http(
                        "GET",
                        firestoreBase + "/boostRequests?pageSize=50",
                        null,
                        u.idToken
                ));
                JSONArray recentDocs = resp.optJSONArray("documents");
                List<Models.BoostRequest> others = new ArrayList<>();
                if (recentDocs != null) {
                    for (int i = 0; i < recentDocs.length(); i++) {
                        Models.BoostRequest r = Models.BoostRequest.fromFirestoreDoc(recentDocs.getJSONObject(i));
                        if (seenIds.add(r.id)) others.add(r);
                    }
                }
                Collections.sort(others, (a, b) -> String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt)));
                out.addAll(others);
                mainHandler.post(() -> cb.onSuccess(out));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not load boost requests.")));
            }
        });
    }

    public void reviewBoostRequestAdmin(String requestId, String listingId, boolean approve, Callback<Void> cb) {
        executor.execute(() -> {
            try {
                Models.AuthUser u = authManager.ensureFreshUser();
                String now = Constants.nowIsoUtc();
                if (approve) {
                    JSONObject lf = new JSONObject();
                    lf.put("isFeatured", Models.boolVal(true));
                    lf.put("updatedAt", Models.strVal(now));
                    String lMask = buildMask("isFeatured", "updatedAt");
                    http(
                            "PATCH",
                            firestoreBase + "/listings/" + URLEncoder.encode(listingId, "UTF-8") + "?" + lMask,
                            new JSONObject().put("fields", lf).toString(),
                            u.idToken
                    );
                }
                JSONObject rf = new JSONObject();
                rf.put("status", Models.strVal(approve ? "approved" : "rejected"));
                rf.put("updatedAt", Models.strVal(now));
                String rMask = buildMask("status", "updatedAt");
                http(
                        "PATCH",
                        firestoreBase + "/boostRequests/" + URLEncoder.encode(requestId, "UTF-8") + "?" + rMask,
                        new JSONObject().put("fields", rf).toString(),
                        u.idToken
                );
                mainHandler.post(() -> cb.onSuccess(null));
            } catch (Exception e) {
                mainHandler.post(() -> cb.onError(friendlyError(e, "Could not update boost request.")));
            }
        });
    }

    // --- Internals ---

    private JSONArray runEqQuery(String idToken, String collectionId, String field, String value) throws Exception {
        JSONObject filter = new JSONObject().put("fieldFilter", new JSONObject()
                .put("field", new JSONObject().put("fieldPath", field))
                .put("op", "EQUAL")
                .put("value", Models.strVal(value)));
        JSONObject structured = new JSONObject()
                .put("from", new JSONArray().put(new JSONObject().put("collectionId", collectionId)))
                .put("where", filter)
                .put("limit", 200);
        JSONObject body = new JSONObject().put("structuredQuery", structured);
        String text = http("POST", firestoreBase + ":runQuery", body.toString(), idToken);
        JSONArray rows = new JSONArray(text);
        JSONArray docs = new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject doc = rows.getJSONObject(i).optJSONObject("document");
            if (doc != null) docs.put(doc);
        }
        return docs;
    }

    private String buildMask(String... fields) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) sb.append("&");
            sb.append("updateMask.fieldPaths=").append(fields[i]);
        }
        return sb.toString();
    }

    private String http(String method, String urlStr, String jsonBody, String bearerToken) throws Exception {
        try {
            return httpOnce(method, urlStr, jsonBody, bearerToken);
        } catch (Exception e) {
            String msg = e.getMessage();
            if (bearerToken != null && !bearerToken.isEmpty()
                    && msg != null && (msg.contains("HTTP 401") || msg.contains("UNAUTHENTICATED"))) {
                Models.AuthUser refreshed = authManager.forceRefreshUser();
                return httpOnce(method, urlStr, jsonBody, refreshed.idToken);
            }
            throw e;
        }
    }

    private String httpOnce(String method, String urlStr, String jsonBody, String bearerToken) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        if (bearerToken != null && !bearerToken.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = conn.getResponseCode();
        String text = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + text);
        }
        return text;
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

    private static String trimMax(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private String friendlyError(Exception e, String fallback) {
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) return fallback;
        if (msg.contains("HTTP 403") || msg.contains("PERMISSION_DENIED")) {
            if (!authManager.isSignedIn()) {
                return "Please sign in with Google to continue.";
            }
            String detail = extractApiErrorMessage(msg);
            if (!detail.isEmpty() && !detail.toLowerCase().contains("missing or insufficient")) {
                return "Permission denied: " + detail;
            }
            return "Could not complete request (403). Please check listing details or sign out & sign back in.";
        }
        if (msg.contains("HTTP 401") || msg.contains("UNAUTHENTICATED")) {
            return "Your session expired. Please sign in again.";
        }
        if (msg.contains("UnknownHostException") || msg.contains("ConnectException") || msg.contains("SocketTimeoutException")) {
            return "No internet connection. Please check your data or Wi-Fi.";
        }
        if (msg.startsWith("Please sign in") || msg.startsWith("You cannot")
                || msg.startsWith("Session expired") || msg.startsWith("Unable to refresh")) {
            return msg;
        }
        return fallback;
    }

    private static String extractApiErrorMessage(String raw) {
        int brace = raw.indexOf('{');
        if (brace < 0) return "";
        try {
            JSONObject obj = new JSONObject(raw.substring(brace));
            if (obj.has("error")) {
                Object err = obj.get("error");
                if (err instanceof JSONObject) {
                    return ((JSONObject) err).optString("message", "");
                }
            }
        } catch (Exception ignored) {}
        return "";
    }
}
