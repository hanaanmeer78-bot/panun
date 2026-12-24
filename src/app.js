import { onAuthStateChanged, signOut } from 'firebase/auth';
import {
  addDoc,
  collection,
  deleteDoc,
  doc,
  onSnapshot,
  query,
  setDoc,
  updateDoc,
  where
} from 'firebase/firestore';
import {
  auth,
  db,
  getStandaloneUrl,
  handleFirestoreError,
  OperationType,
  signInWithGoogle
} from './firebase.js';

const CATEGORIES = [
  'All',
  'Cars',
  'Bikes',
  'Mobiles',
  'Properties',
  'Electronics',
  'Furniture',
  'Pashmina & Craft',
  'Saffron & Dry Fruits',
  'Jobs & Services'
];

const PRESET_PHOTOS = [
  { url: '/images/swift-car.jpg', label: 'Car' },
  { url: '/images/cruiser-bike.jpg', label: 'Bike' },
  { url: '/images/smartphone.jpg', label: 'Mobile' },
  { url: '/images/kashmir-home.jpg', label: 'Property' },
  { url: '/images/laptop-desk.jpg', label: 'Electronics' },
  { url: '/images/walnut-table.jpg', label: 'Furniture' },
  { url: '/images/pashmina-shawl.jpg', label: 'Pashmina' },
  { url: '/images/saffron-jar.jpg', label: 'Saffron' }
];

const IS_ANDROID_APP = /PanunQLX-Android/i.test(navigator.userAgent || '');

const state = {
  user: null,
  publicListings: [],
  myListings: [],
  savedListingsMap: new Map(),
  favoriteIds: new Set(),
  receivedInquiries: [],
  sentInquiries: [],
  activeView: 'explore',
  selectedCategory: 'All',
  selectedDistrict: 'All J&K',
  searchQuery: '',
  sortBy: 'newest',
  selectedPhotoUrl: PRESET_PHOTOS[0].url,
  uploadedPhotoDataUrl: '',
  pendingDeleteId: '',
  isLoading: true,
  fetchSeq: 0,
  searchTimer: null,
  unsubscribers: []
};

const els = {
  categoryChips: document.getElementById('category-chips'),
  districtSelect: document.getElementById('district-select'),
  searchForm: document.getElementById('search-form'),
  searchInput: document.getElementById('search-input'),
  searchClearBtn: document.getElementById('search-clear-btn'),
  sortSelect: document.getElementById('sort-select'),
  resultMeta: document.getElementById('result-meta'),
  activeFilters: document.getElementById('active-filters'),
  exploreControls: document.getElementById('explore-controls'),
  listingsSection: document.getElementById('listings-section'),
  listingsGrid: document.getElementById('listings-grid'),
  emptyState: document.getElementById('empty-state'),
  inboxSection: document.getElementById('inbox-section'),
  authBtn: document.getElementById('auth-btn'),
  sellBtn: document.getElementById('sell-btn'),
  heroSellBtn: document.getElementById('hero-sell-btn'),
  heroMyAdsBtn: document.getElementById('hero-my-ads-btn'),
  navSavedBtn: document.getElementById('nav-saved-btn'),
  navInboxBtn: document.getElementById('nav-inbox-btn'),
  savedCount: document.getElementById('saved-count'),
  inboxCount: document.getElementById('inbox-count'),
  brandHomeLink: document.getElementById('brand-home-link'),
  authFallbackBanner: document.getElementById('auth-fallback-banner'),
  detailModal: document.getElementById('detail-modal'),
  detailModalBody: document.getElementById('detail-modal-body'),
  sellModal: document.getElementById('sell-modal'),
  sellModalTitle: document.getElementById('sell-modal-title'),
  sellForm: document.getElementById('sell-form'),
  sellFormError: document.getElementById('sell-form-error'),
  sellSubmitBtn: document.getElementById('sell-submit-btn'),
  editListingId: document.getElementById('edit-listing-id'),
  listingTitle: document.getElementById('listing-title'),
  titleCharCount: document.getElementById('title-char-count'),
  listingCategory: document.getElementById('listing-category'),
  listingCondition: document.getElementById('listing-condition'),
  listingPrice: document.getElementById('listing-price'),
  listingNegotiable: document.getElementById('listing-negotiable'),
  listingDistrict: document.getElementById('listing-district'),
  listingLocality: document.getElementById('listing-locality'),
  listingDescription: document.getElementById('listing-description'),
  descCharCount: document.getElementById('desc-char-count'),
  listingPhotoFile: document.getElementById('listing-photo-file'),
  photoStatusHint: document.getElementById('photo-status-hint'),
  listingImageUrl: document.getElementById('listing-image-url'),
  presetThumbs: document.getElementById('preset-thumbs'),
  photoPreview: document.getElementById('photo-preview'),
  deleteModal: document.getElementById('delete-modal'),
  deleteModalDesc: document.getElementById('delete-modal-desc'),
  confirmDeleteBtn: document.getElementById('confirm-delete-btn'),
  safetyModal: document.getElementById('safety-modal'),
  footerPostBtn: document.getElementById('footer-post-btn'),
  footerSavedBtn: document.getElementById('footer-saved-btn'),
  footerSafetyBtn: document.getElementById('footer-safety-btn'),
  androidAppLink: document.getElementById('android-app-link'),
  toastRegion: document.getElementById('toast-region')
};

