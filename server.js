import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import express from 'express';
import { initializeApp, getApps, applicationDefault } from 'firebase-admin/app';
import { getFirestore } from 'firebase-admin/firestore';
import { SEED_LISTINGS } from './seedData.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const configPath = path.join(__dirname, 'firebase-applet-config.json');
const firebaseConfig = JSON.parse(fs.readFileSync(configPath, 'utf8'));

const app = express();
app.disable('x-powered-by');
app.use(express.json({ limit: '512kb' }));

let db = null;
try {
  const adminApp = getApps().length
    ? getApps()[0]
    : initializeApp({
        credential: applicationDefault(),
        projectId: firebaseConfig.projectId
      });
  db = getFirestore(adminApp, firebaseConfig.firestoreDatabaseId);
} catch (err) {
  console.warn('Admin Firestore initialization deferred:', err.message);
}

let seededOnce = false;
async function ensureSeedListings() {
  if (!db || seededOnce) return;
  try {
    const colRef = db.collection('listings');
    const existing = await colRef.limit(1).get();
    if (existing.empty) {
      const batch = db.batch();
      for (const item of SEED_LISTINGS) {
        const { id, ...data } = item;
        batch.set(colRef.doc(id), data);
      }
      await batch.commit();
      console.log(`Seeded ${SEED_LISTINGS.length} initial listings into ${firebaseConfig.firestoreDatabaseId}`);
    }
    seededOnce = true;
  } catch (err) {
    console.warn('Firestore seed check skipped:', err.message);
  }
}

// Security headers for browser safety
app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'SAMEORIGIN');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
  next();
});

// Static assets with smart cache headers so deploys take effect immediately
app.use(
  express.static(path.join(__dirname, 'public'), {
    maxAge: '1d',
    setHeaders(res, filePath) {
      const base = path.basename(filePath);
      if (
        base === 'index.html' ||
        base === 'sw.js' ||
        base === 'manifest.webmanifest' ||
        base === 'styles.css' ||
        filePath.includes(`${path.sep}dist${path.sep}`)
      ) {
        res.setHeader('Cache-Control', 'no-cache');
      } else if (
        filePath.includes(`${path.sep}images${path.sep}`) ||
        filePath.includes(`${path.sep}icons${path.sep}`)
      ) {
        res.setHeader('Cache-Control', 'public, max-age=86400');
      }
    }
  })
);

function isValidListingId(id) {
  return (
    typeof id === 'string' &&
    id.length >= 1 &&
    id.length <= 128 &&
    /^[A-Za-z0-9._-]+$/.test(id) &&
    !id.includes('..')
  );
}

function normalizeListing(doc) {
  const d = doc.data() || {};
  return {
    id: doc.id,
    ownerId: d.ownerId || '',
    sellerName: d.sellerName || 'Local Seller',
    title: d.title || '',
    description: d.description || '',
    category: d.category || 'Other',
    price: Number(d.price) || 0,
    condition: d.condition || 'Used - Good',
    district: d.district || 'Srinagar',
    locality: d.locality || '',
    imageUrl: d.imageUrl || '/images/swift-car.jpg',
    negotiable: Boolean(d.negotiable),
    isFeatured: Boolean(d.isFeatured),
    isPublic: Boolean(d.isPublic),
    status: d.status === 'sold' ? 'sold' : 'active',
    createdAt: d.createdAt || '',
    updatedAt: d.updatedAt || ''
  };
}

// Health endpoint
app.get('/api/health', (_req, res) => {
  res.json({ ok: true, service: 'panun-qlx', database: firebaseConfig.firestoreDatabaseId });
});

