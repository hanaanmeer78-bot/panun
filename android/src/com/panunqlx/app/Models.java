package com.panunqlx.app;

import org.json.JSONException;
import org.json.JSONObject;

public final class Models {
    private Models() {}

    public static final class AuthUser {
        public final String uid;
        public final String email;
        public final String displayName;
        public final String photoUrl;
        public final String idToken;
        public final String refreshToken;
        public final long expiresAtMs;

        public AuthUser(String uid, String email, String displayName, String photoUrl,
                        String idToken, String refreshToken, long expiresAtMs) {
            this.uid = uid;
            this.email = email == null ? "" : email;
            this.displayName = (displayName == null || displayName.trim().isEmpty())
                    ? (this.email.contains("@") ? this.email.substring(0, this.email.indexOf('@')) : "Local Seller")
                    : displayName.trim();
            this.photoUrl = photoUrl == null ? "" : photoUrl;
            this.idToken = idToken;
            this.refreshToken = refreshToken;
            this.expiresAtMs = expiresAtMs;
        }

        public String firstName() {
            int sp = displayName.indexOf(' ');
            return sp > 0 ? displayName.substring(0, sp) : displayName;
        }

        public boolean isExpiredSoon() {
            return System.currentTimeMillis() >= (expiresAtMs - 120_000L);
        }

        public boolean isAdmin() {
            return Constants.ADMIN_EMAIL.equalsIgnoreCase(email);
        }
    }

    public static final class Listing {
        public String id;
        public String ownerId;
        public String sellerName;
        public String title;
        public String description;
        public String category;
        public double price;
        public String condition;
        public String district;
        public String locality;
        public String imageUrl;
        public boolean negotiable;
        public boolean isFeatured;
        public boolean isPublic;
        public String status;
        public String createdAt;
        public String updatedAt;

        public boolean isSold() {
            return "sold".equals(status);
        }

        public String locationLabel() {
            if (locality != null && !locality.isEmpty()) {
                return locality + ", " + district;
            }
            return district == null ? "Srinagar" : district;
        }

        public static Listing fromApiJson(JSONObject o) {
            Listing x = new Listing();
            x.id = o.optString("id", "");
            x.ownerId = o.optString("ownerId", "");
            x.sellerName = o.optString("sellerName", "Local Seller");
            x.title = o.optString("title", "");
            x.description = o.optString("description", "");
            x.category = o.optString("category", "Cars");
            x.price = o.optDouble("price", 0);
            x.condition = o.optString("condition", "Used - Good");
            x.district = o.optString("district", "Srinagar");
            x.locality = o.optString("locality", "");
            x.imageUrl = Constants.sanitizeImageUrl(o.optString("imageUrl", Constants.PRESET_URLS[0]));
            x.negotiable = o.optBoolean("negotiable", false);
            x.isFeatured = o.optBoolean("isFeatured", false);
            x.isPublic = o.optBoolean("isPublic", true);
            x.status = "sold".equals(o.optString("status", "active")) ? "sold" : "active";
            x.createdAt = o.optString("createdAt", "");
            x.updatedAt = o.optString("updatedAt", "");
            return x;
        }

        public static Listing fromFirestoreDoc(JSONObject doc) {
            Listing x = new Listing();
            String fullName = doc.optString("name", "");
            x.id = fullName.contains("/") ? fullName.substring(fullName.lastIndexOf('/') + 1) : fullName;
            JSONObject f = doc.optJSONObject("fields");
            if (f == null) return x;
            x.ownerId = readString(f, "ownerId", "");
            x.sellerName = readString(f, "sellerName", "Local Seller");
            x.title = readString(f, "title", "");
            x.description = readString(f, "description", "");
            x.category = readString(f, "category", "Cars");
            x.price = readNumber(f, "price", 0);
            x.condition = readString(f, "condition", "Used - Good");
            x.district = readString(f, "district", "Srinagar");
            x.locality = readString(f, "locality", "");
            x.imageUrl = Constants.sanitizeImageUrl(readString(f, "imageUrl", Constants.PRESET_URLS[0]));
            x.negotiable = readBool(f, "negotiable", false);
            x.isFeatured = readBool(f, "isFeatured", false);
            x.isPublic = readBool(f, "isPublic", true);
            x.status = "sold".equals(readString(f, "status", "active")) ? "sold" : "active";
            x.createdAt = readString(f, "createdAt", "");
            x.updatedAt = readString(f, "updatedAt", "");
            return x;
        }

