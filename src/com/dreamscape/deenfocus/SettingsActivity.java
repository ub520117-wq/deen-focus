package com.dreamscape.deenfocus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * City, prayer-window length, Asr method, unlock mode, prayer-spot QR,
 * Guardian Mode (PIN), battery optimization, productive-apps whitelist,
 * Brick Mode rules, privacy policy, permission shortcuts.
 *
 * Guardian Mode: when it is on, this screen asks for the PIN first, so the
 * lock cannot be switched off in the moment. NOTE: no app can block
 * force-stop or uninstall — those are Android-level actions.
 */
public class SettingsActivity extends Activity {

    private static final int GREEN_BG = 0xFF0B3D2E;
    private static final int GOLD = 0xFFD4AF37;

    private Spinner citySpinner;
    private Spinner windowSpinner;
    private Spinner modeSpinner;
    private Spinner asrSpinner;
    private LinearLayout customCityBox;
    private EditText customName;
    private EditText customLat;
    private EditText customLng;
    private TextView spotStatus;
    private TextView batteryStatus;
    private ListView whiteList;
    private List<String> whitePkgs = new ArrayList<>();
    private List<String> whiteLabels = new ArrayList<>();
    private ListView brickList;
    private List<String> brickPkgs = new ArrayList<>();
    private List<String> brickLabels = new ArrayList<>();

    private LinearLayout gateBox;
    private LinearLayout mainCol;
    private LinearLayout guardianSetupBox;
    private LinearLayout guardianOffBox;
    private TextView guardianStatus;
    private EditText guardianPinNew;
    private EditText guardianPinConfirm;
    private EditText guardianPinOff;

    private static final String[] RULE_NAMES = {
        "No rule — not bricked",
        "All day",
        "Night schedule — 9 PM to 7 AM",
        "Daily limit — 1 hour",
        "Preset: Tahajjud (2 – 5 AM)",
        "Preset: Jummah (Fri 11:30 AM – 2:30 PM)",
        "Preset: Taraweeh (7:30 – 10:30 PM)"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(GREEN_BG);
        col.setPadding(dp(18), dp(24), dp(18), dp(24));
        scroll.addView(col);

        TextView title = new TextView(this);
        title.setText("Deen Focus Settings");
        title.setTextColor(GOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        col.addView(title);

        // ---- Guardian gate: PIN first when Guardian Mode is on ----
        gateBox = new LinearLayout(this);
        gateBox.setOrientation(LinearLayout.VERTICAL);
        TextView gateText = new TextView(this);
        gateText.setText("Guardian Mode is on — enter your PIN to open Settings.");
        gateText.setTextColor(Color.WHITE);
        gateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        gateText.setPadding(0, dp(16), 0, dp(10));
        gateBox.addView(gateText);
        final EditText gatePin = new EditText(this);
        gatePin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        gatePin.setHint("4-digit PIN");
        gatePin.setTextColor(Color.WHITE);
        gatePin.setHintTextColor(Color.parseColor("#8FBFA8"));
        gateBox.addView(gatePin);
        Button gateBtn = goldButton("Unlock settings");
        gateBtn.setOnClickListener(v -> {
            String pin = gatePin.getText().toString().trim();
            if (Prefs.checkGuardianPin(this, pin)) {
                gateBox.setVisibility(View.GONE);
                mainCol.setVisibility(View.VISIBLE);
            } else {
                Toast.makeText(this, "Wrong PIN.", Toast.LENGTH_SHORT).show();
            }
        });
        gateBox.addView(gateBtn, btnParams());
        Button gateCancel = new Button(this);
        gateCancel.setText("Back");
        gateCancel.setTextColor(Color.parseColor("#D4AF37"));
        gateCancel.setBackgroundColor(Color.TRANSPARENT);
        gateCancel.setAllCaps(false);
        gateCancel.setOnClickListener(v -> finish());
        gateBox.addView(gateCancel, btnParams());
        col.addView(gateBox);

        // ---- Main settings content ----
        mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        col.addView(mainCol);

        mainCol.addView(label("Your city (for prayer times)"));
        citySpinner = new Spinner(this);
        List<String> cities = new ArrayList<>();
        for (PrayerTimes.City c : PrayerTimes.CITIES) cities.add(c.name);
        cities.add("Custom city…");
        citySpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, cities));
        citySpinner.setSelection(Prefs.isCustomCity(this)
                ? cities.size() - 1 : Prefs.getCityIdx(this));
        mainCol.addView(citySpinner);

