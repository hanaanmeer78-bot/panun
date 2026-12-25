package com.panunqlx.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;

import org.json.JSONObject;

public class ListingDetailActivity extends Activity {
    public static final String EXTRA_LISTING_JSON = "listing_json";
    public static final String EXTRA_LISTING_ID = "listing_id";
    public static final String EXTRA_IS_SAVED = "is_saved";
    private static final int RC_GOOGLE_SIGN_IN = 2001;

    private AuthManager authManager;
    private MarketplaceApi api;
    private Models.Listing item;
    private boolean isSaved;
    private Runnable pendingAuthAction;

    private FrameLayout contentHost;
    private Button saveBtn;
    private Button sendOfferBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authManager = new AuthManager(this);
        api = new MarketplaceApi(this, authManager);

        Window w = getWindow();
        w.setStatusBarColor(getColor(R.color.brand_green));
        w.setNavigationBarColor(getColor(R.color.bg_ivory));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.brand_green));
        UiKit.applySafeArea(root);

        // Top app bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(getColor(R.color.brand_green));
        topBar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));

        ImageView back = new ImageView(this);
        back.setImageDrawable(UiKit.navIcon("back", Color.WHITE, false));
        back.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 10), UiKit.dp(this, 10), UiKit.dp(this, 10));
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)));

        TextView barTitle = new TextView(this);
        barTitle.setText("Listing Details");
        barTitle.setTextColor(Color.WHITE);
        barTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        barTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btLp.leftMargin = UiKit.dp(this, 4);
        topBar.addView(barTitle, btLp);

        Button waTop = UiKit.pillButton(this, "WhatsApp", Color.parseColor("#128C7E"), Color.WHITE, 8);
        waTop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        waTop.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 6), UiKit.dp(this, 10), UiKit.dp(this, 6));
        waTop.setOnClickListener(v -> ShareHelper.shareListingOnWhatsApp(this, item));
        LinearLayout.LayoutParams waLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36));
        waLp.rightMargin = UiKit.dp(this, 6);
        topBar.addView(waTop, waLp);

        Button shareTop = UiKit.pillButton(this, "Share", Color.argb(42, 255, 255, 255), Color.WHITE, 8);
        shareTop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        shareTop.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6));
        shareTop.setOnClickListener(v -> shareListing());
        topBar.addView(shareTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36)));

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentHost = new FrameLayout(this);
        contentHost.setBackgroundColor(getColor(R.color.bg_ivory));
        root.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        configureBars(w, root);

        isSaved = getIntent().getBooleanExtra(EXTRA_IS_SAVED, false);
        String json = getIntent().getStringExtra(EXTRA_LISTING_JSON);
        String id = getIntent().getStringExtra(EXTRA_LISTING_ID);
        if (json != null && !json.isEmpty()) {
            try {
                item = Models.Listing.fromApiJson(new JSONObject(json));
                renderDetail();
                return;
            } catch (Exception ignored) {}
        }
        if (id != null && !id.isEmpty()) {
            showLoading();
            api.fetchListingById(id, new MarketplaceApi.Callback<Models.Listing>() {
                @Override
                public void onSuccess(Models.Listing result) {
                    item = result;
                    renderDetail();
                }

                @Override
                public void onError(String message) {
                    Toast.makeText(ListingDetailActivity.this, message, Toast.LENGTH_LONG).show();
                    finish();
                }
            });
        } else {
            finish();
        }
    }

    private void configureBars(Window w, View root) {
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

    private void showLoading() {
        contentHost.removeAllViews();
        ProgressBar pb = new ProgressBar(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40), Gravity.CENTER);
        contentHost.addView(pb, lp);
    }

    private void renderDetail() {
        contentHost.removeAllViews();
        if (item == null) return;

        Models.AuthUser user = authManager.getCurrentUser();
        boolean isOwner = user != null && user.uid.equals(item.ownerId);
        boolean isSold = item.isSold();

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, UiKit.dp(this, 28));

        // Hero photo
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setBackgroundColor(getColor(R.color.ink_dark));
        ImageLoader.get(this).load(item.imageUrl, photo);
        body.addView(photo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 280)));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 8));

        // Tag chips
        LinearLayout tags = new LinearLayout(this);
        tags.setOrientation(LinearLayout.HORIZONTAL);
        tags.addView(chip(item.category, getColor(R.color.surface_soft), getColor(R.color.ink_muted)));
        tags.addView(chip(item.condition, getColor(R.color.surface_soft), getColor(R.color.ink_muted)));
        tags.addView(chip(isSold ? "Sold" : "Available",
                isSold ? getColor(R.color.danger_tint) : getColor(R.color.brand_tint),
                isSold ? getColor(R.color.danger) : getColor(R.color.brand_green)));
        inner.addView(tags);

        // Price row
        LinearLayout priceRow = new LinearLayout(this);
        priceRow.setOrientation(LinearLayout.HORIZONTAL);
        priceRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = UiKit.dp(this, 12);
        priceRow.setLayoutParams(prLp);

        TextView price = new TextView(this);
        price.setText(Constants.formatPrice(item.price));
        price.setTextColor(getColor(R.color.brand_green));
        price.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        price.setTypeface(Typeface.DEFAULT_BOLD);
        priceRow.addView(price);

        if (item.negotiable && item.price > 0) {
            TextView neg = UiKit.badge(this, "Negotiable", getColor(R.color.brand_tint), getColor(R.color.brand_green));
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.leftMargin = UiKit.dp(this, 10);
            priceRow.addView(neg, nLp);
        }
        inner.addView(priceRow);

        // Title
        TextView title = new TextView(this);
        title.setText(item.title);
        title.setTextColor(getColor(R.color.ink_dark));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = UiKit.dp(this, 6);
        inner.addView(title, tLp);

        // Description
        TextView desc = new TextView(this);
        desc.setText(item.description);
        desc.setTextColor(getColor(R.color.ink_muted));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        desc.setLineSpacing(UiKit.dp(this, 3), 1f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = UiKit.dp(this, 10);
        inner.addView(desc, dLp);

        // Seller Card
        LinearLayout sellerCard = new LinearLayout(this);
        sellerCard.setOrientation(LinearLayout.HORIZONTAL);
        sellerCard.setGravity(Gravity.CENTER_VERTICAL);
        sellerCard.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        sellerCard.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = UiKit.dp(this, 16);

        LinearLayout sellerText = new LinearLayout(this);
        sellerText.setOrientation(LinearLayout.VERTICAL);
        TextView sName = new TextView(this);
        sName.setText(item.sellerName);
        sName.setTextColor(getColor(R.color.ink_dark));
        sName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sName.setTypeface(Typeface.DEFAULT_BOLD);
        sellerText.addView(sName);
        TextView sLoc = new TextView(this);
        sLoc.setText(item.locationLabel() + " · " + Constants.formatRelativeDate(item.createdAt));
        sLoc.setTextColor(getColor(R.color.ink_subtle));
        sLoc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sellerText.addView(sLoc);
        sellerCard.addView(sellerText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!isSold || isOwner || isSaved) {
            saveBtn = UiKit.outlineButton(this, isSaved ? "Saved ♥" : "Save",
                    getColor(R.color.border_strong),
                    isSaved ? getColor(R.color.danger) : getColor(R.color.ink_dark), 9);
            saveBtn.setOnClickListener(v -> runWithAuth(() -> toggleSave(isOwner, isSold)));
            sellerCard.addView(saveBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 38)));
        }
        inner.addView(sellerCard, scLp);

        // Action Card (Owner edit / Sold notice / Offer form)
        LinearLayout actionCard = new LinearLayout(this);
        actionCard.setOrientation(LinearLayout.VERTICAL);
        actionCard.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        actionCard.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14));
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = UiKit.dp(this, 14);

        if (isOwner) {
            TextView note = new TextView(this);
            note.setText("This is your listing. You can edit details or manage it from My Ads.");
            note.setTextColor(getColor(R.color.ink_muted));
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            actionCard.addView(note);

            Button editBtn = UiKit.pillButton(this, "Edit This Listing", getColor(R.color.brand_green), Color.WHITE, 10);
            LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46));
            ebLp.topMargin = UiKit.dp(this, 12);
            editBtn.setOnClickListener(v -> {
                try {
                    Intent i = new Intent(this, PostListingActivity.class);
                    i.putExtra(PostListingActivity.EXTRA_EDIT_LISTING_JSON, item.toApiJson().toString());
                    startActivity(i);
                    finish();
                } catch (Exception ignored) {}
            });
            actionCard.addView(editBtn, ebLp);

            if (!isSold && !item.isFeatured) {
                Button boostBtn = UiKit.pillButton(this, "★ Boost / Feature This Ad (from ₹49)",
                        getColor(R.color.brand_saffron), Color.WHITE, 10);
                LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46));
                bbLp.topMargin = UiKit.dp(this, 8);
                boostBtn.setOnClickListener(v -> {
                    try {
                        Intent bi = new Intent(this, BoostAdActivity.class);
                        bi.putExtra(BoostAdActivity.EXTRA_LISTING_JSON, item.toApiJson().toString());
                        startActivity(bi);
                    } catch (Exception ignored) {}
                });
                actionCard.addView(boostBtn, bbLp);
            }
        } else if (isSold) {
            TextView soldNote = new TextView(this);
            soldNote.setText("This item has been marked as sold and is no longer accepting offers.");
            soldNote.setTextColor(getColor(R.color.ink_muted));
            soldNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            actionCard.addView(soldNote);
        } else {
            TextView offerHeading = new TextView(this);
            offerHeading.setText("Send Offer / Message Seller");
            offerHeading.setTextColor(getColor(R.color.ink_dark));
            offerHeading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            offerHeading.setTypeface(Typeface.DEFAULT_BOLD);
            actionCard.addView(offerHeading);

            EditText offerInput = styledInput("Your Offer in ₹ (optional)");
            offerInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            LinearLayout.LayoutParams oiLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46));
            oiLp.topMargin = UiKit.dp(this, 10);
            actionCard.addView(offerInput, oiLp);

            EditText msgInput = styledInput("Hi, is this still available? When can I inspect it?");
            msgInput.setSingleLine(false);
            msgInput.setMinLines(3);
            msgInput.setGravity(Gravity.TOP | Gravity.START);
            msgInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
            LinearLayout.LayoutParams miLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            miLp.topMargin = UiKit.dp(this, 10);
            actionCard.addView(msgInput, miLp);

            sendOfferBtn = UiKit.pillButton(this, "Send Offer / Message", getColor(R.color.brand_saffron), Color.WHITE, 10);
            LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 48));
            sbLp.topMargin = UiKit.dp(this, 12);
            sendOfferBtn.setOnClickListener(v -> {
                String msg = msgInput.getText().toString().trim();
                if (msg.isEmpty()) {
                    Toast.makeText(this, "Please enter a message for the seller.", Toast.LENGTH_SHORT).show();
                    return;
                }
                long offerVal = 0;
                try {
                    String raw = offerInput.getText().toString().trim();
                    if (!raw.isEmpty()) offerVal = Long.parseLong(raw);
                } catch (Exception ignored) {}
                final long finalOffer = Math.max(0, Math.min(500_000_000L, offerVal));
                runWithAuth(() -> submitOffer(finalOffer, msg, offerInput, msgInput));
            });
            actionCard.addView(sendOfferBtn, sbLp);
        }
        inner.addView(actionCard, acLp);

        body.addView(inner);
        scroll.addView(body);
        contentHost.addView(scroll);
    }

    private void toggleSave(boolean isOwner, boolean isSold) {
        if (saveBtn != null) saveBtn.setEnabled(false);
        MarketplaceApi.Callback<Void> cb = new MarketplaceApi.Callback<Void>() {
            @Override
            public void onSuccess(Void unused) {
                isSaved = !isSaved;
                setResult(RESULT_OK);
                if (saveBtn != null) {
                    saveBtn.setEnabled(true);
                    if (isSold && !isOwner && !isSaved) {
                        saveBtn.setVisibility(View.GONE);
                    } else {
                        saveBtn.setText(isSaved ? "Saved ♥" : "Save");
                        saveBtn.setTextColor(isSaved ? getColor(R.color.danger) : getColor(R.color.ink_dark));
                    }
                }
                Toast.makeText(ListingDetailActivity.this,
                        isSaved ? "Saved to favorites." : "Removed from saved.", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                if (saveBtn != null) saveBtn.setEnabled(true);
                Toast.makeText(ListingDetailActivity.this, message, Toast.LENGTH_LONG).show();
            }
        };
        if (isSaved) {
            api.removeFavorite(item.id, cb);
        } else {
            api.addFavorite(item.id, cb);
        }
    }

    private void submitOffer(long offerPrice, String message, EditText offerInput, EditText msgInput) {
        if (sendOfferBtn != null) {
            sendOfferBtn.setEnabled(false);
            sendOfferBtn.setText("Sending...");
        }
        api.createInquiry(item, offerPrice, message, new MarketplaceApi.Callback<Void>() {
            @Override
            public void onSuccess(Void unused) {
                if (sendOfferBtn != null) {
                    sendOfferBtn.setEnabled(true);
                    sendOfferBtn.setText("Send Offer / Message");
                }
                offerInput.setText("");
                msgInput.setText("");
                setResult(RESULT_OK);
                Toast.makeText(ListingDetailActivity.this,
                        "Offer sent! Track replies in Inbox.", Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(String error) {
                if (sendOfferBtn != null) {
                    sendOfferBtn.setEnabled(true);
                    sendOfferBtn.setText("Send Offer / Message");
                }
                Toast.makeText(ListingDetailActivity.this, error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void shareListing() {
        ShareHelper.shareListingGeneric(this, item);
    }

    private void runWithAuth(Runnable action) {
        if (authManager.isSignedIn()) {
            action.run();
        } else {
            pendingAuthAction = action;
            Toast.makeText(this, "Sign in with Google to continue.", Toast.LENGTH_SHORT).show();
            startActivityForResult(authManager.createGoogleSignInClient().getSignInIntent(), RC_GOOGLE_SIGN_IN);
        }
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
                authManager.signInWithGoogleIdToken(
                        idToken,
                        acct.getDisplayName(),
                        acct.getEmail(),
                        acct.getPhotoUrl() != null ? acct.getPhotoUrl().toString() : "",
                        new AuthManager.Callback<Models.AuthUser>() {
                            @Override
                            public void onSuccess(Models.AuthUser user) {
                                Toast.makeText(ListingDetailActivity.this,
                                        "Signed in as " + user.displayName, Toast.LENGTH_SHORT).show();
                                setResult(RESULT_OK);
                                if (pendingAuthAction != null) {
                                    Runnable next = pendingAuthAction;
                                    pendingAuthAction = null;
                                    next.run();
                                } else {
                                    renderDetail();
                                }
                            }

                            @Override
                            public void onError(String message) {
                                Toast.makeText(ListingDetailActivity.this, message, Toast.LENGTH_LONG).show();
                            }
                        }
                );
            } catch (ApiException e) {
                if (e.getStatusCode() != 12501) { // Not user-cancelled
                    Toast.makeText(this, "Google Sign-In failed (" + e.getStatusCode() + ").", Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    private TextView chip(String label, int bg, int fg) {
        TextView tv = UiKit.badge(this, label, bg, fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 10), UiKit.dp(this, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(this, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText styledInput(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(getColor(R.color.ink_subtle));
        et.setTextColor(getColor(R.color.ink_dark));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 9, this));
        et.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        return et;
    }
}
