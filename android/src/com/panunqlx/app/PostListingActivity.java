package com.panunqlx.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

public class PostListingActivity extends Activity {
    public static final String EXTRA_EDIT_LISTING_JSON = "edit_listing_json";
    private static final int RC_PICK_PHOTO = 3001;
    private static final int RC_GOOGLE_SIGN_IN = 3002;

    private AuthManager authManager;
    private MarketplaceApi api;
    private Models.Listing editing;

    private EditText titleInput, priceInput, localityInput, descInput, urlInput;
    private TextView titleCount, descCount, photoHint, errorBanner, accountBanner;
    private Spinner categorySpinner, conditionSpinner, districtSpinner;
    private Switch negotiableSwitch;
    private ImageView previewImg;
    private Button submitBtn;
    private final List<ImageView> presetViews = new ArrayList<>();

    private String selectedPhotoUrl = Constants.PRESET_URLS[0];
    private String uploadedDataUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authManager = new AuthManager(this);
        api = new MarketplaceApi(this, authManager);

        String editJson = getIntent().getStringExtra(EXTRA_EDIT_LISTING_JSON);
        if (editJson != null && !editJson.isEmpty()) {
            try {
                editing = Models.Listing.fromApiJson(new JSONObject(editJson));
            } catch (Exception ignored) {}
        }

