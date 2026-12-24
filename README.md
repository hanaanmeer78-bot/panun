# PANUN QLX

**PANUN QLX** (*Our Own Marketplace*) is a local buy-and-sell classifieds web and Android application tailored for **Jammu & Kashmir**.

- **Live App:** https://panun-qlx-66787493056.asia-southeast1.run.app
- **Android APK (v1.1.0):** [Download panun-qlx-v1.1.0.apk](https://github.com/hanaanmeer78-bot/panun/raw/main/releases/panun-qlx-v1.1.0.apk) *(~746 KB, Android 7.0+, `com.panunqlx.app`)*
- **Previous APK (v1.0.0):** [panun-qlx-v1.0.0.apk](https://github.com/hanaanmeer78-bot/panun/raw/main/releases/panun-qlx-v1.0.0.apk) *(Note: if upgrading from v1.0.0 to v1.1.0, uninstall v1.0.0 once before installing v1.1.0 due to a new signing key.)*

## Features

- **All 20 J&K Districts:** Srinagar, Jammu, Anantnag, Baramulla, Budgam, Pulwama, Kupwara, Ganderbal, Bandipora, Shopian, Kulgam, Udhampur, Kathua, Samba, Rajouri, Poonch, Reasi, Doda, Kishtwar, and Ramban.
- **Browse, Search & Share:** Live debounced keyword search, clear button, active filter pills, category chips, price sorting (`Free` badge for ₹0 items), and shareable listing deep links (`?listing=<id>`).
- **Local Categories:** Cars, Bikes, Mobiles, Properties, Electronics, Furniture, Pashmina & Craft, Saffron & Dry Fruits, and Jobs & Services.
- **Post, Edit & Manage Ads:** Google Sign-In, progressive client-side photo compression (fits large phone camera photos cleanly), preset gallery thumbnails, validated `https://` image URLs, live character counters, edit/relist/mark-sold controls, and safe delete confirmation modal.
- **Saved Items & Offers Inbox:** Saved favorites hydrate independently of active search/category filters via `/api/listings?ids=...`; real-time buyer/seller messaging with sold-item offer guards and seller **Close inquiry** controls.
- **PWA & Offline Support:** Includes `manifest.webmanifest`, circular logos/favicons/Apple Touch Icon, and a lightweight Service Worker (`public/sw.js`) for fast repeat loads and offline shell caching.
- **Native Android App (`v1.1.0`):** Signed APK with adaptive icon, splash screen timeout safety, HTTPS deep-link intent handling, Chrome Custom Tab handoff for external links/sign-in, API 33+ predictive back gesture + double-tap exit, edge-to-edge bar icon contrast, connectivity-checked retry, and safer photo picker fallback.

## Tech Stack

- **Backend:** Node.js 22 + Express (`server.js`) with Firebase Admin SDK
- **Frontend:** HTML, Vanilla CSS, modular JavaScript bundled via `esbuild` (`src/app.js` → `public/dist/app.js`)
- **Database & Auth:** Cloud Firestore Enterprise (`panun-qlx-db`) + Firebase Auth (Google Sign-In)
- **Security:** Hardened least-privilege rules in `firestore.rules` (all 20 districts, strict schema/size/ownership checks)

## Local Development

```bash
bun install # or npm install
npm run build
npm start
```

The server listens on `http://localhost:8080` (respecting the `PORT` environment variable).

## Key Files

- `server.js` — Express server, smart static caching, `/api/health`, `/api/listings`, `/api/listings/:id`, `?ids=` hydration, and idempotent Firestore seeding
- `seedData.js` — Initial Jammu & Kashmir showcase listings
- `src/app.js` & `src/firebase.js` — Client marketplace logic, Firebase Auth, and real-time Firestore listeners
- `public/` — `index.html`, `styles.css`, `sw.js`, `manifest.webmanifest`, `icons/`, and `images/`
- `android/` — Lightweight native Android project (`aapt2` + `javac` + `d8` + `apksigner`)
- `firebase-blueprint.json` — Entity schemas and Firestore collection mapping
- `firestore.rules` — Security rules for `listings`, `favorites`, and `inquiries`
