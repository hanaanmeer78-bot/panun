package com.panunqlx.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 100% Native Android marketplace activity — zero WebView, zero browser redirects.
 * All browsing, search, posting, editing, saved items, messaging, and Google Sign-In
 * run natively inside the app backed by Cloud Run + Firebase Auth + Cloud Firestore.
 */
public class MainActivity extends Activity {
    private static final int RC_GOOGLE_SIGN_IN = 1001;
    private static final int RC_POST_LISTING = 1002;
    private static final int RC_DETAIL = 1003;
    private static final long BACK_EXIT_INTERVAL_MS = 2000L;
    private static final long SPLASH_TIMEOUT_MS = 5000L;

    private static final String TAB_EXPLORE = "explore";
    private static final String TAB_SAVED = "saved";
    private static final String TAB_MY_ADS = "my_ads";
    private static final String TAB_INBOX = "inbox";

    private AuthManager authManager;
    private MarketplaceApi api;
    private Handler mainHandler;
    private Runnable splashTimeoutRunnable;
    private Runnable searchDebounceRunnable;
    private OnBackInvokedCallback backInvokedCallback;

    // App state
    private String activeTab = TAB_EXPLORE;
    private String selectedCategory = "All";
    private String selectedDistrict = "All J&K";
    private String selectedSort = "newest";
    private String searchQuery = "";
    private boolean inboxShowingReceived = true;
    private int fetchSeq = 0;
    private boolean splashHidden = false;
    private long lastBackPressMs = 0L;
    private Runnable pendingAuthAction;

    private List<Models.Listing> publicListings = new ArrayList<>();
    private List<Models.Listing> myListings = new ArrayList<>();
    private Map<String, Models.Listing> savedMap = new HashMap<>();
    private Set<String> favoriteIds = new HashSet<>();
    private List<Models.Inquiry> receivedInquiries = new ArrayList<>();
    private List<Models.Inquiry> sentInquiries = new ArrayList<>();

    // Shell views
    private Button accountBtn;
    private FrameLayout splashOverlay;
    private SwipeRefreshLayout swipeRefresh;
    private ScrollView contentScroll;
    private LinearLayout contentContainer;
    private LinearLayout exploreHeaderBox;
    private EditText searchInput;
    private TextView searchClearBtn;
    private TextView districtChip;
    private TextView sortBtn;
    private TextView resultMeta;
    private LinearLayout activeFiltersRow;
    private LinearLayout categoryRow;
    private LinearLayout feedHost;

    // Bottom nav views
    private final Map<String, ImageView> navIcons = new HashMap<>();
    private final Map<String, TextView> navLabels = new HashMap<>();
    private TextView savedBadge;
    private TextView inboxBadge;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mainHandler = new Handler(Looper.getMainLooper());
        authManager = new AuthManager(this);
        api = new MarketplaceApi(this, authManager);