        Window w = getWindow();
        w.setStatusBarColor(getColor(R.color.brand_green));
        w.setNavigationBarColor(getColor(R.color.bg_ivory));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.brand_green));
        UiKit.applySafeArea(root);

        // Header bar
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

        TextView barTitle = new TextView(this);
        barTitle.setText(editing != null ? "Edit Listing" : "Post a Free Ad");
        barTitle.setTextColor(Color.WHITE);
        barTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        barTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btLp.leftMargin = UiKit.dp(this, 4);
        topBar.addView(barTitle, btLp);
        root.addView(topBar);

        // Scrollable form body
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.bg_ivory));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 16), UiKit.dp(this, 32));

        // Account status chip so users immediately see who they're posting as
        accountBanner = new TextView(this);
        accountBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        accountBanner.setTypeface(Typeface.DEFAULT_BOLD);
        accountBanner.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
        accountBanner.setOnClickListener(v -> {
            if (!authManager.isSignedIn()) {
                startActivityForResult(authManager.createGoogleSignInClient().getSignInIntent(), RC_GOOGLE_SIGN_IN);
            }
        });
        form.addView(accountBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateAccountBanner();
        if (!authManager.isSignedIn()) {
            authManager.trySilentRestoreAsync(new AuthManager.Callback<Models.AuthUser>() {
                @Override public void onSuccess(Models.AuthUser user) { updateAccountBanner(); }
                @Override public void onError(String message) { updateAccountBanner(); }
            });
        }

        // Title
        titleCount = labelWithCounter(form, "Ad Title", "0/100");
        titleInput = input(form, "e.g., 2022 Hyundai i20 Sportz — Srinagar JK01", 100);
        titleInput.addTextChangedListener(counterWatcher(titleCount, 100));

        // Category & Condition
        label(form, "Category");
        categorySpinner = spinner(form, Constants.POST_CATEGORIES);

        label(form, "Condition");
        conditionSpinner = spinner(form, Constants.CONDITIONS);

        // Price & Negotiable
        label(form, "Price (₹ INR — enter 0 for Free)");
        priceInput = input(form, "15000", 10);
        priceInput.setInputType(InputType.TYPE_CLASS_NUMBER);

        LinearLayout negRow = new LinearLayout(this);
        negRow.setOrientation(LinearLayout.HORIZONTAL);
        negRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nrLp.topMargin = UiKit.dp(this, 10);
        TextView negLabel = new TextView(this);
        negLabel.setText("Open to reasonable offers");
        negLabel.setTextColor(getColor(R.color.ink_dark));
        negLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        negRow.addView(negLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        negotiableSwitch = new Switch(this);
        negotiableSwitch.setChecked(true);
        negRow.addView(negotiableSwitch);
        form.addView(negRow, nrLp);

        // District & Locality
        label(form, "District (All 20 J&K Districts)");
        districtSpinner = spinner(form, Constants.DISTRICTS);

        label(form, "Locality / Town");
        localityInput = input(form, "e.g., Rajbagh, Lal Chowk, Gandhi Nagar", 80);

        // Description
        descCount = labelWithCounter(form, "Description", "0/2000");
        descInput = input(form, "Describe age, key specs, accessories, or pickup location.", 2000);
        descInput.setSingleLine(false);
        descInput.setMinLines(4);
        descInput.setGravity(Gravity.TOP | Gravity.START);
        descInput.addTextChangedListener(counterWatcher(descCount, 2000));

        // Photo Picker
        label(form, "Item Photo");
        Button pickBtn = UiKit.outlineButton(this, "Choose Photo from Gallery",
                getColor(R.color.brand_green), getColor(R.color.brand_green), 10);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 44));
        pbLp.topMargin = UiKit.dp(this, 4);
        pickBtn.setOnClickListener(v -> launchPhotoPicker());
        form.addView(pickBtn, pbLp);

        photoHint = new TextView(this);
        photoHint.setText("Or tap a gallery thumbnail below:");
        photoHint.setTextColor(getColor(R.color.ink_subtle));
        photoHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        phLp.topMargin = UiKit.dp(this, 8);
        form.addView(photoHint, phLp);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout thumbsRow = new LinearLayout(this);
        thumbsRow.setOrientation(LinearLayout.HORIZONTAL);
        thumbsRow.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 4));
        for (int i = 0; i < Constants.PRESET_URLS.length; i++) {
            final String pUrl = Constants.PRESET_URLS[i];
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 2), UiKit.dp(this, 2), UiKit.dp(this, 2));
            ImageLoader.get(this).load(pUrl, iv);
            iv.setOnClickListener(v -> {
                selectedPhotoUrl = pUrl;
                uploadedDataUrl = "";
                urlInput.setText("");
                photoHint.setText("Selected built-in thumbnail.");
                updatePresetBorders();
                ImageLoader.get(this).load(selectedPhotoUrl, previewImg);
            });
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(UiKit.dp(this, 78), UiKit.dp(this, 60));
            ivLp.rightMargin = UiKit.dp(this, 8);
            presetViews.add(iv);
            thumbsRow.addView(iv, ivLp);
        }
        hsv.addView(thumbsRow);
        form.addView(hsv);

        urlInput = input(form, "Or paste an https:// image URL", 2048);
        urlInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String u = s.toString().trim();
                if (Constants.isValidHttpsUrl(u)) {
                    selectedPhotoUrl = u;
                    ImageLoader.get(PostListingActivity.this).load(u, previewImg);
                    updatePresetBorders();
                } else if (u.isEmpty()) {
                    String fb = !uploadedDataUrl.isEmpty() ? uploadedDataUrl : selectedPhotoUrl;
                    ImageLoader.get(PostListingActivity.this).load(fb, previewImg);
                }
            }
        });

        previewImg = new ImageView(this);
        previewImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        previewImg.setBackground(UiKit.roundRectBorder(getColor(R.color.surface_soft), getColor(R.color.border), 1f, 10, this));
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 180));
        pvLp.topMargin = UiKit.dp(this, 10);
        form.addView(previewImg, pvLp);

        errorBanner = new TextView(this);
        errorBanner.setVisibility(View.GONE);
        errorBanner.setTextColor(getColor(R.color.danger));
        errorBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        errorBanner.setBackground(UiKit.roundRect(getColor(R.color.danger_tint), 8, this));
        errorBanner.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ebLp.topMargin = UiKit.dp(this, 12);
        form.addView(errorBanner, ebLp);

        submitBtn = UiKit.pillButton(this,
                editing != null ? "Save Changes" : "Publish Listing",
                getColor(R.color.brand_saffron), Color.WHITE, 12);
        submitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 50));
        sLp.topMargin = UiKit.dp(this, 18);
        submitBtn.setOnClickListener(v -> onSubmitClicked());
        form.addView(submitBtn, sLp);

        scroll.addView(form);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        configureBars(w, root);
        populateIfEditing();
        updatePresetBorders();
        ImageLoader.get(this).load(selectedPhotoUrl, previewImg);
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

    private void populateIfEditing() {
        if (editing == null) {
            selectValue(conditionSpinner, Constants.CONDITIONS, "Used - Good");
            return;
        }
        titleInput.setText(editing.title);
        selectValue(categorySpinner, Constants.POST_CATEGORIES, editing.category);
        selectValue(conditionSpinner, Constants.CONDITIONS, editing.condition);
        priceInput.setText(String.valueOf(Math.round(editing.price)));
        negotiableSwitch.setChecked(editing.negotiable);
        selectValue(districtSpinner, Constants.DISTRICTS, editing.district);
        localityInput.setText(editing.locality);
        descInput.setText(editing.description);
        String img = Constants.sanitizeImageUrl(editing.imageUrl);
        selectedPhotoUrl = img;
        if (img.startsWith("data:image/")) {
            uploadedDataUrl = img;
            photoHint.setText("Current uploaded photo kept — choose a new one to replace.");
        } else if (!img.startsWith("/images/")) {
            urlInput.setText(img);
        }
    }

    private void updatePresetBorders() {
        for (int i = 0; i < presetViews.size(); i++) {
            boolean selected = Constants.PRESET_URLS[i].equals(selectedPhotoUrl)
                    && urlInput.getText().toString().trim().isEmpty()
                    && uploadedDataUrl.isEmpty();
            presetViews.get(i).setBackground(selected
                    ? UiKit.roundRectBorder(Color.WHITE, getColor(R.color.brand_green), 2.5f, 8, this)
                    : UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border), 1f, 8, this));
        }
    }

    private void launchPhotoPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, "Choose Item Photo"), RC_PICK_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery app available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void onSubmitClicked() {
        errorBanner.setVisibility(View.GONE);
        String title = titleInput.getText().toString().trim();
        String category = Constants.POST_CATEGORIES[categorySpinner.getSelectedItemPosition()];
        String condition = Constants.CONDITIONS[conditionSpinner.getSelectedItemPosition()];
        String district = Constants.DISTRICTS[districtSpinner.getSelectedItemPosition()];
        String locality = localityInput.getText().toString().trim();
        String desc = descInput.getText().toString().trim();
        String manualUrl = urlInput.getText().toString().trim();

        double price;
        try {
            price = Double.parseDouble(priceInput.getText().toString().trim());
        } catch (Exception e) {
            showError("Please enter a valid price in ₹ (use 0 for Free).");
            return;
        }
        if (title.length() < 4) {
            showError("Title must be at least 4 characters.");
            return;
        }
        if (price < 0 || price > 500_000_000L) {
            showError("Price must be between ₹0 and ₹50,00,00,000.");
            return;
        }
        if (locality.isEmpty()) {
            showError("Please enter your locality or town.");
            return;
        }
        if (desc.length() < 10) {
            showError("Description must be at least 10 characters.");
            return;
        }
        if (!manualUrl.isEmpty() && !Constants.isValidHttpsUrl(manualUrl)) {
            showError("Image URL must start with https:// (or leave blank).");
            return;
        }

        if (!authManager.isSignedIn()) {
            submitBtn.setEnabled(false);
            submitBtn.setText("Checking account...");
            authManager.trySilentRestoreAsync(new AuthManager.Callback<Models.AuthUser>() {
                @Override
                public void onSuccess(Models.AuthUser user) {
                    updateAccountBanner();
                    submitBtn.setEnabled(true);
                    submitBtn.setText(editing != null ? "Save Changes" : "Publish Listing");
                    onSubmitClicked();
                }

                @Override
                public void onError(String message) {
                    submitBtn.setEnabled(true);
                    submitBtn.setText(editing != null ? "Save Changes" : "Publish Listing");
                    Toast.makeText(PostListingActivity.this, "Sign in with Google to publish your ad.", Toast.LENGTH_SHORT).show();
                    startActivityForResult(authManager.createGoogleSignInClient().getSignInIntent(), RC_GOOGLE_SIGN_IN);
                }
            });
            return;
        }

        Models.Listing draft = new Models.Listing();
        draft.title = title;
        draft.category = category;
        draft.condition = condition;
        draft.price = price;
        draft.negotiable = negotiableSwitch.isChecked();
        draft.district = district;
        draft.locality = locality;
        draft.description = desc;
        draft.imageUrl = Constants.sanitizeImageUrl(
                !manualUrl.isEmpty() ? manualUrl : (!uploadedDataUrl.isEmpty() ? uploadedDataUrl : selectedPhotoUrl)
        );

        submitBtn.setEnabled(false);
        submitBtn.setText(editing != null ? "Saving..." : "Publishing...");

        MarketplaceApi.Callback<Models.Listing> cb = new MarketplaceApi.Callback<Models.Listing>() {
            @Override
            public void onSuccess(Models.Listing result) {
                Toast.makeText(PostListingActivity.this,
                        editing != null ? "Listing updated!" : "Your ad is now live!", Toast.LENGTH_LONG).show();
                setResult(RESULT_OK);
                finish();
            }

            @Override
            public void onError(String message) {
                submitBtn.setEnabled(true);
                submitBtn.setText(editing != null ? "Save Changes" : "Publish Listing");
                showError(message);
            }
        };

        if (editing != null) {
            api.updateListing(editing.id, draft, cb);
        } else {
            api.createListing(draft, cb);
        }
    }

    private void showError(String msg) {
        errorBanner.setText(msg);
        errorBanner.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_PICK_PHOTO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            photoHint.setText("Compressing photo...");
            Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    String dataUrl = ImageLoader.compressUriToDataUrl(this, uri);
                    runOnUiThread(() -> {
                        uploadedDataUrl = dataUrl;
                        selectedPhotoUrl = dataUrl;
                        urlInput.setText("");
                        photoHint.setText("Photo ready (" + (dataUrl.length() / 1024) + " KB).");
                        updatePresetBorders();
                        ImageLoader.get(this).load(dataUrl, previewImg);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        photoHint.setText("Could not process photo. Try another image or thumbnail.");
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        } else if (requestCode == RC_GOOGLE_SIGN_IN) {
            Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
            try {
                GoogleSignInAccount acct = task.getResult(ApiException.class);
                String idToken = acct != null ? acct.getIdToken() : null;
                if (idToken == null || idToken.isEmpty()) return;
                authManager.signInWithGoogleIdToken(
                        idToken, acct.getDisplayName(), acct.getEmail(),
                        acct.getPhotoUrl() != null ? acct.getPhotoUrl().toString() : "",
                        new AuthManager.Callback<Models.AuthUser>() {
                            @Override
                            public void onSuccess(Models.AuthUser user) {
                                updateAccountBanner();
                                Toast.makeText(PostListingActivity.this,
                                        "Signed in as " + user.displayName, Toast.LENGTH_SHORT).show();
                                onSubmitClicked();
                            }

                            @Override
                            public void onError(String message) {
                                updateAccountBanner();
                                showError(message);
                            }
                        }
                );
            } catch (ApiException e) {
                if (e.getStatusCode() != 12501) {
                    showError("Google Sign-In failed (" + e.getStatusCode() + ").");
                }
            }
        }
    }

    private void updateAccountBanner() {
        if (accountBanner == null) return;
        Models.AuthUser u = authManager.getCurrentUser();
        if (u != null) {
            accountBanner.setText("✓ Posting as " + u.displayName + (u.email.isEmpty() ? "" : " (" + u.email + ")"));
            accountBanner.setTextColor(getColor(R.color.brand_green));
            accountBanner.setBackground(UiKit.roundRect(getColor(R.color.brand_tint), 9, this));
        } else {
            accountBanner.setText("Not signed in — tap here to sign in with Google");
            accountBanner.setTextColor(getColor(R.color.brand_saffron));
            accountBanner.setBackground(UiKit.roundRect(getColor(R.color.saffron_tint), 9, this));
        }
    }

    private void label(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.ink_dark));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 12);
        lp.bottomMargin = UiKit.dp(this, 4);
        parent.addView(tv, lp);
    }

    private TextView labelWithCounter(LinearLayout parent, String text, String initial) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 12);
        lp.bottomMargin = UiKit.dp(this, 4);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.ink_dark));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView count = new TextView(this);
        count.setText(initial);
        count.setTextColor(getColor(R.color.ink_subtle));
        count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        row.addView(count);
        parent.addView(row, lp);
        return count;
    }

    private EditText input(LinearLayout parent, String hint, int maxLen) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(getColor(R.color.ink_subtle));
        et.setTextColor(getColor(R.color.ink_dark));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        et.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 9, this));
        et.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        parent.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private Spinner spinner(LinearLayout parent, String[] options) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options);
        sp.setAdapter(adapter);
        sp.setBackground(UiKit.roundRectBorder(Color.WHITE, getColor(R.color.border_strong), 1f, 9, this));
        sp.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 4));
        parent.addView(sp, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46)));
        return sp;
    }

    private TextWatcher counterWatcher(TextView target, int max) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                target.setText(s.length() + "/" + max);
            }
        };
    }

    private void selectValue(Spinner sp, String[] options, String value) {
        if (value == null) return;
        for (int i = 0; i < options.length; i++) {
            if (options[i].equals(value)) {
                sp.setSelection(i);
                return;
            }
        }
    }
}
