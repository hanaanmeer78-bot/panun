# PANUN QLX

**PANUN QLX** (*Our Own Marketplace*) is a local buy-and-sell classifieds platform for **Jammu & Kashmir**, available as both a **full native Android app** and a **web app**.

- **Android App (Latest — v2.2.0, Full Native, No WebView):** [Download panun-qlx.apk](https://github.com/hanaanmeer78-bot/panun/releases/latest/download/panun-qlx.apk) *(~3.3 MB, Android 7.0+, `com.panunqlx.app`, versionCode `6`)*
- **All Releases:** https://github.com/hanaanmeer78-bot/panun/releases
- **Live Web App:** https://panun-qlx-66787493056.asia-southeast1.run.app
- **Upgrade note:** If upgrading from `v1.0.0`, uninstall `v1.0.0` once first (different signing key). `v1.1.0` / `v2.0.0` / `v2.1.x` → `v2.2.0` upgrades seamlessly in place (same signing key, registered in Firebase Android App `1:66787493056:android:fcc2af72750ae101cbd925`).

## Native Android App (`v2.2.0`)

Built with pure native Android UI (`android.jar` API 35 + Google Play Services Auth + AndroidX SwipeRefreshLayout) — **zero WebView, zero browser redirects, zero `firebaseapp.com` popups**:

- **Inbuilt WhatsApp Sharing (`ShareHelper.java`):** Share the app directly on WhatsApp (or WhatsApp Business, with system share fallback) using the permanent GitHub Release APK download link (`https://github.com/hanaanmeer78-bot/panun/releases/latest/download/panun-qlx.apk`) from the Explore hero banner, Account dialog, or any Listing Detail screen (`WhatsApp` + `Share`).
- **Boost / Feature Ads via UPI (`BoostAdActivity`):** Sellers can promote active ads to the top of Explore with 3 plans (**₹49 / 3 Days**, **₹99 / 7 Days**, **₹249 / 30 Days**) by paying to **`hanaanmeer78-1@okicici`** via any UPI app (`upi://pay` intent or copyable UPI ID) and submitting their UTR reference ID. Requests are saved in Cloud Firestore (`boostRequests`) and verified inside the app's **Boost Requests (Admin)** dialog when signed in as the admin account (`hanaanmeer78@gmail.com`).
- **In-App Google Sign-In:** Shared process-wide session cache (`AuthManager.java`) with synchronous persistence, automatic silent restore via Google Play Services, automatic `HTTP 401` token-refresh retry, and live account indicator in the Post Ad screen.
- **Explore Screen:** Emerald header, district picker for all **20 J&K districts**, live debounced search with clear button, Dal Lake hero banner (bundled offline), category chips, sort picker, active filter pills, pull-to-refresh, and a 2-column native listing card grid.
- **Listing Detail Screen (`ListingDetailActivity`):** Full image, `Available`/`Sold`/`Free` badges, seller info, direct **WhatsApp** + **Share** buttons (with GitHub APK download link), Save toggle (with sold-item guards), owner Boost button, and direct **Send Offer / Message** form backed by Cloud Firestore.
- **Post / Edit Listing Screen (`PostListingActivity`):** Live character counters (`0/100`, `0/2000`), all 20 J&K districts, gallery photo picker with progressive JPEG compression (≤340 KB), 8 bundled offline preset thumbnails, and `https://` URL option.
- **Saved Items, My Ads & Offers Inbox:** Full native tabs with real Cloud Firestore REST CRUD — Edit, Boost, Mark Sold / Relist, Delete with confirmation dialog, inline seller replies, and Close inquiry controls.
- **HTTPS Deep Links:** Shared `?listing=<id>` links open directly in `ListingDetailActivity`.

## Features (Web & Android)

- **All 20 J&K Districts:** Srinagar, Jammu, Anantnag, Baramulla, Budgam, Pulwama, Kupwara, Ganderbal, Bandipora, Shopian, Kulgam, Udhampur, Kathua, Samba, Rajouri, Poonch, Reasi, Doda, Kishtwar, and Ramban.
- **Local Categories:** Cars, Bikes, Mobiles, Properties, Electronics, Furniture, Pashmina & Craft, Saffron & Dry Fruits, and Jobs & Services.
- **Security:** Hardened least-privilege rules in `firestore.rules` (audited `4/5`) enforced on both web and native Android writes.

## Build & Development

**Web App:**
```bash
bun install # or npm install
npm run build
npm start
```

**Native Android APK:**
```bash
bash android/fetch-deps.sh   # downloads Play Services Auth + SwipeRefreshLayout AARs from Google Maven
bash android/build-apk.sh    # compiles, dexes, bundles offline assets, aligns, signs & verifies APK
```