// Single listing endpoint (supports shareable ?listing=<id> deep links and sold status display)
app.get('/api/listings/:id', async (req, res) => {
  if (!db) {
    return res.status(503).json({ error: 'Database unavailable' });
  }
  const id = String(req.params.id || '').trim();
  if (!isValidListingId(id)) {
    return res.status(400).json({ error: 'Invalid listing ID' });
  }
  try {
    await ensureSeedListings();
    const docSnap = await db.collection('listings').doc(id).get();
    if (!docSnap.exists) {
      return res.status(404).json({ error: 'Listing not found' });
    }
    const item = normalizeListing(docSnap);
    if (!item.isPublic && item.status !== 'sold') {
      return res.status(404).json({ error: 'Listing not found' });
    }
    res.setHeader('Cache-Control', 'no-store');
    return res.json({ item });
  } catch (err) {
    console.error('GET /api/listings/:id failed:', err.message);
    return res.status(500).json({ error: 'Unable to load listing right now.' });
  }
});

// Public catalog endpoint (supports search/filter/sort and ?ids= batch hydration for Saved Items)
app.get('/api/listings', async (req, res) => {
  if (!db) {
    return res.status(503).json({ error: 'Database unavailable' });
  }
  try {
    await ensureSeedListings();

    const idsParam = String(req.query.ids || '').trim();
    if (idsParam) {
      const uniqueIds = Array.from(
        new Set(
          idsParam
            .split(',')
            .map((s) => s.trim())
            .filter(isValidListingId)
        )
      ).slice(0, 100);
      if (uniqueIds.length === 0) {
        res.setHeader('Cache-Control', 'no-store');
        return res.json({ items: [], total: 0 });
      }
      const refs = uniqueIds.map((id) => db.collection('listings').doc(id));
      const snaps = await db.getAll(...refs);
      const items = snaps
        .filter((s) => s.exists)
        .map(normalizeListing)
        .filter((item) => item.isPublic || item.status === 'sold');
      res.setHeader('Cache-Control', 'no-store');
      return res.json({ items, total: items.length });
    }

    const snap = await db.collection('listings').where('isPublic', '==', true).limit(500).get();
    let items = snap.docs
      .map(normalizeListing)
      .filter((item) => item.status === 'active');

    const q = String(req.query.q || '').trim().toLowerCase();
    const category = String(req.query.category || '').trim();
    const district = String(req.query.district || '').trim();
    const sort = String(req.query.sort || 'newest').trim();

    if (category && category !== 'All') {
      items = items.filter((item) => item.category === category);
    }
    if (district && district !== 'All J&K') {
      items = items.filter((item) => item.district === district);
    }
    if (q) {
      const terms = q.split(/\s+/).filter(Boolean);
      items = items.filter((item) => {
        const haystack = `${item.title} ${item.description} ${item.category} ${item.district} ${item.locality} ${item.sellerName}`.toLowerCase();
        return terms.every((term) => haystack.includes(term));
      });
    }

    const nowMs = Date.now();
    const safeCreatedMs = (iso) => {
      const ms = Date.parse(iso || '');
      if (!Number.isFinite(ms)) return 0;
      return Math.min(ms, nowMs);
    };

    if (sort === 'price_asc') {
      items.sort((a, b) => a.price - b.price);
    } else if (sort === 'price_desc') {
      items.sort((a, b) => b.price - a.price);
    } else {
      items.sort((a, b) => {
        if (a.isFeatured !== b.isFeatured) return a.isFeatured ? -1 : 1;
        return safeCreatedMs(b.createdAt) - safeCreatedMs(a.createdAt);
      });
    }

    res.setHeader('Cache-Control', 'no-store');
    res.json({ items, total: items.length });
  } catch (err) {
    console.error('GET /api/listings failed:', err.message);
    res.status(500).json({ error: 'Unable to load listings right now.' });
  }
});

// SPA fallback
app.get('*', (req, res) => {
  if (req.path.startsWith('/api/')) {
    return res.status(404).json({ error: 'Not found' });
  }
  res.setHeader('Cache-Control', 'no-cache');
  res.sendFile(path.join(__dirname, 'public', 'index.html'));
});

const port = Number(process.env.PORT || 8080);
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';

const server = app.listen(port, host, () => {
  console.log(`Panun QLX running at http://localhost:${port}`);
  ensureSeedListings();
});

for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    server.close(() => process.exit(0));
  });
}
