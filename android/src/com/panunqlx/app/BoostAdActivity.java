package com.panunqlx.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class BoostAdActivity extends Activity {
    public static final String EXTRA_LISTING_JSON = "listing_json";
    private static final Pattern UTR_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{4,28}[A-Za-z0-9]$");

    private AuthManager authManager;
    private MarketplaceApi api;
    private Models.Listing item;

    private int selectedPlanIndex = 1; // Default: 7 Days Featured (₹99)
    private final List<LinearLayout> planCards = new ArrayList<>();
    private Button payUpiBtn;
    private EditText utrInput;
    private Button submitBtn;
    private LinearLayout historyHost;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authManager = new AuthManager(this);
        api = new MarketplaceApi(this, authManager);

        String json = getIntent().getStringExtra(EXTRA_LISTING_JSON);
        if (json != null && !json.isEmpty()) {
            try {
                item = Models.Listing.fromApiJson(new JSONObject(json));
            } catch (Exception ignored) {}
        }
        if (item == null) {
            Toast.makeText(this, "Listing details missing.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        Window w = getWindow();
        w.setStatusBarColor(getColor(R.color.brand_green));
        w.setNavigationBarColor(getColor(R.color.bg_ivory));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.brand_green));
        UiKit.applySafeArea(root);

        // Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(getColor(R.color.brand_green));
        topBar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 8), UiKit.dp(this, 16), UiKit.dp(this, 8));

        ImageView back = new ImageView(this);
        back.setImageDrawable(UiKit.navIcon("back", Color.WHITE, false));
        back.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 10), UiKit.dp(this, 10), UiKit.dp(this, 10));
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)));

        TextView title = new TextView(this);
        title.setText("Feature / Boost Ad");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = UiKit.dp(this, 4);
        topBar.addView(title, tLp);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.bg_ivory));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 28));

        // Listing summary card
        body.addView(buildListingPreview());

        // Plan selector
        body.addView(heading("1. Choose a Boost Plan"));
        for (int i = 0; i < Constants.BOOST_PLAN_IDS.length; i++) {
            final int idx = i;
            LinearLayout card = buildPlanCard(i);
            card.setOnClickListener(v -> {
                selectedPlanIndex = idx;
                updatePlanSelectionUi();
            });
            planCards.add(card);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = UiKit.dp(this, 8);
            body.addView(card, cLp);
        }

        // UPI payment card
        body.addView(heading("2. Pay via UPI"));
        body.addView(buildUpiPaymentCard());

        // UTR proof submission card
        body.addView(heading("3. Submit UPI Reference (UTR)"));
        body.addView(buildUtrCard());

        // Existing requests for this listing
        body.addView(heading("Boost Status"));
        historyHost = new LinearLayout(this);
        historyHost.setOrientation(LinearLayout.VERTICAL);
        body.addView(historyHost);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        configureBars(w, root);
        updatePlanSelectionUi();
        loadMyBoostRequests();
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

    private View buildListingPreview() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        card.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));

        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setClipToOutline(true);
        img.setBackground(UiKit.roundRect(getColor(R.color.surface_soft), 8, this));
        ImageLoader.get(this).load(item.imageUrl, img);
        card.addView(img, new LinearLayout.LayoutParams(UiKit.dp(this, 74), UiKit.dp(this, 58)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        iLp.leftMargin = UiKit.dp(this, 12);

        TextView t = new TextView(this);
        t.setText(item.title);
        t.setTextColor(getColor(R.color.ink_dark));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(t);

        TextView meta = new TextView(this);
        meta.setText(Constants.formatPrice(item.price) + " · " + item.locationLabel());
        meta.setTextColor(getColor(R.color.brand_green));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        meta.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = UiKit.dp(this, 3);
        info.addView(meta, mLp);
        card.addView(info, iLp);
        return card;
    }

    private LinearLayout buildPlanCard(int idx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(Constants.BOOST_PLAN_TITLES[idx]);
        t.setTextColor(getColor(R.color.ink_dark));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(t);
        if (idx == 1) {
            TextView pop = UiKit.badge(this, "POPULAR", getColor(R.color.saffron_tint), getColor(R.color.brand_saffron));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.leftMargin = UiKit.dp(this, 8);
            titleRow.addView(pop, pLp);
        }
        text.addView(titleRow);

        TextView sub = new TextView(this);
        sub.setText(Constants.BOOST_PLAN_SUBS[idx]);
        sub.setTextColor(getColor(R.color.ink_muted));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(this, 2);
        text.addView(sub, sLp);
        card.addView(text, txLp);

        TextView price = new TextView(this);
        price.setText("₹" + Constants.BOOST_PLAN_AMOUNTS[idx]);
        price.setTextColor(getColor(R.color.brand_green));
        price.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        price.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(price);
        return card;
    }

    private void updatePlanSelectionUi() {
        for (int i = 0; i < planCards.size(); i++) {
            boolean sel = (i == selectedPlanIndex);
            planCards.get(i).setBackground(sel
                    ? UiKit.roundRectBorder(getColor(R.color.brand_tint), getColor(R.color.brand_green), 2f, 12, this)
                    : UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        }
        if (payUpiBtn != null) {
            payUpiBtn.setText("Pay ₹" + Constants.BOOST_PLAN_AMOUNTS[selectedPlanIndex] + " via UPI App");
        }
    }

    private View buildUpiPaymentCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        card.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14));

        LinearLayout upiRow = new LinearLayout(this);
        upiRow.setOrientation(LinearLayout.HORIZONTAL);
        upiRow.setGravity(Gravity.CENTER_VERTICAL);
        upiRow.setBackground(UiKit.roundRect(getColor(R.color.surface_soft), 9, this));
        upiRow.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 9), UiKit.dp(this, 8), UiKit.dp(this, 9));

        LinearLayout upiText = new LinearLayout(this);
        upiText.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = new TextView(this);
        lbl.setText("Official PANUN QLX UPI ID");
        lbl.setTextColor(getColor(R.color.ink_subtle));
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        upiText.addView(lbl);
        TextView idTv = new TextView(this);
        idTv.setText(Constants.OWNER_UPI_ID);
        idTv.setTextColor(getColor(R.color.ink_dark));
        idTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        idTv.setTypeface(Typeface.DEFAULT_BOLD);
        upiText.addView(idTv);
        upiRow.addView(upiText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button copyBtn = UiKit.outlineButton(this, "Copy", getColor(R.color.brand_green), getColor(R.color.brand_green), 8);
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("PANUN QLX UPI ID", Constants.OWNER_UPI_ID));
                Toast.makeText(this, "UPI ID copied: " + Constants.OWNER_UPI_ID, Toast.LENGTH_SHORT).show();
            }
        });
        upiRow.addView(copyBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 36)));
        card.addView(upiRow);

        payUpiBtn = UiKit.pillButton(this, "Pay ₹99 via UPI App", getColor(R.color.brand_saffron), Color.WHITE, 10);
        payUpiBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 48));
        pLp.topMargin = UiKit.dp(this, 12);
        payUpiBtn.setOnClickListener(v -> launchUpiPayment());
        card.addView(payUpiBtn, pLp);

        TextView note = new TextView(this);
        note.setText("Opens Google Pay, PhonePe, Paytm, or BHIM. After paying, enter your 12-digit UTR / UPI reference number below so we can verify & feature your ad.");
        note.setTextColor(getColor(R.color.ink_muted));
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = UiKit.dp(this, 8);
        card.addView(note, nLp);

        return card;
    }

    private View buildUtrCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 12, this));
        card.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14), UiKit.dp(this, 14));

        utrInput = new EditText(this);
        utrInput.setHint("e.g., 435912345678 (UPI Ref / UTR ID)");
        utrInput.setHintTextColor(getColor(R.color.ink_subtle));
        utrInput.setTextColor(getColor(R.color.ink_dark));
        utrInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        utrInput.setSingleLine(true);
        utrInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(30)});
        utrInput.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 9, this));
        utrInput.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        card.addView(utrInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46)));

        submitBtn = UiKit.pillButton(this, "Submit Payment Proof", getColor(R.color.brand_green), Color.WHITE, 10);
        submitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 48));
        sLp.topMargin = UiKit.dp(this, 12);
        submitBtn.setOnClickListener(v -> submitBoostProof());
        card.addView(submitBtn, sLp);

        return card;
    }

    private void launchUpiPayment() {
        int amount = Constants.BOOST_PLAN_AMOUNTS[selectedPlanIndex];
        String planId = Constants.BOOST_PLAN_IDS[selectedPlanIndex];
        String shortId = item.id.length() > 10 ? item.id.substring(0, 10) : item.id;
        String upiUri = Constants.buildUpiUri(amount, "Boost " + planId + " " + shortId);
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(upiUri));
        try {
            startActivity(Intent.createChooser(intent, "Pay ₹" + amount + " via UPI"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No UPI app found. Copy " + Constants.OWNER_UPI_ID + " and pay manually.", Toast.LENGTH_LONG).show();
        }
    }

    private void submitBoostProof() {
        if (!authManager.isSignedIn()) {
            Toast.makeText(this, "Please sign in first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String utr = utrInput.getText().toString().trim();
        if (!UTR_PATTERN.matcher(utr).matches()) {
            Toast.makeText(this, "Enter a valid UTR / Transaction ID (6–30 letters or digits).", Toast.LENGTH_LONG).show();
            return;
        }
        String planId = Constants.BOOST_PLAN_IDS[selectedPlanIndex];
        int amount = Constants.BOOST_PLAN_AMOUNTS[selectedPlanIndex];
        submitBtn.setEnabled(false);
        submitBtn.setText("Submitting...");
        api.createBoostRequest(item, planId, amount, utr, new MarketplaceApi.Callback<Models.BoostRequest>() {
            @Override
            public void onSuccess(Models.BoostRequest result) {
                submitBtn.setEnabled(true);
                submitBtn.setText("Submit Payment Proof");
                utrInput.setText("");
                Toast.makeText(BoostAdActivity.this,
                        "Boost request submitted! Your ad will be featured once payment is verified.",
                        Toast.LENGTH_LONG).show();
                setResult(RESULT_OK);
                loadMyBoostRequests();
            }

            @Override
            public void onError(String message) {
                submitBtn.setEnabled(true);
                submitBtn.setText("Submit Payment Proof");
                Toast.makeText(BoostAdActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void loadMyBoostRequests() {
        if (!authManager.isSignedIn()) return;
        api.fetchMyBoostRequests(new MarketplaceApi.Callback<List<Models.BoostRequest>>() {
            @Override
            public void onSuccess(List<Models.BoostRequest> result) {
                historyHost.removeAllViews();
                int count = 0;
                for (Models.BoostRequest r : result) {
                    if (!item.id.equals(r.listingId)) continue;
                    count++;
                    historyHost.addView(buildStatusRow(r));
                }
                if (count == 0) {
                    TextView empty = new TextView(BoostAdActivity.this);
                    empty.setText(item.isFeatured
                            ? "This listing is currently Featured at the top of Explore!"
                            : "No boost requests submitted for this listing yet.");
                    empty.setTextColor(getColor(R.color.ink_subtle));
                    empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    historyHost.addView(empty);
                }
            }

            @Override
            public void onError(String message) {
                historyHost.removeAllViews();
            }
        });
    }

    private View buildStatusRow(Models.BoostRequest r) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 10, this));
        card.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(this, 8);
        card.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView p = new TextView(this);
        p.setText(r.planLabel() + " · ₹" + r.amount);
        p.setTextColor(getColor(R.color.ink_dark));
        p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(p, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int bg = "approved".equals(r.status) ? getColor(R.color.brand_tint)
                : "rejected".equals(r.status) ? getColor(R.color.danger_tint) : getColor(R.color.saffron_tint);
        int fg = "approved".equals(r.status) ? getColor(R.color.brand_green)
                : "rejected".equals(r.status) ? getColor(R.color.danger) : getColor(R.color.brand_saffron);
        top.addView(UiKit.badge(this, r.status.toUpperCase(), bg, fg));
        card.addView(top);

        TextView utr = new TextView(this);
        utr.setText("UTR: " + r.utrNumber + " · " + Constants.formatRelativeDate(r.createdAt));
        utr.setTextColor(getColor(R.color.ink_subtle));
        utr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = UiKit.dp(this, 3);
        card.addView(utr, uLp);
        return card;
    }

    private TextView heading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.ink_dark));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 16);
        lp.bottomMargin = UiKit.dp(this, 8);
        tv.setLayoutParams(lp);
        return tv;
    }
}