        customCityBox = new LinearLayout(this);
        customCityBox.setOrientation(LinearLayout.VERTICAL);
        TextView customNote = new TextView(this);
        customNote.setText("Enter your city by hand (no GPS is used — prayer times stay offline).");
        customNote.setTextColor(Color.parseColor("#B9CFC2"));
        customNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        customCityBox.addView(customNote);
        customName = new EditText(this);
        customName.setHint("City name");
        customName.setTextColor(Color.WHITE);
        customName.setHintTextColor(Color.parseColor("#8FBFA8"));
        customName.setText(Prefs.getCustomName(this));
        customCityBox.addView(customName);
        customLat = new EditText(this);
        customLat.setHint("Latitude, e.g. 32.1877");
        customLat.setTextColor(Color.WHITE);
        customLat.setHintTextColor(Color.parseColor("#8FBFA8"));
        customLat.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customLat.setText(String.valueOf(Prefs.getCustomLat(this)));
        customCityBox.addView(customLat);
        customLng = new EditText(this);
        customLng.setHint("Longitude, e.g. 74.1945");
        customLng.setTextColor(Color.WHITE);
        customLng.setHintTextColor(Color.parseColor("#8FBFA8"));
        customLng.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customLng.setText(String.valueOf(Prefs.getCustomLng(this)));
        customCityBox.addView(customLng);
        mainCol.addView(customCityBox);
        citySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                customCityBox.setVisibility(
                        pos == citySpinner.getAdapter().getCount() - 1 ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        mainCol.addView(label("Asr method"));
        asrSpinner = new Spinner(this);
        String[] asrMethods = {"Hanafi (recommended)", "Shafi"};
        asrSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, asrMethods));
        asrSpinner.setSelection(Prefs.getAsrMode(this) == Prefs.ASR_SHAFI ? 1 : 0);
        mainCol.addView(asrSpinner);
        TextView asrNote = new TextView(this);
        asrNote.setText("Hanafi Asr starts when the shadow is twice the object's height; "
                + "Shafi when it equals it. Most users in Pakistan follow Hanafi.");
        asrNote.setTextColor(Color.parseColor("#B9CFC2"));
        asrNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(asrNote);

        mainCol.addView(label("Prayer lock window"));
        windowSpinner = new Spinner(this);
        String[] windows = {"10 minutes", "15 minutes", "20 minutes", "30 minutes"};
        windowSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, windows));
        int w = Prefs.getWindowMinutes(this);
        windowSpinner.setSelection(w == 10 ? 0 : w == 15 ? 1 : w == 30 ? 3 : 2);
        mainCol.addView(windowSpinner);

        mainCol.addView(label("Prayer unlock mode"));
        modeSpinner = new Spinner(this);
        String[] modes = {"Honor Mode — “Namaz parh li” button",
                "Proof Mode — QR scan of your prayer spot"};
        modeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, modes));
        modeSpinner.setSelection(Prefs.getLockMode(this) == Prefs.LOCK_PROOF ? 1 : 0);
        mainCol.addView(modeSpinner);
        TextView modeNote = new TextView(this);
        modeNote.setText("Proof Mode needs a prayer-spot QR code (below). If a phone has no camera, Honor Mode is used on that phone.");
        modeNote.setTextColor(Color.parseColor("#B9CFC2"));
        modeNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(modeNote);

        mainCol.addView(label("Prayer-spot QR (Proof Mode)"));
        spotStatus = new TextView(this);
        spotStatus.setTextColor(Color.WHITE);
        spotStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mainCol.addView(spotStatus);
        Button spotBtn = goldButton("Show my prayer-spot QR");
        spotBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, SpotScanActivity.class);
            i.putExtra("mode", "show");
            startActivity(i);
        });
        mainCol.addView(spotBtn, btnParams());
        Button regenBtn = goldButton("Generate a new QR code");
        regenBtn.setOnClickListener(v -> {
            Prefs.regenerateSpotCode(this);
            refreshSpotStatus();
            Toast.makeText(this, "New code made — print the new one; the old one will no longer work.",
                    Toast.LENGTH_LONG).show();
        });
        mainCol.addView(regenBtn, btnParams());

        // ---- Guardian Mode ----
        mainCol.addView(label("Guardian Mode — PIN-lock Settings"));
        guardianStatus = new TextView(this);
        guardianStatus.setTextColor(Color.WHITE);
        guardianStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mainCol.addView(guardianStatus);
        TextView guardianNote = new TextView(this);
        guardianNote.setText("When it is on, Settings asks for a PIN, so the lock cannot be switched off in the moment. Note: force-stop and uninstall cannot be blocked by any app — they are Android-level actions.");
        guardianNote.setTextColor(Color.parseColor("#B9CFC2"));
        guardianNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(guardianNote);

        guardianSetupBox = new LinearLayout(this);
        guardianSetupBox.setOrientation(LinearLayout.VERTICAL);
        guardianPinNew = new EditText(this);
        guardianPinNew.setHint("New 4-digit PIN");
        guardianPinNew.setTextColor(Color.WHITE);
        guardianPinNew.setHintTextColor(Color.parseColor("#8FBFA8"));
        guardianPinNew.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        guardianSetupBox.addView(guardianPinNew);
        guardianPinConfirm = new EditText(this);
        guardianPinConfirm.setHint("Repeat the PIN");
        guardianPinConfirm.setTextColor(Color.WHITE);
        guardianPinConfirm.setHintTextColor(Color.parseColor("#8FBFA8"));
        guardianPinConfirm.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        guardianSetupBox.addView(guardianPinConfirm);
        Button guardianOnBtn = goldButton("Turn on Guardian Mode");
        guardianOnBtn.setOnClickListener(v -> {
            String p1 = guardianPinNew.getText().toString().trim();
            String p2 = guardianPinConfirm.getText().toString().trim();
            if (p1.length() < 4) {
                Toast.makeText(this, "PIN must be at least 4 digits.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!p1.equals(p2)) {
                Toast.makeText(this, "The two PINs do not match.", Toast.LENGTH_SHORT).show();
                return;
            }
            Prefs.setGuardianPin(this, p1);
            Prefs.setGuardianOn(this, true);
            refreshGuardianSection();
            Toast.makeText(this, "Guardian Mode is on.", Toast.LENGTH_SHORT).show();
        });
        guardianSetupBox.addView(guardianOnBtn, btnParams());
        mainCol.addView(guardianSetupBox);

        guardianOffBox = new LinearLayout(this);
        guardianOffBox.setOrientation(LinearLayout.VERTICAL);
        guardianPinOff = new EditText(this);
        guardianPinOff.setHint("Current PIN");
        guardianPinOff.setTextColor(Color.WHITE);
        guardianPinOff.setHintTextColor(Color.parseColor("#8FBFA8"));
        guardianPinOff.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        guardianOffBox.addView(guardianPinOff);
        Button guardianOffBtn = goldButton("Turn off Guardian Mode");
        guardianOffBtn.setOnClickListener(v -> {
            String pin = guardianPinOff.getText().toString().trim();
            if (Prefs.checkGuardianPin(this, pin)) {
                Prefs.setGuardianOn(this, false);
                refreshGuardianSection();
                Toast.makeText(this, "Guardian Mode is off.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Wrong PIN.", Toast.LENGTH_SHORT).show();
            }
        });
        guardianOffBox.addView(guardianOffBtn, btnParams());
        mainCol.addView(guardianOffBox);

        // ---- Battery optimization ----
        mainCol.addView(label("Battery optimization"));
        batteryStatus = new TextView(this);
        batteryStatus.setTextColor(Color.WHITE);
        batteryStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mainCol.addView(batteryStatus);
        TextView batteryNote = new TextView(this);
        batteryNote.setText("Some phones stop background apps to save battery, which stops the lock. Exempt Deen Focus so the prayer watch keeps running. On Xiaomi / Samsung also allow Autostart and lock the app in the Recents screen.");
        batteryNote.setTextColor(Color.parseColor("#B9CFC2"));
        batteryNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(batteryNote);
        Button batteryBtn = goldButton("Exempt from battery optimization");
        batteryBtn.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "Open Settings > Apps > Deen Focus > Battery, and allow background activity.",
                        Toast.LENGTH_LONG).show();
            }
        });
        mainCol.addView(batteryBtn, btnParams());

        Button privacyBtn = goldButton("Privacy policy");
        privacyBtn.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacyActivity.class)));
        mainCol.addView(privacyBtn, btnParams());

        Button saveBtn = goldButton("Save settings");
        saveBtn.setOnClickListener(v -> {
            int cityPos = citySpinner.getSelectedItemPosition();
            int lastPos = citySpinner.getAdapter().getCount() - 1;
            if (cityPos == lastPos) {
                String name = customName.getText().toString().trim();
                double lat, lng;
                try {
                    lat = Double.parseDouble(customLat.getText().toString().trim());
                    lng = Double.parseDouble(customLng.getText().toString().trim());
                } catch (Exception e) {
                    Toast.makeText(this, "Enter a valid latitude and longitude for the custom city.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
                    Toast.makeText(this, "Latitude must be -90 to 90, longitude -180 to 180.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Prefs.setCustomCity(this, true, name.isEmpty() ? "My city" : name, lat, lng);
            } else {
                Prefs.setCustomCity(this, false, "", 0, 0);
                Prefs.setCityIdx(this, cityPos);
            }
            Prefs.setAsrMode(this, asrSpinner.getSelectedItemPosition() == 1
                    ? Prefs.ASR_SHAFI : Prefs.ASR_HANAFI);
            int[] mins = {10, 15, 20, 30};
            Prefs.setWindowMinutes(this, mins[windowSpinner.getSelectedItemPosition()]);
            Prefs.setLockMode(this, modeSpinner.getSelectedItemPosition() == 1
                    ? Prefs.LOCK_PROOF : Prefs.LOCK_HONOR);
            Toast.makeText(this, "Saved.", Toast.LENGTH_SHORT).show();
        });
        mainCol.addView(saveBtn, btnParams());

        mainCol.addView(label("Productive apps — stay open during prayer"));
        TextView whiteNote = new TextView(this);
        whiteNote.setText("Ticked apps (Quran, maps, calls) stay open at prayer time. Everything else is locked until the prayer is marked done.");
        whiteNote.setTextColor(Color.parseColor("#B9CFC2"));
        whiteNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(whiteNote);

        whiteList = new ListView(this);
        whiteList.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        loadWhiteList();
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        mainCol.addView(whiteList, wlp);

        mainCol.addView(label("Brick Mode — lock apps all day or on a rule"));
        TextView brickNote = new TextView(this);
        brickNote.setText("Tap an app to set its rule. A bricked app opens only after dhikr, a verse, a quiz, a reflection, or a du'a — or a 15 minute break.");
        brickNote.setTextColor(Color.parseColor("#B9CFC2"));
        brickNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mainCol.addView(brickNote);

        brickList = new ListView(this);
        loadBrickList();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        mainCol.addView(brickList, blp);

        Button usageBtn = goldButton("Grant usage access");
        usageBtn.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        mainCol.addView(usageBtn, btnParams());

        Button overlayBtn = goldButton("Allow draw over other apps");
        overlayBtn.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        mainCol.addView(overlayBtn, btnParams());

        Button homeBtn = goldButton("Set Deen Focus as default launcher");
        homeBtn.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
            catch (Exception e) {
                Toast.makeText(this, "Settings > Apps > Default apps > Home app, pick Deen Focus.",
                        Toast.LENGTH_LONG).show();
            }
        });
        mainCol.addView(homeBtn, btnParams());

        // Gate state: show the PIN prompt when Guardian Mode is on.
        if (Prefs.isGuardianOn(this)) {
            gateBox.setVisibility(View.VISIBLE);
            mainCol.setVisibility(View.GONE);
        } else {
            gateBox.setVisibility(View.GONE);
            mainCol.setVisibility(View.VISIBLE);
        }
        refreshGuardianSection();

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSpotStatus();
        refreshBatteryStatus();
    }

    private void refreshGuardianSection() {
        if (guardianStatus == null) return;
        boolean on = Prefs.isGuardianOn(this);
        guardianStatus.setText(on ? "Guardian Mode: ON" : "Guardian Mode: off");
        guardianSetupBox.setVisibility(on ? View.GONE : View.VISIBLE);
        guardianOffBox.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void refreshSpotStatus() {
        if (spotStatus == null) return;
        boolean hasCamera = getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        if (!hasCamera) {
            spotStatus.setText("No camera on this device — Honor Mode will be used.");
        } else if (Prefs.hasSpotCode(this)) {
            spotStatus.setText("Prayer-spot QR: ready ✓ (" + Prefs.getSpotCode(this) + ")");
        } else {
            spotStatus.setText("Prayer-spot QR: not generated yet — tap below to view it.");
        }
    }

    private void refreshBatteryStatus() {
        if (batteryStatus == null) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean exempt = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        batteryStatus.setText(exempt
                ? "Battery optimization: exempt ✓ — the prayer watch can run in the background."
                : "Battery optimization: NOT exempt — the lock may stop on some phones.");
    }

    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(GOLD);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        v.setTypeface(null, android.graphics.Typeface.BOLD);
        v.setPadding(0, dp(14), 0, dp(6));
        return v;
    }

    private Button goldButton(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextColor(GREEN_BG);
        b.setBackgroundColor(GOLD);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams btnParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        return lp;
    }

    private List<ResolveInfo> launcherApps() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(launcher, 0);
        Collections.sort(infos, Comparator.comparing(a ->
                String.valueOf(a.loadLabel(pm)).toLowerCase(Locale.US)));
        return infos;
    }

    private void loadWhiteList() {
        PackageManager pm = getPackageManager();
        Set<String> white = Prefs.getWhitelist(this);
        whitePkgs.clear();
        whiteLabels.clear();
        for (ResolveInfo ri : launcherApps()) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            whitePkgs.add(pkg);
            whiteLabels.add(String.valueOf(ri.loadLabel(pm)));
        }
        whiteList.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_multiple_choice, whiteLabels));
        for (int i = 0; i < whitePkgs.size(); i++) {
            whiteList.setItemChecked(i, white.contains(whitePkgs.get(i)));
        }
        whiteList.setOnItemClickListener((parent, view, pos, id) -> {
            Set<String> w = Prefs.getWhitelist(this);
            if (whiteList.isItemChecked(pos)) w.add(whitePkgs.get(pos));
            else w.remove(whitePkgs.get(pos));
            Prefs.setWhitelist(this, w);
        });
    }

    private String ruleSummary(JSONObject rule) {
        if (rule == null) return "No rule";
        String t = rule.optString("t", "allday");
        if (t.equals("allday")) return "All day";
        if (t.equals("sched")) return "Night 9 PM – 7 AM";
        if (t.equals("limit")) return "Limit " + rule.optInt("l", 60) + " min/day";
        if (t.equals("preset")) {
            String p = rule.optString("p", "");
            if (p.equals("tahajjud")) return "Tahajjud 2 – 5 AM";
            if (p.equals("jummah")) return "Jummah Fri 11:30 – 2:30";
            if (p.equals("taraweeh")) return "Taraweeh 7:30 – 10:30 PM";
        }
        return "Rule";
    }

    private void loadBrickList() {
        PackageManager pm = getPackageManager();
        brickPkgs.clear();
        brickLabels.clear();
        for (ResolveInfo ri : launcherApps()) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            brickPkgs.add(pkg);
            brickLabels.add(String.valueOf(ri.loadLabel(pm))
                    + " — " + ruleSummary(Prefs.getBrickRule(this, pkg)));
        }
        brickList.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, brickLabels));
        brickList.setOnItemClickListener((parent, view, pos, id) -> showRuleDialog(pos));
    }

    private void showRuleDialog(int pos) {
        String pkg = brickPkgs.get(pos);
        String label = brickLabels.get(pos);
        JSONObject cur = Prefs.getBrickRule(this, pkg);
        int selected = 0;
        if (cur != null) {
            String t = cur.optString("t", "allday");
            if (t.equals("allday")) selected = 1;
            else if (t.equals("sched")) selected = 2;
            else if (t.equals("limit")) selected = 3;
            else if (t.equals("preset")) {
                String p = cur.optString("p", "");
                selected = p.equals("tahajjud") ? 4 : p.equals("jummah") ? 5 : 6;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Brick rule — " + label.split(" — ")[0])
                .setSingleChoiceItems(RULE_NAMES, selected, (dialog, which) -> {
                    try {
                        JSONObject rule = null;
                        if (which == 1) { rule = new JSONObject(); rule.put("t", "allday"); }
                        else if (which == 2) { rule = new JSONObject(); rule.put("t", "sched"); rule.put("s", 1260); rule.put("e", 420); }
                        else if (which == 3) { rule = new JSONObject(); rule.put("t", "limit"); rule.put("l", 60); }
                        else if (which == 4) { rule = new JSONObject(); rule.put("t", "preset"); rule.put("p", "tahajjud"); }
                        else if (which == 5) { rule = new JSONObject(); rule.put("t", "preset"); rule.put("p", "jummah"); }
                        else if (which == 6) { rule = new JSONObject(); rule.put("t", "preset"); rule.put("p", "taraweeh"); }
                        Prefs.setBrickRule(SettingsActivity.this, pkg, rule);
                    } catch (Exception ignored) {}
                    loadBrickList();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
