package com.panunqlx.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.widget.Toast;

public final class ShareHelper {
    private static final String[] WHATSAPP_PACKAGES = {
            "com.whatsapp",
            "com.whatsapp.w4b"
    };

    private ShareHelper() {}

    public static void shareAppOnWhatsApp(Activity activity) {
        String message = "Check out PANUN QLX — Jammu & Kashmir's own local marketplace!\n"
                + "Buy & sell cars, bikes, mobiles, Pashmina, saffron, furniture & homes across all 20 districts.\n\n"
                + "Download the Android App (APK) from GitHub:\n"
                + Constants.APP_DOWNLOAD_URL;
        shareViaWhatsAppOrChooser(activity, message, "Share PANUN QLX App");
    }

    public static void shareListingOnWhatsApp(Activity activity, Models.Listing item) {
        if (item == null) return;
        String message = "*" + item.title + "*\n"
                + Constants.formatPrice(item.price) + " · " + item.locationLabel() + "\n\n"
                + "View listing:\n" + Constants.shareUrlForListing(item.id) + "\n\n"
                + "Download PANUN QLX Android App:\n" + Constants.APP_DOWNLOAD_URL;
        shareViaWhatsAppOrChooser(activity, message, "Share Listing on WhatsApp");
    }

    public static void shareListingGeneric(Activity activity, Models.Listing item) {
        if (item == null) return;
        String message = item.title + " — " + Constants.formatPrice(item.price)
                + " (" + item.locationLabel() + ")\n"
                + Constants.shareUrlForListing(item.id) + "\n\n"
                + "Get PANUN QLX Android App:\n" + Constants.APP_DOWNLOAD_URL;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, message);
        activity.startActivity(Intent.createChooser(send, "Share Listing"));
    }

    private static void shareViaWhatsAppOrChooser(Activity activity, String text, String chooserTitle) {
        for (String pkg : WHATSAPP_PACKAGES) {
            try {
                Intent wa = new Intent(Intent.ACTION_SEND);
                wa.setType("text/plain");
                wa.setPackage(pkg);
                wa.putExtra(Intent.EXTRA_TEXT, text);
                activity.startActivity(wa);
                return;
            } catch (ActivityNotFoundException ignored) {
                // Try WhatsApp Business or fallback chooser
            }
        }
        try {
            Intent fallback = new Intent(Intent.ACTION_SEND);
            fallback.setType("text/plain");
            fallback.putExtra(Intent.EXTRA_TEXT, text);
            activity.startActivity(Intent.createChooser(fallback, chooserTitle));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "No sharing app found on this device.", Toast.LENGTH_SHORT).show();
        }
    }
}