function escapeHtml(value) {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function isValidHttpsUrl(url) {
  const s = String(url || '').trim();
  if (s.length > 2048) return false;
  return /^https:\/\/[A-Za-z0-9.-]+(:[0-9]+)?(\/[^\s"'<>]*)?$/.test(s);
}

function sanitizeImageUrl(url) {
  const s = String(url || '').trim();
  if (s.startsWith('/images/') && !s.includes('..')) return s;
  if (isValidHttpsUrl(s)) return s;
  if (s.startsWith('data:image/jpeg;base64,')) return s;
  if (s.startsWith('data:image/webp;base64,')) return s;
  return PRESET_PHOTOS[0].url;
}

function formatPrice(amount) {
  const num = Number(amount) || 0;
  if (num === 0) return 'Free';
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    maximumFractionDigits: 0
  }).format(num);
}

function formatRelativeDate(iso) {
  if (!iso) return 'Recently';
  const diffMs = Date.now() - Date.parse(iso);
  if (!Number.isFinite(diffMs) || diffMs < 0) return 'Just now';
  const mins = Math.floor(diffMs / 60000);
  if (mins < 60) return mins <= 1 ? 'Just now' : `${mins}m ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  const days = Math.floor(hrs / 24);
  if (days < 7) return `${days}d ago`;
  return new Date(iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
}

function showToast(message, isError = false) {
  const el = document.createElement('div');
  el.className = `toast${isError ? ' error' : ''}`;
  el.textContent = message;
  els.toastRegion.appendChild(el);
  window.setTimeout(() => {
    el.remove();
  }, 3600);
}

function showAuthFallback(reasonText) {
  const url = getStandaloneUrl();
  els.authFallbackBanner.innerHTML = `
    <span>${escapeHtml(reasonText)}</span>
    <a href="${escapeHtml(url)}" target="_blank" rel="noopener noreferrer">Open in Browser to Sign In</a>
  `;
  els.authFallbackBanner.hidden = false;
}

function getListingShareUrl(listingId) {
  const url = new URL(window.location.href);
  url.search = '';
  url.hash = '';
  url.searchParams.set('listing', listingId);
  return url.toString();
}

function setListingUrlParam(listingId) {
  const url = new URL(window.location.href);
  if (listingId) {
    url.searchParams.set('listing', listingId);
  } else {
    url.searchParams.delete('listing');
  }
  window.history.replaceState({}, '', `${url.pathname}${url.search}${url.hash}`);
}

async function ensureSignedIn() {
  if (auth.currentUser) return auth.currentUser;
  if (IS_ANDROID_APP) {
    showAuthFallback(
      'Google Sign-In opens securely in your browser. Tap the link to sign in, post ads, save items, and send offers.'
    );
    return null;
  }
  try {
    const user = await signInWithGoogle();
    if (user) {
      els.authFallbackBanner.hidden = true;
      showToast(`Signed in as ${user.displayName || user.email}`);
    }
    return user;
  } catch (err) {
    const code = err?.code || '';
    if (
      window.self !== window.top ||
      code === 'auth/popup-blocked' ||
      code === 'auth/popup-closed-by-user' ||
      code === 'auth/cancelled-popup-request' ||
      code === 'auth/unauthorized-domain'
    ) {
      showAuthFallback(
        'Sign-in popup could not complete inside this view. Open the live page in a full browser tab to continue with Google Sign-In.'
      );
    } else {
      showToast('Sign-in failed. Please try again.', true);
    }
    return null;
  }
}

function clearUserListeners() {
  for (const unsub of state.unsubscribers) {
    try {
      unsub();
    } catch {
      // Ignore cleanup errors
    }
  }
  state.unsubscribers = [];
}

async function hydrateSavedListings() {
  const ids = Array.from(state.favoriteIds);
  if (ids.length === 0) {
    state.savedListingsMap = new Map();
    if (state.activeView === 'saved') renderCurrentView();
    return;
  }
  try {
    const resp = await fetch(`/api/listings?ids=${encodeURIComponent(ids.join(','))}`);
    if (!resp.ok) return;
    const data = await resp.json();
    const nextMap = new Map();
    for (const item of Array.isArray(data.items) ? data.items : []) {
      nextMap.set(item.id, item);
    }
    state.savedListingsMap = nextMap;
    if (state.activeView === 'saved') renderCurrentView();
  } catch {
    // Keep existing cached map if offline
  }
}

function attachUserListeners(user) {
  clearUserListeners();

  const myListingsQuery = query(collection(db, 'listings'), where('ownerId', '==', user.uid));
  const unsubMyListings = onSnapshot(
    myListingsQuery,
    (snap) => {
      state.myListings = snap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)));
      renderCurrentView();
    },
    (err) => {
      try {
        handleFirestoreError(err, OperationType.LIST, 'listings');
      } catch {
        showToast('Could not sync your listings.', true);
      }
    }
  );

  const favQuery = query(collection(db, 'favorites'), where('ownerId', '==', user.uid));
  const unsubFavs = onSnapshot(
    favQuery,
    (snap) => {
      state.favoriteIds = new Set(snap.docs.map((d) => d.data().listingId).filter(Boolean));
      updateCounters();
      hydrateSavedListings();
      renderCurrentView();
    },
    (err) => {
      try {
        handleFirestoreError(err, OperationType.LIST, 'favorites');
      } catch {
        showToast('Could not sync saved items.', true);
      }
    }
  );

  const receivedQuery = query(collection(db, 'inquiries'), where('sellerId', '==', user.uid));
  const unsubReceived = onSnapshot(
    receivedQuery,
    (snap) => {
      state.receivedInquiries = snap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)));
      updateCounters();
      if (state.activeView === 'inbox') renderInbox();
    },
    (err) => {
      try {
        handleFirestoreError(err, OperationType.LIST, 'inquiries');
      } catch {
        showToast('Could not sync received offers.', true);
      }
    }
  );

  const sentQuery = query(collection(db, 'inquiries'), where('buyerId', '==', user.uid));
  const unsubSent = onSnapshot(
    sentQuery,
    (snap) => {
      state.sentInquiries = snap.docs
        .map((d) => ({ id: d.id, ...d.data() }))
        .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)));
      if (state.activeView === 'inbox') renderInbox();
    },
    (err) => {
      try {
        handleFirestoreError(err, OperationType.LIST, 'inquiries');
      } catch {
        showToast('Could not sync sent offers.', true);
      }
    }
  );

  state.unsubscribers.push(unsubMyListings, unsubFavs, unsubReceived, unsubSent);
}

function updateCounters() {
  const favSize = state.favoriteIds.size;
  els.savedCount.textContent = String(favSize);
  els.savedCount.hidden = favSize === 0;

  const openCount = state.receivedInquiries.filter((i) => i.status === 'open').length;
  els.inboxCount.textContent = String(openCount);
  els.inboxCount.hidden = openCount === 0;
}

function updateAuthButton() {
  if (state.user) {
    const label = state.user.displayName?.split(' ')[0] || 'Account';
    els.authBtn.textContent = label;
    els.authBtn.title = `Signed in as ${state.user.email || label} — click to sign out`;
  } else {
    els.authBtn.textContent = 'Sign in';
    els.authBtn.title = 'Sign in with Google';
  }
}

function updateCharCounts() {
  els.titleCharCount.textContent = `${els.listingTitle.value.length}/100`;
  els.descCharCount.textContent = `${els.listingDescription.value.length}/2000`;
}

function syncSearchClearButton() {
  els.searchClearBtn.hidden = els.searchInput.value.length === 0;
}

function renderActiveFilters() {
  if (state.activeView !== 'explore') {
    els.activeFilters.hidden = true;
    els.activeFilters.innerHTML = '';
    return;
  }

  const pills = [];
  if (state.searchQuery.trim()) {
    pills.push(
      `<span class="filter-pill">Search: &ldquo;${escapeHtml(state.searchQuery.trim())}&rdquo; <button type="button" data-clear-filter="q" aria-label="Remove search filter">&times;</button></span>`
    );
  }
  if (state.selectedCategory !== 'All') {
    pills.push(
      `<span class="filter-pill">${escapeHtml(state.selectedCategory)} <button type="button" data-clear-filter="category" aria-label="Remove category filter">&times;</button></span>`
    );
  }
  if (state.selectedDistrict !== 'All J&K') {
    pills.push(
      `<span class="filter-pill">${escapeHtml(state.selectedDistrict)} <button type="button" data-clear-filter="district" aria-label="Remove district filter">&times;</button></span>`
    );
  }

  if (pills.length === 0) {
    els.activeFilters.hidden = true;
    els.activeFilters.innerHTML = '';
    return;
  }

  els.activeFilters.hidden = false;
  els.activeFilters.innerHTML = `${pills.join('')}<button type="button" class="filter-clear-all" data-clear-filter="all">Clear all</button>`;
}

function resetAllFilters() {
  state.selectedCategory = 'All';
  state.selectedDistrict = 'All J&K';
  state.searchQuery = '';
  els.districtSelect.value = 'All J&K';
  els.searchInput.value = '';
  syncSearchClearButton();
  renderCategories();
  fetchPublicListings();
}

async function fetchPublicListings() {
  const seq = ++state.fetchSeq;
  state.isLoading = true;
  renderActiveFilters();
  renderSkeleton();
  try {
    const params = new URLSearchParams();
    if (state.searchQuery.trim()) params.set('q', state.searchQuery.trim());
    if (state.selectedCategory !== 'All') params.set('category', state.selectedCategory);
    if (state.selectedDistrict !== 'All J&K') params.set('district', state.selectedDistrict);
    if (state.sortBy !== 'newest') params.set('sort', state.sortBy);

    const resp = await fetch(`/api/listings?${params.toString()}`);
    if (!resp.ok) throw new Error('Unable to load listings');
    const data = await resp.json();
    if (seq !== state.fetchSeq) return;
    state.publicListings = Array.isArray(data.items) ? data.items : [];
  } catch (err) {
    if (seq !== state.fetchSeq) return;
    console.error(err);
    showToast('Could not refresh listings right now. Check your connection.', true);
  } finally {
    if (seq === state.fetchSeq) {
      state.isLoading = false;
      renderCurrentView();
    }
  }
}

function renderCategories() {
  els.categoryChips.innerHTML = CATEGORIES.map(
    (cat) => `
      <button
        type="button"
        class="cat-chip${state.selectedCategory === cat ? ' active' : ''}"
        data-category="${escapeHtml(cat)}"
      >${escapeHtml(cat)}</button>
    `
  ).join('');

  els.listingCategory.innerHTML = CATEGORIES.filter((c) => c !== 'All')
    .map((cat) => `<option value="${escapeHtml(cat)}">${escapeHtml(cat)}</option>`)
    .join('');
}

function renderPresetThumbs() {
  els.presetThumbs.innerHTML = PRESET_PHOTOS.map(
    (p) => `
      <button
        type="button"
        class="preset-thumb${state.selectedPhotoUrl === p.url ? ' selected' : ''}"
        data-preset-url="${escapeHtml(p.url)}"
        title="${escapeHtml(p.label)}"
      >
        <img src="${escapeHtml(p.url)}" alt="${escapeHtml(p.label)}" />
      </button>
    `
  ).join('');
}

function renderSkeleton() {
  if (state.activeView !== 'explore') return;
  els.emptyState.hidden = true;
  els.listingsGrid.innerHTML = Array.from({ length: 8 })
    .map(() => '<div class="skeleton-card" aria-hidden="true"></div>')
    .join('');
}

function getAllKnownListings() {
  const byId = new Map();
  for (const [id, item] of state.savedListingsMap.entries()) byId.set(id, item);
  for (const item of state.publicListings) byId.set(item.id, item);
  for (const item of state.myListings) byId.set(item.id, item);
  return Array.from(byId.values());
}

function createListingCardHtml(item, showOwnerControls = false) {
  const isSaved = state.favoriteIds.has(item.id);
  const badgeHtml =
    item.status === 'sold'
      ? '<span class="card-badge badge-sold">Sold</span>'
      : item.isFeatured
        ? '<span class="card-badge badge-featured">Featured</span>'
        : Number(item.price) === 0
          ? '<span class="card-badge badge-free">Free</span>'
          : '';

  const ownerActionsHtml = showOwnerControls
    ? `
      <div class="card-owner-actions" data-stop-card="true">
        <button type="button" data-action="edit" data-id="${escapeHtml(item.id)}">Edit</button>
        <button type="button" data-action="toggle-sold" data-id="${escapeHtml(item.id)}">${
          item.status === 'sold' ? 'Relist' : 'Mark Sold'
        }</button>
        <button type="button" class="btn-danger-soft" data-action="delete" data-id="${escapeHtml(item.id)}">Delete</button>
      </div>
    `
    : '';

  return `
    <article class="listing-card" data-listing-id="${escapeHtml(item.id)}">
      <div class="card-media">
        <img src="${escapeHtml(sanitizeImageUrl(item.imageUrl))}" alt="${escapeHtml(item.title)}" loading="lazy" />
        ${badgeHtml}
        <button
          type="button"
          class="fav-btn${isSaved ? ' is-saved' : ''}"
          data-action="fav"
          data-id="${escapeHtml(item.id)}"
          aria-label="${isSaved ? 'Remove from saved' : 'Save listing'}"
        >
          <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
            <path
              d="M12 20.5 4.9 13.8a4.7 4.7 0 0 1 6.7-6.6L12 7.6l.4-.4a4.7 4.7 0 0 1 6.7 6.6L12 20.5Z"
              stroke="currentColor"
              stroke-width="2"
              fill="${isSaved ? 'currentColor' : 'none'}"
              stroke-linejoin="round"
            />
          </svg>
        </button>
      </div>
      <div class="card-body">
        <div class="card-price-row">
          <span class="card-price">${escapeHtml(formatPrice(item.price))}</span>
          ${item.negotiable && Number(item.price) > 0 ? '<span class="card-neg">Negotiable</span>' : ''}
        </div>
        <h3 class="card-title">${escapeHtml(item.title)}</h3>
        <span class="card-condition">${escapeHtml(item.category)} · ${escapeHtml(item.condition)}</span>
        <div class="card-footer">
          <span>${escapeHtml(item.locality ? `${item.locality}, ${item.district}` : item.district)}</span>
          <span>${escapeHtml(formatRelativeDate(item.createdAt))}</span>
        </div>
      </div>
      ${ownerActionsHtml}
    </article>
  `;
}

function renderCurrentView() {
  document.querySelectorAll('.view-tab').forEach((btn) => {
    const active = btn.dataset.view === state.activeView;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-selected', String(active));
  });

  renderActiveFilters();

  if (state.activeView === 'inbox') {
    els.listingsSection.hidden = true;
    els.exploreControls.hidden = true;
    els.inboxSection.hidden = false;
    renderInbox();
    return;
  }

  els.inboxSection.hidden = true;
  els.listingsSection.hidden = false;
  els.exploreControls.hidden = state.activeView !== 'explore';

  let list = [];
  let showOwnerControls = false;
  let missingSavedIds = [];

  if (state.activeView === 'explore') {
    list = state.publicListings;
    els.resultMeta.textContent = `${list.length} ${list.length === 1 ? 'ad' : 'ads'} in ${state.selectedDistrict}`;
  } else if (state.activeView === 'saved') {
    const knownMap = new Map(getAllKnownListings().map((i) => [i.id, i]));
    for (const id of state.favoriteIds) {
      if (knownMap.has(id)) {
        list.push(knownMap.get(id));
      } else {
        missingSavedIds.push(id);
      }
    }
  } else if (state.activeView === 'my-ads') {
    list = state.myListings;
    showOwnerControls = true;
  }

  if (state.activeView === 'explore' && state.isLoading) {
    renderSkeleton();
    return;
  }

  if (list.length === 0) {
    els.listingsGrid.innerHTML = '';
    els.emptyState.hidden = false;
    if (state.activeView === 'explore') {
      els.emptyState.innerHTML = `
        <h3>No matching ads found</h3>
        <p>Try clearing your search filter or exploring all 20 Jammu &amp; Kashmir districts.</p>
        <button type="button" class="btn-primary" id="reset-filters-btn">Show all listings</button>
      `;
      document.getElementById('reset-filters-btn')?.addEventListener('click', resetAllFilters);
    } else if (state.activeView === 'saved') {
      if (state.user && missingSavedIds.length > 0) {
        els.emptyState.innerHTML = `
          <h3>Your saved items were removed</h3>
          <p>${missingSavedIds.length} saved ${missingSavedIds.length === 1 ? 'listing is' : 'listings are'} no longer available.</p>
          <button type="button" class="btn-secondary" id="clear-stale-favs-btn">Clean up saved items</button>
        `;
        document.getElementById('clear-stale-favs-btn')?.addEventListener('click', () => removeStaleFavorites(missingSavedIds));
      } else {
        els.emptyState.innerHTML = state.user
          ? `
            <h3>No saved items yet</h3>
            <p>Tap the heart icon on any listing to keep track of deals you love.</p>
            <button type="button" class="btn-primary" id="go-explore-btn">Browse Listings</button>
          `
          : `
            <h3>Sign in to view your saved items</h3>
            <p>Keep favorite cars, phones, crafts, and properties synced across your devices.</p>
            <button type="button" class="btn-primary" id="empty-signin-btn">Sign in with Google</button>
          `;
        document.getElementById('go-explore-btn')?.addEventListener('click', () => switchView('explore'));
        document.getElementById('empty-signin-btn')?.addEventListener('click', ensureSignedIn);
      }
    } else {
      els.emptyState.innerHTML = state.user
        ? `
          <h3>You haven't posted any ads yet</h3>
          <p>Turn items you no longer need into cash by reaching local buyers across J&amp;K.</p>
          <button type="button" class="btn-primary" id="empty-sell-btn">Post Your First Ad</button>
        `
        : `
          <h3>Sign in to manage your ads</h3>
          <p>Post new listings, mark items as sold, and edit prices anytime.</p>
          <button type="button" class="btn-primary" id="empty-signin-btn">Sign in with Google</button>
        `;
      document.getElementById('empty-sell-btn')?.addEventListener('click', () => openSellModal());
      document.getElementById('empty-signin-btn')?.addEventListener('click', ensureSignedIn);
    }
    return;
  }

  els.emptyState.hidden = true;
  els.listingsGrid.innerHTML = list.map((item) => createListingCardHtml(item, showOwnerControls)).join('');
}

async function removeStaleFavorites(ids) {
  const user = auth.currentUser;
  if (!user) return;
  try {
    await Promise.all(ids.map((id) => deleteDoc(doc(db, 'favorites', `${user.uid}_${id}`))));
    showToast('Removed unavailable items from Saved.');
  } catch {
    showToast('Could not clean up saved items.', true);
  }
}

function renderInbox() {
  if (!state.user) {
    els.inboxSection.innerHTML = `
      <div class="empty-state">
        <h3>Sign in to view offers &amp; messages</h3>
        <p>Chat safely with buyers and sellers on your Panun QLX listings.</p>
        <button type="button" class="btn-primary" id="inbox-signin-btn">Sign in with Google</button>
      </div>
    `;
    document.getElementById('inbox-signin-btn')?.addEventListener('click', ensureSignedIn);
    return;
  }

  const receivedHtml = state.receivedInquiries.length
    ? state.receivedInquiries
        .map((inq) => {
          const isClosed = inq.status === 'closed';
          const safeStatus = ['open', 'replied', 'closed'].includes(inq.status) ? inq.status : 'open';
          return `
          <div class="inquiry-card">
            <div class="inquiry-head">
              <strong>${escapeHtml(inq.listingTitle)}</strong>
              <span class="inquiry-status status-${safeStatus}">${escapeHtml(safeStatus)}</span>
            </div>
            <div class="inquiry-meta">
              From ${escapeHtml(inq.buyerName)}${
                inq.offerPrice > 0 ? ` · Offer: <strong>${escapeHtml(formatPrice(inq.offerPrice))}</strong>` : ''
              } · ${escapeHtml(formatRelativeDate(inq.createdAt))}
            </div>
            <p class="inquiry-msg">${escapeHtml(inq.message)}</p>
            ${inq.sellerReply ? `<div class="inquiry-reply"><strong>Your reply:</strong> ${escapeHtml(inq.sellerReply)}</div>` : ''}
            ${
              isClosed
                ? '<p class="field-hint">This inquiry is closed.</p>'
                : `
                <form class="reply-form" data-reply-id="${escapeHtml(inq.id)}">
                  <input type="text" maxlength="1000" placeholder="${inq.sellerReply ? 'Update your reply...' : 'Reply to buyer...'}" required />
                  <button type="submit" class="btn-primary">Send</button>
                </form>
                <div class="inquiry-actions">
                  <button type="button" class="btn-link-subtle" data-close-inquiry="${escapeHtml(inq.id)}">Close inquiry</button>
                </div>
              `
            }
          </div>
        `;
        })
        .join('')
    : '<p class="field-hint">No buyer inquiries received yet.</p>';

  const sentHtml = state.sentInquiries.length
    ? state.sentInquiries
        .map((inq) => {
          const safeStatus = ['open', 'replied', 'closed'].includes(inq.status) ? inq.status : 'open';
          return `
          <div class="inquiry-card">
            <div class="inquiry-head">
              <strong>${escapeHtml(inq.listingTitle)}</strong>
              <span class="inquiry-status status-${safeStatus}">${escapeHtml(safeStatus)}</span>
            </div>
            <div class="inquiry-meta">
              To ${escapeHtml(inq.sellerName)}${
                inq.offerPrice > 0 ? ` · Your offer: <strong>${escapeHtml(formatPrice(inq.offerPrice))}</strong>` : ''
              } · ${escapeHtml(formatRelativeDate(inq.createdAt))}
            </div>
            <p class="inquiry-msg">${escapeHtml(inq.message)}</p>
            ${inq.sellerReply ? `<div class="inquiry-reply"><strong>Seller reply:</strong> ${escapeHtml(inq.sellerReply)}</div>` : ''}
          </div>
        `;
        })
        .join('')
    : '<p class="field-hint">You haven’t sent any offers or messages yet.</p>';

  els.inboxSection.innerHTML = `
    <div class="inbox-grid">
      <div class="inbox-column">
        <h3>Received on My Ads (${state.receivedInquiries.length})</h3>
        ${receivedHtml}
      </div>
      <div class="inbox-column">
        <h3>Sent Offers &amp; Messages (${state.sentInquiries.length})</h3>
        ${sentHtml}
      </div>
    </div>
  `;

  els.inboxSection.querySelectorAll('.reply-form').forEach((form) => {
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      const id = form.dataset.replyId;
      const input = form.querySelector('input');
      const submitBtn = form.querySelector('button[type="submit"]');
      const reply = input.value.trim();
      if (!reply) return;
      submitBtn.disabled = true;
      try {
        await updateDoc(doc(db, 'inquiries', id), {
          sellerReply: reply,
          status: 'replied',
          updatedAt: new Date().toISOString()
        });
        showToast('Reply sent to buyer.');
      } catch (err) {
        try {
          handleFirestoreError(err, OperationType.UPDATE, `inquiries/${id}`);
        } catch {
          showToast('Could not send reply. Please try again.', true);
        }
      } finally {
        submitBtn.disabled = false;
      }
    });
  });

  els.inboxSection.querySelectorAll('[data-close-inquiry]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const id = btn.dataset.closeInquiry;
      btn.disabled = true;
      try {
        await updateDoc(doc(db, 'inquiries', id), {
          status: 'closed',
          updatedAt: new Date().toISOString()
        });
        showToast('Inquiry closed.');
      } catch (err) {
        try {
          handleFirestoreError(err, OperationType.UPDATE, `inquiries/${id}`);
        } catch {
          showToast('Could not close inquiry.', true);
        }
      } finally {
        btn.disabled = false;
      }
    });
  });
}

function openModal(modalEl) {
  modalEl.hidden = false;
  document.body.style.overflow = 'hidden';
}

function closeModal(modalEl) {
  modalEl.hidden = true;
  if (modalEl === els.detailModal) {
    setListingUrlParam('');
  }
  const anyOpen = Array.from(document.querySelectorAll('.modal-backdrop')).some((m) => !m.hidden);
  if (!anyOpen) {
    document.body.style.overflow = '';
  }
}

async function shareListing(item) {
  const url = getListingShareUrl(item.id);
  const shareText = `${item.title} — ${formatPrice(item.price)} (${item.district}) on Panun QLX`;
  if (navigator.share) {
    try {
      await navigator.share({ title: item.title, text: shareText, url });
      return;
    } catch (err) {
      if (err?.name === 'AbortError') return;
    }
  }
  try {
    await navigator.clipboard.writeText(url);
    showToast('Listing link copied!');
  } catch {
    showToast(url);
  }
}

async function openDetailModalById(listingId) {
  let item = getAllKnownListings().find((x) => x.id === listingId);
  if (!item) {
    try {
      const resp = await fetch(`/api/listings/${encodeURIComponent(listingId)}`);
      if (resp.ok) {
        const data = await resp.json();
        item = data.item;
        if (item) state.savedListingsMap.set(item.id, item);
      }
    } catch {
      // Ignore network errors
    }
  }
  if (!item) {
    setListingUrlParam('');
    showToast('That listing is no longer available.', true);
    return;
  }
  openDetailModal(item);
}

function openDetailModal(item) {
  const isOwner = state.user && item.ownerId === state.user.uid;
  const isSaved = state.favoriteIds.has(item.id);
  const isSold = item.status === 'sold';

  setListingUrlParam(item.id);

  els.detailModalBody.innerHTML = `
    <div class="detail-layout">
      <div class="detail-photo-pane">
        <img src="${escapeHtml(sanitizeImageUrl(item.imageUrl))}" alt="${escapeHtml(item.title)}" />
      </div>
      <div class="detail-info-pane">
        <div class="detail-tags">
          <span class="detail-tag">${escapeHtml(item.category)}</span>
          <span class="detail-tag">${escapeHtml(item.condition)}</span>
          <span class="detail-tag">${escapeHtml(isSold ? 'Sold' : 'Available')}</span>
        </div>
        <div class="detail-price">${escapeHtml(formatPrice(item.price))}</div>
        <h2 class="detail-title" id="detail-title">${escapeHtml(item.title)}</h2>
        <p class="detail-desc">${escapeHtml(item.description)}</p>
        <div class="detail-seller-box">
          <div>
            <strong>${escapeHtml(item.sellerName)}</strong>
            <span>${escapeHtml(item.locality ? `${item.locality}, ${item.district}` : item.district)} · Posted ${escapeHtml(formatRelativeDate(item.createdAt))}</span>
          </div>
          <div class="detail-action-row">
            <button type="button" class="btn-share" id="detail-share-btn" aria-label="Share listing">Share</button>
            ${!isSold || isOwner || isSaved ? `<button type="button" class="btn-secondary" id="detail-fav-btn">${isSaved ? 'Saved' : 'Save'}</button>` : ''}
          </div>
        </div>

        ${
          isOwner
            ? `
            <div class="offer-form">
              <p class="field-hint">This is your listing. Manage it from My Ads or edit directly below.</p>
              <button type="button" class="btn-primary" id="detail-edit-btn">Edit This Listing</button>
            </div>
          `
            : isSold
              ? `
              <div class="offer-form">
                <div class="sold-notice">This item has been marked as sold and is no longer accepting offers.</div>
              </div>
            `
              : `
              <form class="offer-form" id="inquiry-form">
                <div class="field">
                  <label for="offer-price">Your Offer (₹ optional)</label>
                  <input id="offer-price" type="number" min="0" max="500000000" placeholder="${escapeHtml(String(item.price))}" />
                </div>
                <div class="field">
                  <label for="offer-message">Message Seller</label>
                  <textarea id="offer-message" rows="3" maxlength="1000" required placeholder="Hi, is this still available? When can I inspect it?"></textarea>
                </div>
                <button type="submit" class="btn-primary" id="inquiry-submit-btn">Send Offer / Message</button>
              </form>
            `
        }
      </div>
    </div>
  `;

  document.getElementById('detail-share-btn')?.addEventListener('click', () => shareListing(item));

  document.getElementById('detail-fav-btn')?.addEventListener('click', async () => {
    await toggleFavorite(item.id);
    const btn = document.getElementById('detail-fav-btn');
    if (!btn) return;
    const savedNow = state.favoriteIds.has(item.id);
    if (isSold && !isOwner && !savedNow) {
      btn.remove();
      return;
    }
    btn.textContent = savedNow ? 'Saved' : 'Save';
  });

  document.getElementById('detail-edit-btn')?.addEventListener('click', () => {
    closeModal(els.detailModal);
    openSellModal(item);
  });

  document.getElementById('inquiry-form')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const user = await ensureSignedIn();
    if (!user) return;
    if (user.uid === item.ownerId) {
      showToast('You cannot send an offer on your own listing.', true);
      return;
    }
    const offerPriceVal = Number(document.getElementById('offer-price').value || 0);
    const message = document.getElementById('offer-message').value.trim();
    if (!message) return;

    const btn = document.getElementById('inquiry-submit-btn');
    btn.disabled = true;
    try {
      const now = new Date().toISOString();
      await addDoc(collection(db, 'inquiries'), {
        listingId: item.id,
        listingTitle: item.title.slice(0, 100),
        sellerId: item.ownerId,
        sellerName: item.sellerName.slice(0, 80),
        buyerId: user.uid,
        buyerName: (user.displayName || user.email?.split('@')[0] || 'Buyer').slice(0, 80),
        offerPrice: Number.isFinite(offerPriceVal) && offerPriceVal >= 0 ? offerPriceVal : 0,
        message: message.slice(0, 1000),
        sellerReply: '',
        status: 'open',
        createdAt: now,
        updatedAt: now
      });
      closeModal(els.detailModal);
      showToast('Offer sent! Track replies in Offers & Messages.');
    } catch (err) {
      try {
        handleFirestoreError(err, OperationType.CREATE, 'inquiries');
      } catch {
        showToast('Could not send your message. Please try again.', true);
      }
    } finally {
      btn.disabled = false;
    }
  });

  openModal(els.detailModal);
}

function openSellModal(existingItem = null) {
  els.sellFormError.hidden = true;
  els.sellForm.reset();
  els.listingPhotoFile.value = '';
  state.uploadedPhotoDataUrl = '';
  els.photoStatusHint.textContent = 'Upload a photo (auto-compressed for fast loading) or pick a gallery thumbnail:';

  if (existingItem) {
    els.sellModalTitle.textContent = 'Edit Listing';
    els.sellSubmitBtn.textContent = 'Save Changes';
    els.editListingId.value = existingItem.id;
    els.listingTitle.value = existingItem.title || '';
    els.listingCategory.value = existingItem.category || 'Cars';
    els.listingCondition.value = existingItem.condition || 'Used - Good';
    els.listingPrice.value = existingItem.price ?? '';
    els.listingNegotiable.checked = Boolean(existingItem.negotiable);
    els.listingDistrict.value = existingItem.district || 'Srinagar';
    els.listingLocality.value = existingItem.locality || '';
    els.listingDescription.value = existingItem.description || '';
    const existingUrl = sanitizeImageUrl(existingItem.imageUrl);
    state.selectedPhotoUrl = existingUrl;
    if (existingUrl.startsWith('data:image/')) {
      state.uploadedPhotoDataUrl = existingUrl;
      els.listingImageUrl.value = '';
      els.photoStatusHint.textContent = 'Current uploaded photo kept — upload a new one or pick a thumbnail to replace it.';
    } else if (existingUrl.startsWith('/images/')) {
      els.listingImageUrl.value = '';
    } else {
      els.listingImageUrl.value = existingUrl;
    }
  } else {
    els.sellModalTitle.textContent = 'Post a Listing';
    els.sellSubmitBtn.textContent = 'Publish Listing';
    els.editListingId.value = '';
    els.listingNegotiable.checked = true;
    state.selectedPhotoUrl = PRESET_PHOTOS[0].url;
    els.listingImageUrl.value = '';
  }

  updateCharCounts();
  els.photoPreview.src = state.selectedPhotoUrl;
  renderPresetThumbs();
  openModal(els.sellModal);
}

function openDeleteModal(item) {
  state.pendingDeleteId = item.id;
  els.deleteModalDesc.textContent = `Permanently delete "${item.title}"? This action cannot be undone.`;
  openModal(els.deleteModal);
}

async function compressImageToDataUrl(file) {
  const dataUrl = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = reject;
    reader.readAsDataURL(file);
  });

  const img = await new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = reject;
    image.src = dataUrl;
  });

  const attempts = [
    { maxW: 860, quality: 0.78 },
    { maxW: 720, quality: 0.65 },
    { maxW: 580, quality: 0.52 },
    { maxW: 460, quality: 0.42 }
  ];

  for (const { maxW, quality } of attempts) {
    const scale = img.width > maxW ? maxW / img.width : 1;
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(img.width * scale));
    canvas.height = Math.max(1, Math.round(img.height * scale));
    const ctx = canvas.getContext('2d');
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
    const out = canvas.toDataURL('image/jpeg', quality);
    if (out.length <= 340000) return out;
  }

  throw new Error('Image too large after compression');
}

async function toggleFavorite(listingId) {
  const user = await ensureSignedIn();
  if (!user) return;
  const favDocId = `${user.uid}_${listingId}`;
  const favRef = doc(db, 'favorites', favDocId);
  try {
    if (state.favoriteIds.has(listingId)) {
      await deleteDoc(favRef);
      showToast('Removed from saved items.');
    } else {
      await setDoc(favRef, {
        ownerId: user.uid,
        listingId,
        createdAt: new Date().toISOString()
      });
      showToast('Saved to your favorites.');
    }
  } catch (err) {
    try {
      handleFirestoreError(err, OperationType.WRITE, `favorites/${favDocId}`);
    } catch {
      showToast('Could not update saved items.', true);
    }
  }
}

function switchView(view) {
  state.activeView = view;
  renderCurrentView();
}

function wireEvents() {
  els.brandHomeLink.addEventListener('click', (e) => {
    e.preventDefault();
    state.activeView = 'explore';
    resetAllFilters();
  });

  els.categoryChips.addEventListener('click', (e) => {
    const btn = e.target.closest('.cat-chip');
    if (!btn) return;
    state.selectedCategory = btn.dataset.category;
    renderCategories();
    state.activeView = 'explore';
    fetchPublicListings();
  });

  els.activeFilters.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-clear-filter]');
    if (!btn) return;
    const target = btn.dataset.clearFilter;
    if (target === 'all') {
      resetAllFilters();
      return;
    }
    if (target === 'q') {
      state.searchQuery = '';
      els.searchInput.value = '';
      syncSearchClearButton();
    } else if (target === 'category') {
      state.selectedCategory = 'All';
      renderCategories();
    } else if (target === 'district') {
      state.selectedDistrict = 'All J&K';
      els.districtSelect.value = 'All J&K';
    }
    fetchPublicListings();
  });

  els.districtSelect.addEventListener('change', () => {
    state.selectedDistrict = els.districtSelect.value;
    state.activeView = 'explore';
    fetchPublicListings();
  });

  els.sortSelect.addEventListener('change', () => {
    state.sortBy = els.sortSelect.value;
    fetchPublicListings();
  });

  els.searchInput.addEventListener('input', () => {
    syncSearchClearButton();
    window.clearTimeout(state.searchTimer);
    state.searchTimer = window.setTimeout(() => {
      const nextQ = els.searchInput.value.trim();
      if (nextQ !== state.searchQuery) {
        state.searchQuery = nextQ;
        state.activeView = 'explore';
        fetchPublicListings();
      }
    }, 320);
  });

  els.searchClearBtn.addEventListener('click', () => {
    window.clearTimeout(state.searchTimer);
    els.searchInput.value = '';
    syncSearchClearButton();
    state.searchQuery = '';
    state.activeView = 'explore';
    fetchPublicListings();
    els.searchInput.focus();
  });

  els.searchForm.addEventListener('submit', (e) => {
    e.preventDefault();
    window.clearTimeout(state.searchTimer);
    state.searchQuery = els.searchInput.value.trim();
    state.activeView = 'explore';
    fetchPublicListings();
  });

  document.querySelectorAll('.view-tab').forEach((tab) => {
    tab.addEventListener('click', () => switchView(tab.dataset.view));
  });

  els.navSavedBtn.addEventListener('click', () => switchView('saved'));
  els.navInboxBtn.addEventListener('click', () => switchView('inbox'));
  els.heroMyAdsBtn.addEventListener('click', () => switchView('my-ads'));
  els.footerSavedBtn.addEventListener('click', () => switchView('saved'));
  els.footerSafetyBtn.addEventListener('click', () => openModal(els.safetyModal));

  const openSellHandler = () => openSellModal();
  els.sellBtn.addEventListener('click', openSellHandler);
  els.heroSellBtn.addEventListener('click', openSellHandler);
  els.footerPostBtn.addEventListener('click', openSellHandler);

  els.authBtn.addEventListener('click', async () => {
    if (state.user) {
      await signOut(auth);
      showToast('Signed out.');
    } else {
      await ensureSignedIn();
    }
  });

  els.listingsGrid.addEventListener('click', async (e) => {
    const actionBtn = e.target.closest('[data-action]');
    if (actionBtn) {
      e.stopPropagation();
      const action = actionBtn.dataset.action;
      const id = actionBtn.dataset.id;
      if (action === 'fav') {
        await toggleFavorite(id);
      } else if (action === 'edit') {
        const item = state.myListings.find((x) => x.id === id);
        if (item) openSellModal(item);
      } else if (action === 'toggle-sold') {
        const item = state.myListings.find((x) => x.id === id);
        if (!item) return;
        const nextStatus = item.status === 'sold' ? 'active' : 'sold';
        actionBtn.disabled = true;
        try {
          await updateDoc(doc(db, 'listings', id), {
            status: nextStatus,
            isPublic: nextStatus === 'active',
            updatedAt: new Date().toISOString()
          });
          showToast(nextStatus === 'sold' ? 'Listing marked as sold.' : 'Listing is live again.');
          fetchPublicListings();
        } catch (err) {
          try {
            handleFirestoreError(err, OperationType.UPDATE, `listings/${id}`);
          } catch {
            showToast('Could not update listing status. Please try again.', true);
          }
        } finally {
          actionBtn.disabled = false;
        }
      } else if (action === 'delete') {
        const item = state.myListings.find((x) => x.id === id);
        if (item) openDeleteModal(item);
      }
      return;
    }

    const card = e.target.closest('.listing-card');
    if (card) {
      openDetailModalById(card.dataset.listingId);
    }
  });

  els.confirmDeleteBtn.addEventListener('click', async () => {
    const id = state.pendingDeleteId;
    if (!id) return;
    els.confirmDeleteBtn.disabled = true;
    try {
      await deleteDoc(doc(db, 'listings', id));
      state.pendingDeleteId = '';
      closeModal(els.deleteModal);
      showToast('Listing deleted.');
      fetchPublicListings();
    } catch (err) {
      try {
        handleFirestoreError(err, OperationType.DELETE, `listings/${id}`);
      } catch {
        showToast('Could not delete listing. Please try again.', true);
      }
    } finally {
      els.confirmDeleteBtn.disabled = false;
    }
  });

  els.listingTitle.addEventListener('input', updateCharCounts);
  els.listingDescription.addEventListener('input', updateCharCounts);

  els.photoPreview.addEventListener('error', () => {
    if (els.photoPreview.src !== new URL(PRESET_PHOTOS[0].url, window.location.origin).href) {
      els.photoPreview.src = PRESET_PHOTOS[0].url;
      showToast('Could not load that image URL — showing default preview.', true);
    }
  });

  els.presetThumbs.addEventListener('click', (e) => {
    const btn = e.target.closest('.preset-thumb');
    if (!btn) return;
    state.selectedPhotoUrl = btn.dataset.presetUrl;
    state.uploadedPhotoDataUrl = '';
    els.listingPhotoFile.value = '';
    els.listingImageUrl.value = '';
    els.photoStatusHint.textContent = 'Upload a photo (auto-compressed for fast loading) or pick a gallery thumbnail:';
    els.photoPreview.src = state.selectedPhotoUrl;
    renderPresetThumbs();
  });

  els.listingImageUrl.addEventListener('input', () => {
    const val = els.listingImageUrl.value.trim();
    if (!val) {
      const fallback = state.uploadedPhotoDataUrl || state.selectedPhotoUrl || PRESET_PHOTOS[0].url;
      els.photoPreview.src = sanitizeImageUrl(fallback);
      return;
    }
    if (isValidHttpsUrl(val)) {
      state.selectedPhotoUrl = val;
      els.photoPreview.src = val;
    }
  });

  els.listingPhotoFile.addEventListener('change', async () => {
    const file = els.listingPhotoFile.files?.[0];
    if (!file) return;
    els.photoStatusHint.textContent = 'Compressing photo...';
    try {
      const dataUrl = await compressImageToDataUrl(file);
      state.uploadedPhotoDataUrl = dataUrl;
      state.selectedPhotoUrl = dataUrl;
      els.listingImageUrl.value = '';
      els.photoPreview.src = dataUrl;
      els.photoStatusHint.textContent = `Photo ready (${Math.round(dataUrl.length / 1024)} KB).`;
      renderPresetThumbs();
    } catch {
      els.photoStatusHint.textContent = 'Could not compress that photo. Try a smaller image or pick a thumbnail.';
      showToast('Could not process that photo. Please try a smaller image.', true);
    }
  });

  els.sellForm.addEventListener('submit', async (e) => {
    e.preventDefault();
    els.sellFormError.hidden = true;

    const user = await ensureSignedIn();
    if (!user) return;

    const editId = els.editListingId.value.trim();
    const title = els.listingTitle.value.trim();
    const category = els.listingCategory.value;
    const condition = els.listingCondition.value;
    const price = Number(els.listingPrice.value);
    const negotiable = els.listingNegotiable.checked;
    const district = els.listingDistrict.value;
    const locality = els.listingLocality.value.trim();
    const description = els.listingDescription.value.trim();
    const manualUrl = els.listingImageUrl.value.trim();

    if (manualUrl && !isValidHttpsUrl(manualUrl)) {
      els.sellFormError.textContent = 'Image URL must start with https:// (or leave blank to use the selected thumbnail/upload).';
      els.sellFormError.hidden = false;
      return;
    }

    const imageUrl = sanitizeImageUrl(manualUrl || state.uploadedPhotoDataUrl || state.selectedPhotoUrl);

    if (title.length < 4 || !Number.isFinite(price) || price < 0 || !locality || description.length < 10) {
      els.sellFormError.textContent = 'Please enter a descriptive title (4+ chars), valid price, locality, and description (10+ characters).';
      els.sellFormError.hidden = false;
      return;
    }

    els.sellSubmitBtn.disabled = true;
    const now = new Date().toISOString();

    try {
      if (editId) {
        await updateDoc(doc(db, 'listings', editId), {
          title,
          category,
          condition,
          price,
          negotiable,
          district,
          locality,
          description,
          imageUrl,
          updatedAt: now
        });
        showToast('Listing updated.');
      } else {
        await addDoc(collection(db, 'listings'), {
          ownerId: user.uid,
          sellerName: (user.displayName || user.email?.split('@')[0] || 'Local Seller').slice(0, 80),
          title,
          category,
          condition,
          price,
          negotiable,
          district,
          locality,
          description,
          imageUrl,
          isFeatured: false,
          isPublic: true,
          status: 'active',
          createdAt: now,
          updatedAt: now
        });
        showToast('Your ad is now live on Panun QLX!');
      }
      closeModal(els.sellModal);
      await fetchPublicListings();
      switchView(editId ? 'my-ads' : 'explore');
    } catch (err) {
      try {
        handleFirestoreError(err, editId ? OperationType.UPDATE : OperationType.CREATE, 'listings');
      } catch {
        els.sellFormError.textContent = 'Unable to save listing right now. Please check your connection and try again.';
        els.sellFormError.hidden = false;
      }
    } finally {
      els.sellSubmitBtn.disabled = false;
    }
  });

  document.querySelectorAll('[data-close-modal]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = document.getElementById(btn.dataset.closeModal);
      if (target) closeModal(target);
    });
  });

  document.querySelectorAll('.modal-backdrop').forEach((backdrop) => {
    backdrop.addEventListener('click', (e) => {
      if (e.target === backdrop) closeModal(backdrop);
    });
  });

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      document.querySelectorAll('.modal-backdrop').forEach((m) => {
        if (!m.hidden) closeModal(m);
      });
    }
  });
}

function registerServiceWorker() {
  if ('serviceWorker' in navigator && !IS_ANDROID_APP) {
    window.addEventListener('load', () => {
      navigator.serviceWorker.register('/sw.js').catch(() => {});
    });
  }
}

async function init() {
  if (IS_ANDROID_APP && els.androidAppLink) {
    els.androidAppLink.hidden = true;
  }

  renderCategories();
  renderPresetThumbs();
  updateCharCounts();
  syncSearchClearButton();
  wireEvents();
  registerServiceWorker();

  onAuthStateChanged(auth, (user) => {
    state.user = user || null;
    updateAuthButton();
    if (user) {
      els.authFallbackBanner.hidden = true;
      attachUserListeners(user);
    } else {
      clearUserListeners();
      state.myListings = [];
      state.savedListingsMap = new Map();
      state.favoriteIds = new Set();
      state.receivedInquiries = [];
      state.sentInquiries = [];
      updateCounters();
      renderCurrentView();
    }
  });

  await fetchPublicListings();

  // Open shared listing deep link (?listing=<id>)
  const deepLinkId = new URLSearchParams(window.location.search).get('listing');
  if (deepLinkId) {
    openDetailModalById(deepLinkId);
  }
}

init();
