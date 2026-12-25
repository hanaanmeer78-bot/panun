package com.panunqlx.app;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

public final class Constants {
    private Constants() {}

    public static final String API_BASE = "https://panun-qlx-66787493056.asia-southeast1.run.app";
    public static final String APP_HOST = "panun-qlx-66787493056.asia-southeast1.run.app";
    public static final String APP_DOWNLOAD_URL =
            "https://github.com/hanaanmeer78-bot/panun/releases/latest/download/panun-qlx.apk";
    public static final String GITHUB_RELEASES_URL =
            "https://github.com/hanaanmeer78-bot/panun/releases/latest";
    public static final String OWNER_UPI_ID = "hanaanmeer78-1@okicici";
    public static final String OWNER_UPI_PAYEE = "PANUN QLX";
    public static final String ADMIN_EMAIL = "hanaanmeer78@gmail.com";

    public static final String[] BOOST_PLAN_IDS = {"3d", "7d", "30d"};
    public static final String[] BOOST_PLAN_TITLES = {"3 Days Featured", "7 Days Featured", "30 Days Featured"};
    public static final String[] BOOST_PLAN_SUBS = {
            "Quick boost at the top of Explore",
            "Most popular · Best visibility",
            "Full month top-row spotlight"
    };
    public static final int[] BOOST_PLAN_AMOUNTS = {49, 99, 249};

    public static String buildUpiUri(int amountInr, String note) {
        try {
            return "upi://pay?pa=" + java.net.URLEncoder.encode(OWNER_UPI_ID, "UTF-8")
                    + "&pn=" + java.net.URLEncoder.encode(OWNER_UPI_PAYEE, "UTF-8")
                    + "&am=" + amountInr
                    + "&cu=INR"
                    + "&tn=" + java.net.URLEncoder.encode(note, "UTF-8");
        } catch (Exception e) {
            return "upi://pay?pa=" + OWNER_UPI_ID + "&pn=PANUN%20QLX&am=" + amountInr + "&cu=INR";
        }
    }

    public static final String[] CATEGORIES = {
            "All",
            "Cars",
            "Bikes",
            "Mobiles",
            "Properties",
            "Electronics",
            "Furniture",
            "Pashmina & Craft",
            "Saffron & Dry Fruits",
            "Jobs & Services"
    };

    public static final String[] POST_CATEGORIES = {
            "Cars",
            "Bikes",
            "Mobiles",
            "Properties",
            "Electronics",
            "Furniture",
            "Pashmina & Craft",
            "Saffron & Dry Fruits",
            "Jobs & Services"
    };

    public static final String[] CONDITIONS = {
            "New",
            "Used - Like New",
            "Used - Good",
            "Service"
    };

    public static final String[] FILTER_DISTRICTS = {
            "All J&K",
            "Srinagar", "Jammu", "Anantnag", "Baramulla", "Budgam",
            "Pulwama", "Kupwara", "Ganderbal", "Bandipora", "Shopian",
            "Kulgam", "Udhampur", "Kathua", "Samba", "Rajouri",
            "Poonch", "Reasi", "Doda", "Kishtwar", "Ramban"
    };

    public static final String[] DISTRICTS = {
            "Srinagar", "Jammu", "Anantnag", "Baramulla", "Budgam",
            "Pulwama", "Kupwara", "Ganderbal", "Bandipora", "Shopian",
            "Kulgam", "Udhampur", "Kathua", "Samba", "Rajouri",
            "Poonch", "Reasi", "Doda", "Kishtwar", "Ramban"
    };

    public static final String[] SORT_VALUES = {"newest", "price_asc", "price_desc"};
    public static final String[] SORT_LABELS = {
            "Featured & Newest",
            "Price: Low to High",
            "Price: High to Low"
    };

    public static final String[] PRESET_URLS = {
            "/images/swift-car.jpg",
            "/images/cruiser-bike.jpg",
            "/images/smartphone.jpg",
            "/images/kashmir-home.jpg",
            "/images/laptop-desk.jpg",
            "/images/walnut-table.jpg",
            "/images/pashmina-shawl.jpg",
            "/images/saffron-jar.jpg"
    };

    public static final String[] PRESET_LABELS = {
            "Car", "Bike", "Mobile", "Property",
            "Electronics", "Furniture", "Pashmina", "Saffron"
    };

    private static final Pattern HTTPS_URL_PATTERN =
            Pattern.compile("^https://[A-Za-z0-9.-]+(:[0-9]+)?(/[^\\s\"'<>]*)?$");

    public static boolean isValidHttpsUrl(String url) {
        if (url == null) return false;
        String s = url.trim();
        return s.length() <= 2048 && HTTPS_URL_PATTERN.matcher(s).matches();
    }

    public static String sanitizeImageUrl(String url) {
        if (url == null) return PRESET_URLS[0];
        String s = url.trim();
        if (s.startsWith("/images/") && !s.contains("..")) return s;
        if (isValidHttpsUrl(s)) return s;
        if (s.startsWith("data:image/jpeg;base64,")) return s;
        if (s.startsWith("data:image/webp;base64,")) return s;
        return PRESET_URLS[0];
    }

    public static String formatPrice(double amount) {
        if (amount <= 0) return "Free";
        NumberFormat nf = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        nf.setMaximumFractionDigits(0);
        return nf.format(amount);
    }

    public static String nowIsoUtc() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static String formatRelativeDate(String iso) {
        if (iso == null || iso.isEmpty()) return "Recently";
        try {
            long ms = parseIsoMillis(iso);
            if (ms <= 0) return "Recently";
            long diff = System.currentTimeMillis() - ms;
            if (diff < 60_000L) return "Just now";
            long mins = diff / 60_000L;
            if (mins < 60) return mins + "m ago";
            long hrs = mins / 60;
            if (hrs < 24) return hrs + "h ago";
            long days = hrs / 24;
            if (days < 7) return days + "d ago";
            SimpleDateFormat out = new SimpleDateFormat("d MMM", new Locale("en", "IN"));
            return out.format(new Date(ms));
        } catch (Exception e) {
            return "Recently";
        }
    }

    public static long parseIsoMillis(String iso) {
        if (iso == null || iso.isEmpty()) return 0L;
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
        };
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(iso);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return 0L;
    }

    public static String shareUrlForListing(String id) {
        return API_BASE + "/?listing=" + id;
    }
}
