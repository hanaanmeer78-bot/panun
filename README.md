# PANUN QLX

**PANUN QLX** (*Our Own Marketplace*) is a local buy-and-sell classifieds web application tailored for **Jammu & Kashmir**.

- **Live App:** https://panun-qlx-66787493056.asia-southeast1.run.app
- **Android APK (v1.0.0):** [Download panun-qlx-v1.0.0.apk](https://github.com/hanaanmeer78-bot/panun/raw/main/releases/panun-qlx-v1.0.0.apk) *(~746 KB, Android 7.0+)*

## Features

- **Browse & Search:** Public catalog across J&K districts (Srinagar, Jammu, Anantnag, Baramulla, Budgam, Pulwama, Kupwara, Ganderbal, Bandipora, Shopian, Kulgam) with keyword search, category filters, and sorting.
- **Local Categories:** Cars, Bikes, Mobiles, Properties, Electronics, Furniture, Pashmina & Craft, Saffron & Dry Fruits, and Jobs & Services.
- **Post, Edit & Manage Ads:** Sign in with Google to publish ads with client-side photo compression, preset gallery thumbnails, or `https://` image URLs; edit details, mark items as sold/relisted, or delete your listings.
- **Saved Items & Offers Inbox:** Bookmark favorite listings and exchange private offers/messages between buyers and sellers with real-time updates.
- **Custom App Icon & PWA Manifest:** Includes circular header/footer logos, favicons, Apple Touch Icon, and `manifest.webmanifest`.

## Tech Stack

- **Backend:** Node.js 22 + Express (`server.js`) with Firebase Admin SDK
- **Frontend:** HTML, Vanilla CSS, modular JavaScript bundled via `esbuild` (`src/app.js` → `public/dist/app.js`)
- **Database & Auth:** Cloud Firestore Enterprise (`panun-qlx-db`) + Firebase Auth (Google Sign-In)
- **Security:** Hardened least-privilege rules in `firestore.rules` (audited 4/5)

## Local Development

```bash
bun install # or npm install
npm run build
npm start
```

The server listens on `http://localhost:8080` (respecting the `PORT` environment variable).

## Key Files

- `server.js` — Express server, static hosting, `/api/health`, `/api/listings`, and idempotent Firestore seeding
- `seedData.js` — Initial Jammu & Kashmir showcase listings
- `src/app.js` & `src/firebase.js` — Client marketplace logic, Firebase Auth, and Firestore listeners
- `public/` — `index.html`, `styles.css`, `manifest.webmanifest`, `icons/`, and `images/`
- `firebase-blueprint.json` — Entity schemas and Firestore collection mapping
- `firestore.rules` — Security rules for `listings`, `favorites`, and `inquiries`