        Window w = getWindow();
        w.setStatusBarColor(getColor(R.color.brand_green));
        w.setNavigationBarColor(Color.WHITE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.brand_green));
        root.setFocusableInTouchMode(true);
        UiKit.applySafeArea(root);

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(getColor(R.color.bg_ivory));
        root.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        shell.addView(buildTopBar());

        swipeRefresh = new SwipeRefreshLayout(this);
        swipeRefresh.setColorSchemeColors(getColor(R.color.brand_green), getColor(R.color.brand_saffron));
        swipeRefresh.setOnRefreshListener(this::refreshAll);

        contentScroll = new ScrollView(this);
        contentScroll.setBackgroundColor(getColor(R.color.bg_ivory));
        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(0, 0, 0, UiKit.dp(this, 24));
        contentScroll.addView(contentContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        swipeRefresh.addView(contentScroll);
        shell.addView(swipeRefresh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        shell.addView(buildBottomNav());

        // Splash overlay
        splashOverlay = buildSplashView();
        root.addView(splashOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        configureSystemBars(w, root);
        configureBackNavigation();

        exploreHeaderBox = buildExploreHeader();
        feedHost = new LinearLayout(this);
        feedHost.setOrientation(LinearLayout.VERTICAL);
        feedHost.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 16));

        splashTimeoutRunnable = this::hideSplash;
        mainHandler.postDelayed(splashTimeoutRunnable, SPLASH_TIMEOUT_MS);

        updateAccountButton();
        updateBottomNavStyles();
        renderActiveTab();
        fetchPublicListings(false);
        if (authManager.isSignedIn()) {
            refreshUserData();
        }
        handleDeepLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDeepLink(intent);
    }

    private void handleDeepLink(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;
        Uri data = intent.getData();
        if (data == null) return;
        if (!Constants.APP_HOST.equalsIgnoreCase(data.getHost())) return;
        String listingId = data.getQueryParameter("listing");
        if (listingId != null && !listingId.trim().isEmpty()) {
            Intent detail = new Intent(this, ListingDetailActivity.class);
            detail.putExtra(ListingDetailActivity.EXTRA_LISTING_ID, listingId.trim());
            detail.putExtra(ListingDetailActivity.EXTRA_IS_SAVED, favoriteIds.contains(listingId.trim()));
            startActivityForResult(detail, RC_DETAIL);
        }
    }

    private void configureSystemBars(Window w, View root) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void configureBackNavigation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = this::handleBackAction;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backInvokedCallback);
        }
    }

    private void handleBackAction() {
        if (!TAB_EXPLORE.equals(activeTab)) {
            switchTab(TAB_EXPLORE);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs <= BACK_EXIT_INTERVAL_MS) {
            finish();
        } else {
            lastBackPressMs = now;
            Toast.makeText(this, R.string.exit_hint, Toast.LENGTH_SHORT).show();
        }
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.brand_green));
        bar.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 10));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        logo.setBackground(UiKit.circle(Color.WHITE));
        logo.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 2), UiKit.dp(this, 2), UiKit.dp(this, 2));
        logo.setOnClickListener(v -> {
            resetFilters();
            switchTab(TAB_EXPLORE);
        });
        bar.addView(logo, new LinearLayout.LayoutParams(UiKit.dp(this, 38), UiKit.dp(this, 38)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = UiKit.dp(this, 10);
        TextView name = new TextView(this);
        name.setText("PANUN QLX");
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(name);
        TextView sub = new TextView(this);
        sub.setText("Jammu & Kashmir Marketplace");
        sub.setTextColor(Color.argb(205, 255, 255, 255));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        titles.addView(sub);
        bar.addView(titles, tLp);

        accountBtn = UiKit.pillButton(this, "Sign in", Color.argb(46, 255, 255, 255), Color.WHITE, 18);
        accountBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        accountBtn.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6));
        accountBtn.setMaxLines(1);
        accountBtn.setEllipsize(TextUtils.TruncateAt.END);
        accountBtn.setOnClickListener(v -> showAccountDialog());
        bar.addView(accountBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 34)));

        return bar;
    }

    private LinearLayout buildExploreHeader() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Search box on emerald extension band
        LinearLayout searchBand = new LinearLayout(this);
        searchBand.setOrientation(LinearLayout.VERTICAL);
        searchBand.setBackgroundColor(getColor(R.color.brand_green));
        searchBand.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 2), UiKit.dp(this, 12), UiKit.dp(this, 12));

        LinearLayout searchShell = new LinearLayout(this);
        searchShell.setOrientation(LinearLayout.HORIZONTAL);
        searchShell.setGravity(Gravity.CENTER_VERTICAL);
        searchShell.setBackground(UiKit.roundRect(Color.WHITE, 12, this));
        searchShell.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 4));

        districtChip = new TextView(this);
        districtChip.setText(selectedDistrict + " ▾");
        districtChip.setTextColor(getColor(R.color.brand_green));
        districtChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        districtChip.setTypeface(Typeface.DEFAULT_BOLD);
        districtChip.setMaxLines(1);
        districtChip.setEllipsize(TextUtils.TruncateAt.END);
        districtChip.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
        districtChip.setOnClickListener(v -> showDistrictPicker());
        searchShell.addView(districtChip);

        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.border));
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(UiKit.dp(this, 1), UiKit.dp(this, 22));
        dvLp.rightMargin = UiKit.dp(this, 6);
        searchShell.addView(divider, dvLp);

        searchInput = new EditText(this);
        searchInput.setHint("Cars, Pashmina, mobiles...");
        searchInput.setHintTextColor(getColor(R.color.ink_subtle));
        searchInput.setTextColor(getColor(R.color.ink_dark));
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 6), UiKit.dp(this, 4), UiKit.dp(this, 6));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchClearBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                if (searchDebounceRunnable != null) mainHandler.removeCallbacks(searchDebounceRunnable);
                searchDebounceRunnable = () -> {
                    String q = s.toString().trim();
                    if (!q.equals(searchQuery)) {
                        searchQuery = q;
                        fetchPublicListings(false);
                    }
                };
                mainHandler.postDelayed(searchDebounceRunnable, 340L);
            }
        });
        searchShell.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        searchClearBtn = new TextView(this);
        searchClearBtn.setText("×");
        searchClearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        searchClearBtn.setTextColor(getColor(R.color.ink_muted));
        searchClearBtn.setGravity(Gravity.CENTER);
        searchClearBtn.setVisibility(View.GONE);
        searchClearBtn.setOnClickListener(v -> {
            if (searchDebounceRunnable != null) mainHandler.removeCallbacks(searchDebounceRunnable);
            searchInput.setText("");
            searchQuery = "";
            fetchPublicListings(false);
        });
        searchShell.addView(searchClearBtn, new LinearLayout.LayoutParams(UiKit.dp(this, 30), UiKit.dp(this, 30)));

        ImageView searchIcon = new ImageView(this);
        searchIcon.setImageDrawable(UiKit.navIcon("search", Color.WHITE, false));
        searchIcon.setBackground(UiKit.roundRect(getColor(R.color.brand_green), 9, this));
        searchIcon.setPadding(UiKit.dp(this, 7), UiKit.dp(this, 7), UiKit.dp(this, 7), UiKit.dp(this, 7));
        searchIcon.setOnClickListener(v -> {
            searchQuery = searchInput.getText().toString().trim();
            fetchPublicListings(false);
        });
        searchShell.addView(searchIcon, new LinearLayout.LayoutParams(UiKit.dp(this, 34), UiKit.dp(this, 34)));
        searchBand.addView(searchShell);
        wrap.addView(searchBand);

        // Compact Dal Lake hero banner
        FrameLayout hero = new FrameLayout(this);
        ImageView heroBg = new ImageView(this);
        heroBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.get(this).load("/images/hero-valley.jpg", heroBg);
        hero.addView(heroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        scrim.setBackgroundColor(Color.argb(155, 9, 44, 36));
        hero.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout heroCopy = new LinearLayout(this);
        heroCopy.setOrientation(LinearLayout.VERTICAL);
        heroCopy.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 18));
        TextView hTitle = new TextView(this);
        hTitle.setText("Buy & sell across Jammu & Kashmir");
        hTitle.setTextColor(Color.WHITE);
        hTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        hTitle.setTypeface(Typeface.DEFAULT_BOLD);
        heroCopy.addView(hTitle);
        TextView hSub = new TextView(this);
        hSub.setText("All 20 districts · Cars, Pashmina, Saffron, Mobiles & Homes");
        hSub.setTextColor(Color.argb(230, 255, 255, 255));
        hSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.topMargin = UiKit.dp(this, 4);
        heroCopy.addView(hSub, hsLp);

        LinearLayout hBtns = new LinearLayout(this);
        hBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hbLp.topMargin = UiKit.dp(this, 12);
        Button postCta = UiKit.pillButton(this, "Post Ad", Color.WHITE, getColor(R.color.brand_green), 9);
        postCta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        postCta.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6));
        postCta.setOnClickListener(v -> openPostListing());
        hBtns.addView(postCta, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36)));
        Button myAdsCta = UiKit.pillButton(this, "My Ads", Color.argb(55, 255, 255, 255), Color.WHITE, 9);
        myAdsCta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        myAdsCta.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6));
        myAdsCta.setOnClickListener(v -> switchTab(TAB_MY_ADS));
        LinearLayout.LayoutParams maLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36));
        maLp.leftMargin = UiKit.dp(this, 7);
        hBtns.addView(myAdsCta, maLp);
        Button waShareCta = UiKit.pillButton(this, "Share App", Color.parseColor("#128C7E"), Color.WHITE, 9);
        waShareCta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        waShareCta.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6));
        waShareCta.setOnClickListener(v -> ShareHelper.shareAppOnWhatsApp(this));
        LinearLayout.LayoutParams waLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36));
        waLp.leftMargin = UiKit.dp(this, 7);
        hBtns.addView(waShareCta, waLp);
        heroCopy.addView(hBtns, hbLp);
        hero.addView(heroCopy);
        wrap.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Category chip strip
        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catScroll.setBackgroundColor(Color.WHITE);
        categoryRow = new LinearLayout(this);
        categoryRow.setOrientation(LinearLayout.HORIZONTAL);
        categoryRow.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        catScroll.addView(categoryRow);
        wrap.addView(catScroll);
        renderCategories();

        View catDiv = new View(this);
        catDiv.setBackgroundColor(getColor(R.color.border));
        wrap.addView(catDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));

        // Result count + Sort row
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        metaRow.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 4));
        resultMeta = new TextView(this);
        resultMeta.setText("Loading listings...");
        resultMeta.setTextColor(getColor(R.color.ink_muted));
        resultMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        metaRow.addView(resultMeta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sortBtn = new TextView(this);
        sortBtn.setText("Sort: Newest ▾");
        sortBtn.setTextColor(getColor(R.color.ink_dark));
        sortBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sortBtn.setTypeface(Typeface.DEFAULT_BOLD);
        sortBtn.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 8, this));
        sortBtn.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 5), UiKit.dp(this, 10), UiKit.dp(this, 5));
        sortBtn.setOnClickListener(v -> showSortPicker());
        metaRow.addView(sortBtn);
        wrap.addView(metaRow);

        // Active filter pills row
        HorizontalScrollView pillsScroll = new HorizontalScrollView(this);
        pillsScroll.setHorizontalScrollBarEnabled(false);
        activeFiltersRow = new LinearLayout(this);
        activeFiltersRow.setOrientation(LinearLayout.HORIZONTAL);
        activeFiltersRow.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 4), UiKit.dp(this, 12), UiKit.dp(this, 2));
        pillsScroll.addView(activeFiltersRow);
        wrap.addView(pillsScroll);

        return wrap;
    }

    private View buildBottomNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.WHITE);
        bar.setElevation(UiKit.dp(this, 8));
        bar.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 6), UiKit.dp(this, 4), UiKit.dp(this, 6));

        bar.addView(navItem(TAB_EXPLORE, "explore", "Explore", false), tabParams());
        bar.addView(navItem(TAB_SAVED, "heart", "Saved", true), tabParams());

        // Center Saffron + Sell button
        FrameLayout sellSlot = new FrameLayout(this);
        LinearLayout sellPill = new LinearLayout(this);
        sellPill.setOrientation(LinearLayout.HORIZONTAL);
        sellPill.setGravity(Gravity.CENTER);
        sellPill.setBackground(UiKit.roundRect(getColor(R.color.brand_saffron), 20, this));
        sellPill.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));
        ImageView pIcon = new ImageView(this);
        pIcon.setImageDrawable(UiKit.navIcon("plus", Color.WHITE, false));
        sellPill.addView(pIcon, new LinearLayout.LayoutParams(UiKit.dp(this, 16), UiKit.dp(this, 16)));
        TextView pLbl = new TextView(this);
        pLbl.setText("Sell");
        pLbl.setTextColor(Color.WHITE);
        pLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        pLbl.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plLp.leftMargin = UiKit.dp(this, 3);
        sellPill.addView(pLbl, plLp);
        sellPill.setOnClickListener(v -> openPostListing());
        sellSlot.addView(sellPill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        bar.addView(sellSlot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

        bar.addView(navItem(TAB_MY_ADS, "ads", "My Ads", false), tabParams());
        bar.addView(navItem(TAB_INBOX, "inbox", "Inbox", true), tabParams());

        LinearLayout wrapped = new LinearLayout(this);
        wrapped.setOrientation(LinearLayout.VERTICAL);
        View topLine = new View(this);
        topLine.setBackgroundColor(getColor(R.color.border));
        wrapped.addView(topLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1)));
        wrapped.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 58)));
        return wrapped;
    }

    private LinearLayout.LayoutParams tabParams() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    }

    private View navItem(String tabKey, String iconKind, String label, boolean withBadge) {
        FrameLayout frame = new FrameLayout(this);
        frame.setOnClickListener(v -> switchTab(tabKey));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);

        ImageView iv = new ImageView(this);
        iv.setTag(iconKind);
        col.addView(iv, new LinearLayout.LayoutParams(UiKit.dp(this, 22), UiKit.dp(this, 22)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = UiKit.dp(this, 2);
        col.addView(tv, tvLp);
        frame.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (withBadge) {
            TextView badge = new TextView(this);
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.circle(getColor(R.color.brand_saffron)));
            badge.setVisibility(View.GONE);
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    UiKit.dp(this, 16), UiKit.dp(this, 16), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            bLp.topMargin = UiKit.dp(this, 4);
            bLp.leftMargin = UiKit.dp(this, 14);
            frame.addView(badge, bLp);
            if (TAB_SAVED.equals(tabKey)) savedBadge = badge;
            if (TAB_INBOX.equals(tabKey)) inboxBadge = badge;
        }

        navIcons.put(tabKey, iv);
        navLabels.put(tabKey, tv);
        return frame;
    }

    private void updateBottomNavStyles() {
        for (String key : new String[]{TAB_EXPLORE, TAB_SAVED, TAB_MY_ADS, TAB_INBOX}) {
            boolean active = key.equals(activeTab);
            int color = active ? getColor(R.color.brand_green) : getColor(R.color.ink_subtle);
            ImageView iv = navIcons.get(key);
            if (iv != null) {
                iv.setImageDrawable(UiKit.navIcon(String.valueOf(iv.getTag()), color, active));
            }
            TextView tv = navLabels.get(key);
            if (tv != null) tv.setTextColor(color);
        }
        if (savedBadge != null) {
            int n = favoriteIds.size();
            savedBadge.setText(n > 9 ? "9+" : String.valueOf(n));
            savedBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        }
        if (inboxBadge != null) {
            int open = 0;
            for (Models.Inquiry q : receivedInquiries) {
                if ("open".equals(q.status)) open++;
            }
            inboxBadge.setText(open > 9 ? "9+" : String.valueOf(open));
            inboxBadge.setVisibility(open > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void updateAccountButton() {
        Models.AuthUser u = authManager.getCurrentUser();
        if (u != null) {
            accountBtn.setText(u.firstName());
        } else {
            accountBtn.setText("Sign in");
        }
    }

    private void switchTab(String tab) {
        activeTab = tab;
        updateBottomNavStyles();
        contentScroll.scrollTo(0, 0);
        renderActiveTab();
        if (TAB_MY_ADS.equals(tab) || TAB_SAVED.equals(tab) || TAB_INBOX.equals(tab)) {
            if (authManager.isSignedIn()) refreshUserData();
        }
    }

    private void renderCategories() {
        categoryRow.removeAllViews();
        for (String cat : Constants.CATEGORIES) {
            boolean active = cat.equals(selectedCategory);
            TextView chip = new TextView(this);
            chip.setText(cat);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setTextColor(active ? Color.WHITE : getColor(R.color.ink_muted));
            chip.setBackground(active
                    ? UiKit.roundRect(getColor(R.color.brand_green), 18, this)
                    : UiKit.roundRectBorder(getColor(R.color.bg_ivory), getColor(R.color.border), 1f, 18, this));
            chip.setPadding(UiKit.dp(this, 13), UiKit.dp(this, 6), UiKit.dp(this, 13), UiKit.dp(this, 6));
            chip.setOnClickListener(v -> {
                selectedCategory = cat;
                renderCategories();
                fetchPublicListings(false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiKit.dp(this, 7);
            categoryRow.addView(chip, lp);
        }
    }

    private void renderFilterPills() {
        activeFiltersRow.removeAllViews();
        boolean any = false;
        if (!searchQuery.isEmpty()) {
            any = true;
            addFilterPill("“" + searchQuery + "” ×", () -> {
                searchInput.setText("");
                searchQuery = "";
                fetchPublicListings(false);
            });
        }
        if (!"All".equals(selectedCategory)) {
            any = true;
            addFilterPill(selectedCategory + " ×", () -> {
                selectedCategory = "All";
                renderCategories();
                fetchPublicListings(false);
            });
        }
        if (!"All J&K".equals(selectedDistrict)) {
            any = true;
            addFilterPill(selectedDistrict + " ×", () -> {
                selectedDistrict = "All J&K";
                districtChip.setText(selectedDistrict + " ▾");
                fetchPublicListings(false);
            });
        }
        if (any) {
            TextView clearAll = new TextView(this);
            clearAll.setText("Clear all");
            clearAll.setTextColor(getColor(R.color.ink_muted));
            clearAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            clearAll.setTypeface(Typeface.DEFAULT_BOLD);
            clearAll.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 5), UiKit.dp(this, 8), UiKit.dp(this, 5));
            clearAll.setOnClickListener(v -> resetFilters());
            activeFiltersRow.addView(clearAll);
        }
    }

    private void addFilterPill(String label, Runnable onRemove) {
        TextView pill = new TextView(this);
        pill.setText(label);
        pill.setTextColor(getColor(R.color.brand_green));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setBackground(UiKit.roundRect(getColor(R.color.brand_tint), 14, this));
        pill.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 5), UiKit.dp(this, 10), UiKit.dp(this, 5));
        pill.setOnClickListener(v -> onRemove.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(this, 6);
        activeFiltersRow.addView(pill, lp);
    }

    private void renderActiveTab() {
        contentContainer.removeAllViews();
        feedHost.removeAllViews();

        if (TAB_EXPLORE.equals(activeTab)) {
            contentContainer.addView(exploreHeaderBox);
            renderFilterPills();
            resultMeta.setText(publicListings.size()
                    + (publicListings.size() == 1 ? " ad in " : " ads in ") + selectedDistrict);
            if (publicListings.isEmpty()) {
                feedHost.addView(emptyCard("No matching ads found",
                        "Try clearing your search or exploring all 20 Jammu & Kashmir districts.",
                        "Show all listings", this::resetFilters));
            } else {
                addListingGrid(feedHost, publicListings, false);
            }
            contentContainer.addView(feedHost);
        } else if (TAB_SAVED.equals(activeTab)) {
            feedHost.addView(sectionHeading("Saved Items (" + favoriteIds.size() + ")"));
            if (!authManager.isSignedIn()) {
                feedHost.addView(signInPromptCard("Sign in to view saved items",
                        "Keep your favorite J&K deals synced right inside the app."));
            } else {
                List<Models.Listing> saved = new ArrayList<>();
                List<String> stale = new ArrayList<>();
                Map<String, Models.Listing> known = knownListingsMap();
                for (String id : favoriteIds) {
                    if (known.containsKey(id)) saved.add(known.get(id));
                    else stale.add(id);
                }
                if (saved.isEmpty() && !stale.isEmpty()) {
                    feedHost.addView(emptyCard("Saved listings unavailable",
                            stale.size() + " saved item(s) were removed by their seller.",
                            "Clean up saved", () -> cleanStaleFavorites(stale)));
                } else if (saved.isEmpty()) {
                    feedHost.addView(emptyCard("No saved items yet",
                            "Tap the heart on any ad to bookmark it here.",
                            "Browse Listings", () -> switchTab(TAB_EXPLORE)));
                } else {
                    addListingGrid(feedHost, saved, false);
                }
            }
            contentContainer.addView(feedHost);
        } else if (TAB_MY_ADS.equals(activeTab)) {
            feedHost.addView(sectionHeading("My Ads (" + myListings.size() + ")"));
            if (!authManager.isSignedIn()) {
                feedHost.addView(signInPromptCard("Sign in to manage your ads",
                        "Post new ads, edit prices, mark items as sold, or delete anytime."));
            } else if (myListings.isEmpty()) {
                feedHost.addView(emptyCard("You haven't posted any ads yet",
                        "Reach buyers across Srinagar, Jammu, and all 20 J&K districts.",
                        "Post Your First Ad", this::openPostListing));
            } else {
                addListingGrid(feedHost, myListings, true);
            }
            contentContainer.addView(feedHost);
        } else if (TAB_INBOX.equals(activeTab)) {
            feedHost.addView(sectionHeading("Offers & Messages"));
            if (!authManager.isSignedIn()) {
                feedHost.addView(signInPromptCard("Sign in to view your inbox",
                        "Send offers and reply directly to buyers and sellers inside Panun QLX."));
            } else {
                renderInbox(feedHost);
            }
            contentContainer.addView(feedHost);
        }
    }

    private void addListingGrid(LinearLayout host, List<Models.Listing> items, boolean ownerControls) {
        int gap = UiKit.dp(this, 10);
        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = gap;

            View left = buildListingCard(items.get(i), ownerControls);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lLp.rightMargin = gap / 2;
            row.addView(left, lLp);

            if (i + 1 < items.size()) {
                View right = buildListingCard(items.get(i + 1), ownerControls);
                LinearLayout.LayoutParams rrLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                rrLp.leftMargin = gap / 2;
                row.addView(right, rrLp);
            } else {
                View spacer = new View(this);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, 1, 1f);
                sLp.leftMargin = gap / 2;
                row.addView(spacer, sLp);
            }
            host.addView(row, rLp);
        }
    }

    private View buildListingCard(Models.Listing item, boolean ownerControls) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        card.setClipToOutline(true);
        card.setOnClickListener(v -> openDetail(item));

        // Image container
        FrameLayout media = new FrameLayout(this);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.get(this).load(item.imageUrl, img);
        media.addView(img, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 132)));

        if (item.isSold()) {
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            bLp.setMargins(UiKit.dp(this, 7), UiKit.dp(this, 7), 0, 0);
            media.addView(UiKit.badge(this, "SOLD", getColor(R.color.ink_dark), Color.WHITE), bLp);
        } else if (item.isFeatured) {
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            bLp.setMargins(UiKit.dp(this, 7), UiKit.dp(this, 7), 0, 0);
            media.addView(UiKit.badge(this, "FEATURED", getColor(R.color.brand_saffron), Color.WHITE), bLp);
        } else if (item.price <= 0) {
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            bLp.setMargins(UiKit.dp(this, 7), UiKit.dp(this, 7), 0, 0);
            media.addView(UiKit.badge(this, "FREE", getColor(R.color.brand_green), Color.WHITE), bLp);
        }

        boolean isSaved = favoriteIds.contains(item.id);
        ImageView heart = new ImageView(this);
        heart.setImageDrawable(UiKit.navIcon("heart",
                isSaved ? getColor(R.color.danger) : getColor(R.color.ink_muted), isSaved));
        heart.setBackground(UiKit.circle(Color.argb(235, 255, 255, 255)));
        heart.setPadding(UiKit.dp(this, 7), UiKit.dp(this, 7), UiKit.dp(this, 7), UiKit.dp(this, 7));
        heart.setOnClickListener(v -> runWithAuth(() -> toggleFavorite(item)));
        FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(
                UiKit.dp(this, 30), UiKit.dp(this, 30), Gravity.TOP | Gravity.END);
        hLp.setMargins(0, UiKit.dp(this, 7), UiKit.dp(this, 7), 0);
        media.addView(heart, hLp);
        card.addView(media);

        // Text body
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 9), UiKit.dp(this, 10), UiKit.dp(this, 10));

        LinearLayout priceRow = new LinearLayout(this);
        priceRow.setOrientation(LinearLayout.HORIZONTAL);
        priceRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView priceTv = new TextView(this);
        priceTv.setText(Constants.formatPrice(item.price));
        priceTv.setTextColor(getColor(R.color.ink_dark));
        priceTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        priceTv.setTypeface(Typeface.DEFAULT_BOLD);
        priceRow.addView(priceTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (item.negotiable && item.price > 0) {
            priceRow.addView(UiKit.badge(this, "Neg", getColor(R.color.brand_tint), getColor(R.color.brand_green)));
        }
        body.addView(priceRow);

        TextView titleTv = new TextView(this);
        titleTv.setText(item.title);
        titleTv.setTextColor(getColor(R.color.ink_dark));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleTv.setMaxLines(2);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = UiKit.dp(this, 3);
        body.addView(titleTv, tLp);

        TextView locTv = new TextView(this);
        locTv.setText(item.locationLabel() + " · " + Constants.formatRelativeDate(item.createdAt));
        locTv.setTextColor(getColor(R.color.ink_subtle));
        locTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        locTv.setMaxLines(1);
        locTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.topMargin = UiKit.dp(this, 6);
        body.addView(locTv, lLp);
        card.addView(body);

        if (ownerControls) {
            LinearLayout acts = new LinearLayout(this);
            acts.setOrientation(LinearLayout.VERTICAL);
            acts.setBackgroundColor(getColor(R.color.surface_soft));
            acts.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 6), UiKit.dp(this, 8), UiKit.dp(this, 8));

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            Button editBtn = UiKit.outlineButton(this, "Edit", getColor(R.color.border_strong), getColor(R.color.ink_dark), 7);
            editBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            editBtn.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
            editBtn.setOnClickListener(v -> openEditListing(item));
            LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 32), 1f);
            eLp.rightMargin = UiKit.dp(this, 4);
            topRow.addView(editBtn, eLp);

            Button soldBtn = UiKit.outlineButton(this, item.isSold() ? "Relist" : "Sold",
                    getColor(R.color.border_strong), getColor(R.color.brand_green), 7);
            soldBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            soldBtn.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
            soldBtn.setOnClickListener(v -> toggleSold(item));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, UiKit.dp(this, 32), 1f);
            sLp.leftMargin = UiKit.dp(this, 4);
            topRow.addView(soldBtn, sLp);
            acts.addView(topRow);

            if (!item.isSold() && !item.isFeatured) {
                Button boostBtn = UiKit.pillButton(this, "★ Boost Ad (UPI)",
                        getColor(R.color.brand_saffron), Color.WHITE, 7);
                boostBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                boostBtn.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
                boostBtn.setOnClickListener(v -> openBoostListing(item));
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 32));
                bLp.topMargin = UiKit.dp(this, 5);
                acts.addView(boostBtn, bLp);
            }

            Button delBtn = UiKit.outlineButton(this, "Delete", getColor(R.color.danger), getColor(R.color.danger), 7);
            delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            delBtn.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
            delBtn.setOnClickListener(v -> confirmDelete(item));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 32));
            dLp.topMargin = UiKit.dp(this, 5);
            acts.addView(delBtn, dLp);
            card.addView(acts);
        }
        return card;
    }

    private void renderInbox(LinearLayout host) {
        // Segmented toggle
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(UiKit.roundRect(getColor(R.color.surface_soft), 10, this));
        seg.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 4), UiKit.dp(this, 4), UiKit.dp(this, 4));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.bottomMargin = UiKit.dp(this, 12);

        Button recBtn = UiKit.pillButton(this, "Received (" + receivedInquiries.size() + ")",
                inboxShowingReceived ? getColor(R.color.brand_green) : Color.TRANSPARENT,
                inboxShowingReceived ? Color.WHITE : getColor(R.color.ink_muted), 8);
        recBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        recBtn.setOnClickListener(v -> {
            inboxShowingReceived = true;
            renderActiveTab();
        });
        seg.addView(recBtn, new LinearLayout.LayoutParams(0, UiKit.dp(this, 38), 1f));

        Button sentBtn = UiKit.pillButton(this, "Sent (" + sentInquiries.size() + ")",
                !inboxShowingReceived ? getColor(R.color.brand_green) : Color.TRANSPARENT,
                !inboxShowingReceived ? Color.WHITE : getColor(R.color.ink_muted), 8);
        sentBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sentBtn.setOnClickListener(v -> {
            inboxShowingReceived = false;
            renderActiveTab();
        });
        seg.addView(sentBtn, new LinearLayout.LayoutParams(0, UiKit.dp(this, 38), 1f));
        host.addView(seg, segLp);

        List<Models.Inquiry> list = inboxShowingReceived ? receivedInquiries : sentInquiries;
        if (list.isEmpty()) {
            host.addView(emptyCard(
                    inboxShowingReceived ? "No buyer inquiries yet" : "No sent offers yet",
                    inboxShowingReceived
                            ? "When buyers send offers on your ads, they appear right here."
                            : "Open any listing to make an offer or message the seller.",
                    "Browse Listings", () -> switchTab(TAB_EXPLORE)));
            return;
        }

        for (Models.Inquiry q : list) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
            card.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = UiKit.dp(this, 10);

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = new TextView(this);
            t.setText(q.listingTitle);
            t.setTextColor(getColor(R.color.ink_dark));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            int stBg = "open".equals(q.status) ? getColor(R.color.saffron_tint)
                    : "replied".equals(q.status) ? getColor(R.color.brand_tint) : getColor(R.color.surface_soft);
            int stFg = "open".equals(q.status) ? getColor(R.color.brand_saffron)
                    : "replied".equals(q.status) ? getColor(R.color.brand_green) : getColor(R.color.ink_subtle);
            head.addView(UiKit.badge(this, q.status.toUpperCase(), stBg, stFg));
            card.addView(head);

            String meta = (inboxShowingReceived ? "From " + q.buyerName : "To " + q.sellerName)
                    + (q.offerPrice > 0 ? " · Offer: " + Constants.formatPrice(q.offerPrice) : "")
                    + " · " + Constants.formatRelativeDate(q.createdAt);
            TextView mTv = new TextView(this);
            mTv.setText(meta);
            mTv.setTextColor(getColor(R.color.ink_subtle));
            mTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = UiKit.dp(this, 3);
            card.addView(mTv, mLp);

            TextView msgTv = new TextView(this);
            msgTv.setText(q.message);
            msgTv.setTextColor(getColor(R.color.ink_dark));
            msgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            msLp.topMargin = UiKit.dp(this, 6);
            card.addView(msgTv, msLp);

            if (q.sellerReply != null && !q.sellerReply.isEmpty()) {
                TextView rep = new TextView(this);
                rep.setText((inboxShowingReceived ? "Your reply: " : "Seller reply: ") + q.sellerReply);
                rep.setTextColor(getColor(R.color.ink_dark));
                rep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                rep.setBackground(UiKit.roundRect(getColor(R.color.brand_tint), 8, this));
                rep.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 7), UiKit.dp(this, 10), UiKit.dp(this, 7));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.topMargin = UiKit.dp(this, 8);
                card.addView(rep, rLp);
            }

            if (inboxShowingReceived && !q.isClosed()) {
                LinearLayout repRow = new LinearLayout(this);
                repRow.setOrientation(LinearLayout.HORIZONTAL);
                repRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rrLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rrLp.topMargin = UiKit.dp(this, 10);

                EditText repInput = new EditText(this);
                repInput.setHint(q.sellerReply.isEmpty() ? "Reply to buyer..." : "Update reply...");
                repInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                repInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
                repInput.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 8, this));
                repInput.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 7), UiKit.dp(this, 10), UiKit.dp(this, 7));
                LinearLayout.LayoutParams riLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                riLp.rightMargin = UiKit.dp(this, 8);
                repRow.addView(repInput, riLp);

                Button sendRep = UiKit.pillButton(this, "Send", getColor(R.color.brand_green), Color.WHITE, 8);
                sendRep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                sendRep.setOnClickListener(v -> {
                    String text = repInput.getText().toString().trim();
                    if (text.isEmpty()) return;
                    sendRep.setEnabled(false);
                    api.replyInquiry(q.id, text, new MarketplaceApi.Callback<Void>() {
                        @Override
                        public void onSuccess(Void unused) {
                            Toast.makeText(MainActivity.this, "Reply sent!", Toast.LENGTH_SHORT).show();
                            refreshUserData();
                        }

                        @Override
                        public void onError(String message) {
                            sendRep.setEnabled(true);
                            Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                    });
                });
                repRow.addView(sendRep, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36)));
                card.addView(repRow, rrLp);

                TextView closeLink = new TextView(this);
                closeLink.setText("Close inquiry");
                closeLink.setTextColor(getColor(R.color.danger));
                closeLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                closeLink.setTypeface(Typeface.DEFAULT_BOLD);
                closeLink.setGravity(Gravity.END);
                closeLink.setPadding(0, UiKit.dp(this, 8), UiKit.dp(this, 2), 0);
                closeLink.setOnClickListener(v -> api.closeInquiry(q.id, new MarketplaceApi.Callback<Void>() {
                    @Override
                    public void onSuccess(Void unused) {
                        Toast.makeText(MainActivity.this, "Inquiry closed.", Toast.LENGTH_SHORT).show();
                        refreshUserData();
                    }

                    @Override
                    public void onError(String message) {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                }));
                card.addView(closeLink);
            } else if (inboxShowingReceived && q.isClosed()) {
                TextView closedNote = new TextView(this);
                closedNote.setText("This inquiry is closed.");
                closedNote.setTextColor(getColor(R.color.ink_subtle));
                closedNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cnLp.topMargin = UiKit.dp(this, 6);
                card.addView(closedNote, cnLp);
            }

            host.addView(card, cLp);
        }
    }

    // --- Dialogs & Pickers ---

    private void showDistrictPicker() {
        int checked = 0;
        for (int i = 0; i < Constants.FILTER_DISTRICTS.length; i++) {
            if (Constants.FILTER_DISTRICTS[i].equals(selectedDistrict)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Select District (All 20 J&K)")
                .setSingleChoiceItems(Constants.FILTER_DISTRICTS, checked, (dialog, which) -> {
                    selectedDistrict = Constants.FILTER_DISTRICTS[which];
                    districtChip.setText(selectedDistrict + " ▾");
                    dialog.dismiss();
                    fetchPublicListings(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSortPicker() {
        int checked = 0;
        for (int i = 0; i < Constants.SORT_VALUES.length; i++) {
            if (Constants.SORT_VALUES[i].equals(selectedSort)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Sort Listings")
                .setSingleChoiceItems(Constants.SORT_LABELS, checked, (dialog, which) -> {
                    selectedSort = Constants.SORT_VALUES[which];
                    sortBtn.setText("Sort: " + Constants.SORT_LABELS[which].replace("Price: ", "") + " ▾");
                    dialog.dismiss();
                    fetchPublicListings(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAccountDialog() {
        Models.AuthUser u = authManager.getCurrentUser();
        if (u == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Welcome to PANUN QLX")
                    .setMessage("Sign in with Google right inside the app to post ads, save favorites, and message buyers & sellers — no browser needed.")
                    .setPositiveButton("Sign in with Google", (d, w) -> launchGoogleSignIn(null))
                    .setNeutralButton("Share App (WhatsApp)", (d, w) -> ShareHelper.shareAppOnWhatsApp(this))
                    .setNegativeButton("Safety Tips", (d, w) -> showSafetyDialog())
                    .show();
        } else {
            AlertDialog.Builder builder = new AlertDialog.Builder(this)
                    .setTitle(u.displayName)
                    .setMessage(u.email + "\n\nSigned in natively with Google & Firebase Auth.")
                    .setNegativeButton("Sign Out", (d, w) -> authManager.signOut(() -> runOnUiThread(() -> {
                        myListings.clear();
                        favoriteIds.clear();
                        savedMap.clear();
                        receivedInquiries.clear();
                        sentInquiries.clear();
                        updateAccountButton();
                        updateBottomNavStyles();
                        renderActiveTab();
                        Toast.makeText(this, "Signed out.", Toast.LENGTH_SHORT).show();
                    })));
            if (u.isAdmin()) {
                builder.setPositiveButton("Boost Requests", (d, w) -> showAdminBoostDialog());
                builder.setNeutralButton("Share App (WhatsApp)", (d, w) -> ShareHelper.shareAppOnWhatsApp(this));
            } else {
                builder.setPositiveButton("Share App (WhatsApp)", (d, w) -> ShareHelper.shareAppOnWhatsApp(this));
                builder.setNeutralButton("Safety Tips", (d, w) -> showSafetyDialog());
            }
            builder.show();
        }
    }

    private void openBoostListing(Models.Listing item) {
        try {
            Intent i = new Intent(this, BoostAdActivity.class);
            i.putExtra(BoostAdActivity.EXTRA_LISTING_JSON, item.toApiJson().toString());
            startActivityForResult(i, RC_DETAIL);
        } catch (Exception ignored) {}
    }

    private void showAdminBoostDialog() {
        Toast.makeText(this, "Loading boost requests...", Toast.LENGTH_SHORT).show();
        api.fetchAllBoostRequestsAdmin(new MarketplaceApi.Callback<List<Models.BoostRequest>>() {
            @Override
            public void onSuccess(List<Models.BoostRequest> requests) {
                ScrollView sv = new ScrollView(MainActivity.this);
                LinearLayout list = new LinearLayout(MainActivity.this);
                list.setOrientation(LinearLayout.VERTICAL);
                list.setPadding(UiKit.dp(MainActivity.this, 16), UiKit.dp(MainActivity.this, 12),
                        UiKit.dp(MainActivity.this, 16), UiKit.dp(MainActivity.this, 8));

                if (requests.isEmpty()) {
                    TextView empty = new TextView(MainActivity.this);
                    empty.setText("No boost requests yet.\n\nSellers pay to " + Constants.OWNER_UPI_ID + " and submit their UTR here for your verification.");
                    empty.setTextColor(getColor(R.color.ink_muted));
                    empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    list.addView(empty);
                }

                final AlertDialog[] holder = new AlertDialog[1];
                for (Models.BoostRequest r : requests) {
                    LinearLayout card = new LinearLayout(MainActivity.this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 10, MainActivity.this));
                    card.setPadding(UiKit.dp(MainActivity.this, 12), UiKit.dp(MainActivity.this, 10),
                            UiKit.dp(MainActivity.this, 12), UiKit.dp(MainActivity.this, 10));
                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cLp.bottomMargin = UiKit.dp(MainActivity.this, 10);

                    LinearLayout head = new LinearLayout(MainActivity.this);
                    head.setOrientation(LinearLayout.HORIZONTAL);
                    head.setGravity(Gravity.CENTER_VERTICAL);
                    TextView t = new TextView(MainActivity.this);
                    t.setText(r.listingTitle);
                    t.setTextColor(getColor(R.color.ink_dark));
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    t.setTypeface(Typeface.DEFAULT_BOLD);
                    head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    int stBg = "approved".equals(r.status) ? getColor(R.color.brand_tint)
                            : "rejected".equals(r.status) ? getColor(R.color.danger_tint) : getColor(R.color.saffron_tint);
                    int stFg = "approved".equals(r.status) ? getColor(R.color.brand_green)
                            : "rejected".equals(r.status) ? getColor(R.color.danger) : getColor(R.color.brand_saffron);
                    head.addView(UiKit.badge(MainActivity.this, r.status.toUpperCase(), stBg, stFg));
                    card.addView(head);

                    TextView meta = new TextView(MainActivity.this);
                    meta.setText(r.ownerName + " · " + r.planLabel() + " · ₹" + r.amount + "\nUTR: " + r.utrNumber);
                    meta.setTextColor(getColor(R.color.ink_muted));
                    meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    mLp.topMargin = UiKit.dp(MainActivity.this, 4);
                    card.addView(meta, mLp);

                    if ("pending".equals(r.status)) {
                        LinearLayout btnRow = new LinearLayout(MainActivity.this);
                        btnRow.setOrientation(LinearLayout.HORIZONTAL);
                        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        brLp.topMargin = UiKit.dp(MainActivity.this, 8);

                        Button approveBtn = UiKit.pillButton(MainActivity.this, "Approve & Feature",
                                getColor(R.color.brand_green), Color.WHITE, 8);
                        approveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                        approveBtn.setOnClickListener(v -> {
                            approveBtn.setEnabled(false);
                            api.reviewBoostRequestAdmin(r.id, r.listingId, true, new MarketplaceApi.Callback<Void>() {
                                @Override
                                public void onSuccess(Void unused) {
                                    Toast.makeText(MainActivity.this, "Approved! Ad is now Featured.", Toast.LENGTH_SHORT).show();
                                    if (holder[0] != null) holder[0].dismiss();
                                    refreshAll();
                                }

                                @Override
                                public void onError(String message) {
                                    approveBtn.setEnabled(true);
                                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                                }
                            });
                        });
                        LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(0, UiKit.dp(MainActivity.this, 36), 1.4f);
                        apLp.rightMargin = UiKit.dp(MainActivity.this, 6);
                        btnRow.addView(approveBtn, apLp);

                        Button rejectBtn = UiKit.outlineButton(MainActivity.this, "Reject",
                                getColor(R.color.danger), getColor(R.color.danger), 8);
                        rejectBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                        rejectBtn.setOnClickListener(v -> {
                            rejectBtn.setEnabled(false);
                            api.reviewBoostRequestAdmin(r.id, r.listingId, false, new MarketplaceApi.Callback<Void>() {
                                @Override
                                public void onSuccess(Void unused) {
                                    Toast.makeText(MainActivity.this, "Request rejected.", Toast.LENGTH_SHORT).show();
                                    if (holder[0] != null) holder[0].dismiss();
                                }

                                @Override
                                public void onError(String message) {
                                    rejectBtn.setEnabled(true);
                                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                                }
                            });
                        });
                        btnRow.addView(rejectBtn, new LinearLayout.LayoutParams(0, UiKit.dp(MainActivity.this, 36), 1f));
                        card.addView(btnRow, brLp);
                    }
                    list.addView(card, cLp);
                }

                sv.addView(list);
                holder[0] = new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Boost Requests (Admin)")
                        .setView(sv)
                        .setPositiveButton("Close", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showSafetyDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Safe Buying & Selling Tips")
                .setMessage(
                        "• Meet in well-lit public places during daylight hours.\n\n"
                                + "• Inspect items & verify documents (RC, invoice, GI craft tag) before paying.\n\n"
                                + "• Never send advance deposits or scan unknown QR codes.\n\n"
                                + "• Keep offers and chats inside Panun QLX Inbox."
                )
                .setPositiveButton("Got it", null)
                .show();
    }

    private void confirmDelete(Models.Listing item) {
        new AlertDialog.Builder(this)
                .setTitle("Delete Listing?")
                .setMessage("Permanently delete \"" + item.title + "\"? This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> api.deleteListing(item.id, new MarketplaceApi.Callback<Void>() {
                    @Override
                    public void onSuccess(Void unused) {
                        Toast.makeText(MainActivity.this, "Listing deleted.", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }

                    @Override
                    public void onError(String message) {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                }))
                .setNegativeButton("Keep Listing", null)
                .show();
    }

    // --- Actions & Networking ---

    private void resetFilters() {
        selectedCategory = "All";
        selectedDistrict = "All J&K";
        searchQuery = "";
        if (searchInput != null) searchInput.setText("");
        if (districtChip != null) districtChip.setText("All J&K ▾");
        renderCategories();
        fetchPublicListings(false);
    }

    private void openDetail(Models.Listing item) {
        try {
            Intent i = new Intent(this, ListingDetailActivity.class);
            i.putExtra(ListingDetailActivity.EXTRA_LISTING_JSON, item.toApiJson().toString());
            i.putExtra(ListingDetailActivity.EXTRA_IS_SAVED, favoriteIds.contains(item.id));
            startActivityForResult(i, RC_DETAIL);
        } catch (Exception ignored) {}
    }

    private void openPostListing() {
        startActivityForResult(new Intent(this, PostListingActivity.class), RC_POST_LISTING);
    }

    private void openEditListing(Models.Listing item) {
        try {
            Intent i = new Intent(this, PostListingActivity.class);
            i.putExtra(PostListingActivity.EXTRA_EDIT_LISTING_JSON, item.toApiJson().toString());
            startActivityForResult(i, RC_POST_LISTING);
        } catch (Exception ignored) {}
    }

    private void toggleSold(Models.Listing item) {
        boolean nextSold = !item.isSold();
        api.setListingSold(item.id, nextSold, new MarketplaceApi.Callback<Void>() {
            @Override
            public void onSuccess(Void unused) {
                Toast.makeText(MainActivity.this,
                        nextSold ? "Listing marked as sold." : "Listing is live again!", Toast.LENGTH_SHORT).show();
                refreshAll();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void toggleFavorite(Models.Listing item) {
        boolean wasSaved = favoriteIds.contains(item.id);
        MarketplaceApi.Callback<Void> cb = new MarketplaceApi.Callback<Void>() {
            @Override
            public void onSuccess(Void unused) {
                if (wasSaved) {
                    favoriteIds.remove(item.id);
                    Toast.makeText(MainActivity.this, "Removed from saved.", Toast.LENGTH_SHORT).show();
                } else {
                    favoriteIds.add(item.id);
                    savedMap.put(item.id, item);
                    Toast.makeText(MainActivity.this, "Saved to favorites.", Toast.LENGTH_SHORT).show();
                }
                updateBottomNavStyles();
                renderActiveTab();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        };
        if (wasSaved) api.removeFavorite(item.id, cb);
        else api.addFavorite(item.id, cb);
    }

    private void cleanStaleFavorites(List<String> stale) {
        for (String id : stale) {
            api.removeFavorite(id, new MarketplaceApi.Callback<Void>() {
                @Override
                public void onSuccess(Void unused) {
                    favoriteIds.remove(id);
                    updateBottomNavStyles();
                    renderActiveTab();
                }

                @Override public void onError(String message) {}
            });
        }
        Toast.makeText(this, "Cleaned up unavailable items.", Toast.LENGTH_SHORT).show();
    }

    private void refreshAll() {
        fetchPublicListings(true);
        if (authManager.isSignedIn()) refreshUserData();
    }

    private void fetchPublicListings(boolean fromSwipe) {
        final int seq = ++fetchSeq;
        if (!fromSwipe && swipeRefresh != null) swipeRefresh.setRefreshing(true);
        api.fetchPublicListings(searchQuery, selectedCategory, selectedDistrict, selectedSort,
                new MarketplaceApi.Callback<List<Models.Listing>>() {
                    @Override
                    public void onSuccess(List<Models.Listing> result) {
                        if (seq != fetchSeq) return;
                        publicListings = result;
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        hideSplash();
                        if (TAB_EXPLORE.equals(activeTab)) renderActiveTab();
                    }

                    @Override
                    public void onError(String message) {
                        if (seq != fetchSeq) return;
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        hideSplash();
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void refreshUserData() {
        if (!authManager.isSignedIn()) return;
        api.fetchMyListings(new MarketplaceApi.Callback<List<Models.Listing>>() {
            @Override
            public void onSuccess(List<Models.Listing> result) {
                myListings = result;
                if (TAB_MY_ADS.equals(activeTab)) renderActiveTab();
            }

            @Override public void onError(String message) {}
        });
        api.fetchFavoriteIds(new MarketplaceApi.Callback<Set<String>>() {
            @Override
            public void onSuccess(Set<String> ids) {
                favoriteIds = ids;
                updateBottomNavStyles();
                if (!ids.isEmpty()) {
                    api.fetchListingsByIds(new ArrayList<>(ids), new MarketplaceApi.Callback<List<Models.Listing>>() {
                        @Override
                        public void onSuccess(List<Models.Listing> items) {
                            savedMap.clear();
                            for (Models.Listing l : items) savedMap.put(l.id, l);
                            if (TAB_SAVED.equals(activeTab)) renderActiveTab();
                        }

                        @Override public void onError(String message) {}
                    });
                } else {
                    savedMap.clear();
                    if (TAB_SAVED.equals(activeTab)) renderActiveTab();
                }
            }

            @Override public void onError(String message) {}
        });
        api.fetchInquiries(true, new MarketplaceApi.Callback<List<Models.Inquiry>>() {
            @Override
            public void onSuccess(List<Models.Inquiry> result) {
                receivedInquiries = result;
                updateBottomNavStyles();
                if (TAB_INBOX.equals(activeTab)) renderActiveTab();
            }

            @Override public void onError(String message) {}
        });
        api.fetchInquiries(false, new MarketplaceApi.Callback<List<Models.Inquiry>>() {
            @Override
            public void onSuccess(List<Models.Inquiry> result) {
                sentInquiries = result;
                if (TAB_INBOX.equals(activeTab)) renderActiveTab();
            }

            @Override public void onError(String message) {}
        });
    }

    private Map<String, Models.Listing> knownListingsMap() {
        Map<String, Models.Listing> m = new HashMap<>(savedMap);
        for (Models.Listing l : publicListings) m.put(l.id, l);
        for (Models.Listing l : myListings) m.put(l.id, l);
        return m;
    }

    private void runWithAuth(Runnable action) {
        if (authManager.isSignedIn()) {
            action.run();
        } else {
            launchGoogleSignIn(action);
        }
    }

    private void launchGoogleSignIn(Runnable afterSuccess) {
        pendingAuthAction = afterSuccess;
        startActivityForResult(authManager.createGoogleSignInClient().getSignInIntent(), RC_GOOGLE_SIGN_IN);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_GOOGLE_SIGN_IN) {
            Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
            try {
                GoogleSignInAccount acct = task.getResult(ApiException.class);
                String idToken = acct != null ? acct.getIdToken() : null;
                if (idToken == null || idToken.isEmpty()) {
                    Toast.makeText(this, "Google Sign-In did not return a token.", Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(this, "Signing in...", Toast.LENGTH_SHORT).show();
                authManager.signInWithGoogleIdToken(
                        idToken, acct.getDisplayName(), acct.getEmail(),
                        acct.getPhotoUrl() != null ? acct.getPhotoUrl().toString() : "",
                        new AuthManager.Callback<Models.AuthUser>() {
                            @Override
                            public void onSuccess(Models.AuthUser user) {
                                updateAccountButton();
                                Toast.makeText(MainActivity.this,
                                        "Signed in as " + user.displayName, Toast.LENGTH_SHORT).show();
                                refreshUserData();
                                if (pendingAuthAction != null) {
                                    Runnable next = pendingAuthAction;
                                    pendingAuthAction = null;
                                    next.run();
                                } else {
                                    renderActiveTab();
                                }
                            }

                            @Override
                            public void onError(String message) {
                                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                            }
                        }
                );
            } catch (ApiException e) {
                if (e.getStatusCode() != 12501) { // Ignore user cancel
                    Toast.makeText(this, "Google Sign-In failed (" + e.getStatusCode() + ").", Toast.LENGTH_LONG).show();
                }
            }
        } else if (requestCode == RC_POST_LISTING || requestCode == RC_DETAIL) {
            if (resultCode == RESULT_OK) {
                updateAccountButton();
                refreshAll();
            }
        }
    }

    // --- Helper Cards & Splash ---

    private View sectionHeading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.ink_dark));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 6);
        lp.bottomMargin = UiKit.dp(this, 10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View emptyCard(String title, String body, String cta, Runnable onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 14, this));
        card.setPadding(UiKit.dp(this, 24), UiKit.dp(this, 28), UiKit.dp(this, 24), UiKit.dp(this, 28));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(getColor(R.color.ink_dark));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        card.addView(t);

        TextView b = new TextView(this);
        b.setText(body);
        b.setTextColor(getColor(R.color.ink_muted));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = UiKit.dp(this, 6);
        card.addView(b, bLp);

        Button btn = UiKit.pillButton(this, cta, getColor(R.color.brand_green), Color.WHITE, 10);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 42));
        btnLp.topMargin = UiKit.dp(this, 16);
        btn.setOnClickListener(v -> onClick.run());
        card.addView(btn, btnLp);
        return card;
    }

    private View signInPromptCard(String title, String body) {
        return emptyCard(title, body, "Sign in with Google", () -> launchGoogleSignIn(null));
    }

    private FrameLayout buildSplashView() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(getColor(R.color.bg_ivory));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(UiKit.dp(this, 132), UiKit.dp(this, 132));
        lLp.bottomMargin = UiKit.dp(this, 18);
        col.addView(logo, lLp);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(getColor(R.color.brand_green));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.tagline);
        sub.setTextColor(getColor(R.color.ink_muted));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(this, 4);
        col.addView(sub, sLp);

        ProgressBar pb = new ProgressBar(this);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(UiKit.dp(this, 30), UiKit.dp(this, 30));
        pLp.topMargin = UiKit.dp(this, 24);
        col.addView(pb, pLp);

        f.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return f;
    }

    private void hideSplash() {
        if (splashHidden) return;
        splashHidden = true;
        if (splashTimeoutRunnable != null) mainHandler.removeCallbacks(splashTimeoutRunnable);
        splashOverlay.animate().alpha(0f).setDuration(220)
                .withEndAction(() -> splashOverlay.setVisibility(View.GONE)).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateAccountButton();
        updateBottomNavStyles();
        if (!authManager.isSignedIn()) {
            authManager.trySilentRestoreAsync(new AuthManager.Callback<Models.AuthUser>() {
                @Override
                public void onSuccess(Models.AuthUser user) {
                    updateAccountButton();
                    refreshUserData();
                    renderActiveTab();
                }

                @Override public void onError(String message) {}
            });
        }
    }

    @Override
    @Deprecated
    public void onBackPressed() {
        handleBackAction();
    }

    @Override
    protected void onDestroy() {
        if (splashTimeoutRunnable != null) mainHandler.removeCallbacks(splashTimeoutRunnable);
        if (searchDebounceRunnable != null) mainHandler.removeCallbacks(searchDebounceRunnable);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvokedCallback);
        }
        super.onDestroy();
    }
}