        public JSONObject toApiJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("ownerId", ownerId);
            o.put("sellerName", sellerName);
            o.put("title", title);
            o.put("description", description);
            o.put("category", category);
            o.put("price", price);
            o.put("condition", condition);
            o.put("district", district);
            o.put("locality", locality);
            o.put("imageUrl", imageUrl);
            o.put("negotiable", negotiable);
            o.put("isFeatured", isFeatured);
            o.put("isPublic", isPublic);
            o.put("status", status);
            o.put("createdAt", createdAt);
            o.put("updatedAt", updatedAt);
            return o;
        }
    }

    public static final class Inquiry {
        public String id;
        public String listingId;
        public String listingTitle;
        public String sellerId;
        public String sellerName;
        public String buyerId;
        public String buyerName;
        public double offerPrice;
        public String message;
        public String sellerReply;
        public String status;
        public String createdAt;
        public String updatedAt;

        public boolean isClosed() {
            return "closed".equals(status);
        }

        public static Inquiry fromFirestoreDoc(JSONObject doc) {
            Inquiry q = new Inquiry();
            String fullName = doc.optString("name", "");
            q.id = fullName.contains("/") ? fullName.substring(fullName.lastIndexOf('/') + 1) : fullName;
            JSONObject f = doc.optJSONObject("fields");
            if (f == null) return q;
            q.listingId = readString(f, "listingId", "");
            q.listingTitle = readString(f, "listingTitle", "");
            q.sellerId = readString(f, "sellerId", "");
            q.sellerName = readString(f, "sellerName", "");
            q.buyerId = readString(f, "buyerId", "");
            q.buyerName = readString(f, "buyerName", "");
            q.offerPrice = readNumber(f, "offerPrice", 0);
            q.message = readString(f, "message", "");
            q.sellerReply = readString(f, "sellerReply", "");
            String st = readString(f, "status", "open");
            q.status = ("replied".equals(st) || "closed".equals(st)) ? st : "open";
            q.createdAt = readString(f, "createdAt", "");
            q.updatedAt = readString(f, "updatedAt", "");
            return q;
        }
    }

    public static final class BoostRequest {
        public String id;
        public String listingId;
        public String listingTitle;
        public String ownerId;
        public String ownerName;
        public String planId;
        public int amount;
        public String utrNumber;
        public String upiId;
        public String status;
        public String createdAt;
        public String updatedAt;

        public String planLabel() {
            if ("3d".equals(planId)) return "3 Days Featured";
            if ("30d".equals(planId)) return "30 Days Featured";
            return "7 Days Featured";
        }

        public static BoostRequest fromFirestoreDoc(JSONObject doc) {
            BoostRequest r = new BoostRequest();
            String fullName = doc.optString("name", "");
            r.id = fullName.contains("/") ? fullName.substring(fullName.lastIndexOf('/') + 1) : fullName;
            JSONObject f = doc.optJSONObject("fields");
            if (f == null) return r;
            r.listingId = readString(f, "listingId", "");
            r.listingTitle = readString(f, "listingTitle", "");
            r.ownerId = readString(f, "ownerId", "");
            r.ownerName = readString(f, "ownerName", "");
            r.planId = readString(f, "planId", "7d");
            r.amount = (int) Math.round(readNumber(f, "amount", 99));
            r.utrNumber = readString(f, "utrNumber", "");
            r.upiId = readString(f, "upiId", Constants.OWNER_UPI_ID);
            String st = readString(f, "status", "pending");
            r.status = ("approved".equals(st) || "rejected".equals(st)) ? st : "pending";
            r.createdAt = readString(f, "createdAt", "");
            r.updatedAt = readString(f, "updatedAt", "");
            return r;
        }
    }

    // Firestore REST value decoders
    public static String readString(JSONObject fields, String key, String def) {
        JSONObject v = fields.optJSONObject(key);
        return (v != null && v.has("stringValue")) ? v.optString("stringValue", def) : def;
    }

    public static boolean readBool(JSONObject fields, String key, boolean def) {
        JSONObject v = fields.optJSONObject(key);
        return (v != null && v.has("booleanValue")) ? v.optBoolean("booleanValue", def) : def;
    }

    public static double readNumber(JSONObject fields, String key, double def) {
        JSONObject v = fields.optJSONObject(key);
        if (v == null) return def;
        if (v.has("integerValue")) {
            try {
                return Double.parseDouble(v.optString("integerValue", String.valueOf(def)));
            } catch (Exception ignored) {}
        }
        if (v.has("doubleValue")) return v.optDouble("doubleValue", def);
        return def;
    }

    // Firestore REST value encoders
    public static JSONObject strVal(String s) throws JSONException {
        return new JSONObject().put("stringValue", s == null ? "" : s);
    }

    public static JSONObject boolVal(boolean b) throws JSONException {
        return new JSONObject().put("booleanValue", b);
    }

    public static JSONObject intVal(long n) throws JSONException {
        return new JSONObject().put("integerValue", String.valueOf(n));
    }
}
