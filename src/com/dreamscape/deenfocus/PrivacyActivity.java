package com.dreamscape.deenfocus;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** In-app privacy policy: plain language, no legal maze. */
public class PrivacyActivity extends Activity {

    private static final String POLICY =
            "Deen Focus — Privacy Policy\n\n" +
            "1. What this app does\n" +
            "Deen Focus locks distracting apps during prayer times and " +
            "for the all-day rules you set (Brick Mode). It shows prayer " +
            "times, a daily Deen Score, and a small banner ad on the home screen.\n\n" +
            "2. Prayer times are calculated on your phone\n" +
            "Prayer times are computed offline on your device from the city " +
            "you pick (or the latitude and longitude you enter yourself). " +
            "The app never asks for your location and sends no prayer-time " +
            "request to any server.\n\n" +
            "3. Your prayer-spot QR code stays on your phone\n" +
            "If you use Proof Mode, the app creates a QR code on your device " +
            "for you to print and stick at your prayer spot. The code and " +
            "the scan never leave your phone.\n\n" +
            "4. Ads\n" +
            "The home screen shows a small banner ad served by Google AdMob. " +
            "AdMob may use the advertising ID (AD_ID) to show ads. This " +
            "try-out build uses Google's test ad IDs, so no real ads or " +
            "earnings are involved yet. No other advertising or tracking " +
            "library is included.\n\n" +
            "5. What we collect: nothing\n" +
            "Deen Focus collects no personal data, no contacts, no messages, " +
            "no photos, and no location. Your settings, blocked-app list, " +
            "and Deen Score are stored only on your phone. Nothing is " +
            "uploaded, shared, or sold. App data is not backed up to any cloud.\n\n" +
            "6. Permissions, and why each one exists\n" +
            "• Usage access — to see which app is in front, so the lock can " +
            "appear over it. Without it the lock cannot work.\n" +
            "• Draw over other apps — to show the lock screen over a blocked app.\n" +
            "• See all installed apps — to list your apps for the whitelist " +
            "and Brick Mode rules.\n" +
            "• Camera — only to scan your prayer-spot QR code in Proof Mode.\n" +
            "• Notifications — to keep the prayer watch running and show its " +
            "status. Internet — only for the AdMob banner ad.\n\n" +
            "7. Contact\n" +
            "Questions about this policy or the app can be raised with the " +
            "developer through the same channel you got the app from.\n";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.parseColor("#0B3D2E"));
        col.setPadding(dp(22), dp(28), dp(22), dp(28));
        scroll.addView(col);

        TextView title = new TextView(this);
        title.setText("Privacy Policy");
        title.setTextColor(Color.parseColor("#D4AF37"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(12));
        col.addView(title);

        TextView body = new TextView(this);
        body.setText(POLICY);
        body.setTextColor(Color.WHITE);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        col.addView(body);

        setContentView(scroll);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
