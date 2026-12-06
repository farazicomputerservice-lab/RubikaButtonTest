package ir.rubika.buttontest;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final String PREFS = "control_settings";
    private static final int REQUEST_NOTIFICATIONS = 4101;

    private EditText phoneInput;
    private EditText targetInput;
    private TextView status;
    private Button connectButton;
    private Button logoutButton;
    private final Button[] wolButtons = new Button[3];
    private final Button[] shutdownButtons = new Button[3];
    private final Button[] cancelShutdownButtons = new Button[3];
    private Button laptopShutdownButton;
    private Button laptopCancelShutdownButton;
    private final EditText[] macInputs = new EditText[3];
    private Button powerButton;
    private LinearLayout motionCard;
    private ImageView motionIcon;
    private TextView motionTitle;
    private TextView motionDetail;
    private CheckBox alarmToggle;
    private Button stopAlarmButton;
    private final TextView[] networkStatusViews = new TextView[3];
    private boolean connected = false;
    private boolean promptVisible = false;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver serviceReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String event = intent.getStringExtra(RubikaSyncService.EXTRA_EVENT);
            if (event != null) handleServiceEvent(event);
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(244, 247, 251));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        // Apply the router-confirmed MAC mapping once for this release.
        // LENOVO desktop uses WOL; HP desktop uses WOL2; the laptop remains on servo/POWER.
        SharedPreferences mappingPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (mappingPrefs.getInt("router_mapping_version", 0) < 31) {
            mappingPrefs.edit()
                    .putString("mac_pc_1", "6C:4B:90:24:AE:F2")
                    .putString("mac_pc_2", "10:E7:C6:B8:EC:97")
                    .putInt("router_mapping_version", 31)
                    .apply();
        }

        buildUi();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        phoneInput.setText(prefs.getString("phone", ""));
        targetInput.setText(prefs.getString("target", ""));
        logoutButton.setVisibility(prefs.getString("phone", "").isEmpty() ? View.GONE : View.VISIBLE);
        restoreMotionState();
        restoreNetworkStatuses();

        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerServiceReceiver();
        restoreMotionState();
        restoreNetworkStatuses();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String phone = prefs.getString("phone", "");
        String target = prefs.getString("target", "");
        if (!phone.isEmpty() && !target.isEmpty()) {
            status.setText("در حال بررسی اتصال زنده روبیکا و پایش PIR...");
            startSyncService(RubikaSyncService.ACTION_CONNECT, phone, target, null, null);
        }
        String pendingPrompt = prefs.getString("pending_prompt", "");
        if (!pendingPrompt.isEmpty()) showVerificationPrompt(pendingPrompt);
    }

    @Override
    protected void onStop() {
        unregisterServiceReceiver();
        super.onStop();
    }

    private void registerServiceReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(RubikaSyncService.ACTION_EVENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void unregisterServiceReceiver() {
        if (!receiverRegistered) return;
        try { unregisterReceiver(serviceReceiver); } catch (Exception ignored) { }
        receiverRegistered = false;
    }

    private void buildUi() {
        final int bg = Color.rgb(244, 247, 251);
        final int ink = Color.rgb(25, 42, 62);
        final int muted = Color.rgb(105, 121, 140);
        final int border = Color.rgb(226, 233, 241);

        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(Color.rgb(17, 31, 49));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(14), dp(16), dp(30));
        root.setBackgroundColor(bg);

        // Premium dark-blue hero panel.
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        hero.setPadding(dp(19), dp(20), dp(19), dp(17));
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(12, 31, 53), Color.rgb(24, 76, 111), Color.rgb(20, 112, 124)});
        heroBg.setCornerRadius(dp(27));
        hero.setBackground(heroBg);
        hero.setElevation(dp(5));

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);
        heroTop.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ImageView brandIcon = new ImageView(this);
        brandIcon.setImageResource(R.drawable.ic_network);
        brandIcon.setColorFilter(Color.WHITE);
        brandIcon.setContentDescription("شبکه کامپیوترها");
        GradientDrawable brandCircle = new GradientDrawable();
        brandCircle.setShape(GradientDrawable.OVAL);
        brandCircle.setColor(0x24FFFFFF);
        brandCircle.setStroke(dp(1), 0x55FFFFFF);
        brandIcon.setBackground(brandCircle);
        brandIcon.setPadding(dp(13), dp(13), dp(13), dp(13));
        heroTop.addView(brandIcon, new LinearLayout.LayoutParams(dp(64), dp(64)));

        LinearLayout heroTexts = new LinearLayout(this);
        heroTexts.setOrientation(LinearLayout.VERTICAL);
        heroTexts.setPadding(0, 0, dp(14), 0);

        TextView eyebrow = textView("SMART NETWORK CONTROL", 10, 0xFFB7DCEB, true);
        eyebrow.setLetterSpacing(0.08f);
        heroTexts.addView(eyebrow, params(-1, -2, 0, 0, 0, dp(5)));

        TextView title = textView("روشن کردن شبکه‌های کامپیوتری", 21, Color.WHITE, true);
        title.setMaxLines(2);
        heroTexts.addView(title, params(-1, -2, 0, 0, 0, dp(5)));

        TextView subtitle = textView("مدیریت سه رایانه و پایش زنده با روبیکا", 12, 0xFFD9E9F1, false);
        heroTexts.addView(subtitle, params(-1, -2, 0, 0, 0, 0));
        heroTop.addView(heroTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        hero.addView(heroTop, params(-1, -2, 0, 0, 0, dp(17)));

        LinearLayout heroBadges = new LinearLayout(this);
        heroBadges.setOrientation(LinearLayout.HORIZONTAL);
        heroBadges.setGravity(Gravity.CENTER_VERTICAL);
        heroBadges.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        heroBadges.addView(makePill("۳ رایانه", 0xFFE6F4FA, 0x22FFFFFF),
                new LinearLayout.LayoutParams(-2, dp(30)));
        heroBadges.addView(makePill("Wake-on-LAN", 0xFFE6F4FA, 0x22FFFFFF),
                params(-2, dp(30), dp(7), 0, 0, 0));
        heroBadges.addView(makePill("PIR + Rubika", 0xFFE6F4FA, 0x22FFFFFF),
                params(-2, dp(30), dp(7), 0, 0, 0));
        hero.addView(heroBadges);
        root.addView(hero, params(-1, -2, 0, 0, 0, dp(19)));

        // Account card.
        LinearLayout accountCard = makeSurfaceCard(21, 15);
        LinearLayout accountHeading = new LinearLayout(this);
        accountHeading.setOrientation(LinearLayout.HORIZONTAL);
        accountHeading.setGravity(Gravity.CENTER_VERTICAL);
        accountHeading.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ImageView accountIcon = iconBadge(R.drawable.ic_link, Color.rgb(38, 105, 158), Color.rgb(232, 243, 251), 42);
        accountHeading.addView(accountIcon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout accountTexts = new LinearLayout(this);
        accountTexts.setOrientation(LinearLayout.VERTICAL);
        accountTexts.setPadding(0, 0, dp(11), 0);
        accountTexts.addView(textView("اتصال روبیکا", 16, ink, true));
        accountTexts.addView(textView("برای ارسال فرمان و دریافت هشدارهای حرکت", 11, muted, false),
                params(-1, -2, 0, dp(3), 0, 0));
        accountHeading.addView(accountTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        accountCard.addView(accountHeading, params(-1, -2, 0, 0, 0, dp(14)));

        TextView phoneLabel = textView("شماره حساب", 12, muted, true);
        accountCard.addView(phoneLabel, params(-1, -2, 0, 0, 0, dp(5)));
        phoneInput = makeInput("شماره موبایل با کد کشور، مانند +98912...", InputType.TYPE_CLASS_PHONE);
        accountCard.addView(phoneInput, params(-1, dp(52), 0, 0, 0, dp(10)));

        TextView targetLabel = textView("ربات مقصد", 12, muted, true);
        accountCard.addView(targetLabel, params(-1, -2, 0, 0, 0, dp(5)));
        targetInput = makeInput("شناسه b0... یا نام‌کاربری @bot", InputType.TYPE_CLASS_TEXT);
        accountCard.addView(targetInput, params(-1, dp(52), 0, 0, 0, dp(12)));

        connectButton = makeIconButton("اتصال زنده روبیکا", Color.rgb(35, 105, 157), R.drawable.ic_link);
        connectButton.setOnClickListener(v -> beginLogin());
        accountCard.addView(connectButton, params(-1, dp(53), 0, 0, 0, dp(8)));

        logoutButton = makeOutlinedIconButton("خروج از حساب روبیکا", Color.rgb(174, 57, 62), R.drawable.ic_logout);
        logoutButton.setVisibility(View.GONE);
        logoutButton.setOnClickListener(v -> confirmLogout());
        accountCard.addView(logoutButton, params(-1, dp(45), 0, 0, 0, 0));
        root.addView(accountCard, params(-1, -2, 0, 0, 0, dp(20)));

        root.addView(sectionHeading("وضعیت آنلاین دستگاه‌ها", "Ping خودکار توسط Wemos • سه دستگاه فعال", R.drawable.ic_network),
                params(-1, -2, dp(2), 0, 0, dp(10)));

        LinearLayout networkStatusCard = makeSurfaceCard(19, 13);
        addNetworkStatusRow(networkStatusCard, 0, "لپ‌تاپ LENOVO", "LENOVO-LAPTOP.local  •  192.168.1.102", R.drawable.ic_laptop, Color.rgb(36, 105, 165));
        addNetworkStatusDivider(networkStatusCard);
        addNetworkStatusRow(networkStatusCard, 1, "کامپیوتر LENOVO", "FARAZIPCSERVICE  •  192.168.1.109", R.drawable.ic_desktop, Color.rgb(22, 126, 135));
        addNetworkStatusDivider(networkStatusCard);
        addNetworkStatusRow(networkStatusCard, 2, "کامپیوتر HP", "HP3  •  192.168.1.103", R.drawable.ic_desktop, Color.rgb(93, 91, 166));
        root.addView(networkStatusCard, params(-1, -2, 0, 0, 0, dp(18)));

        root.addView(sectionHeading("روشن‌کردن از راه دور", "دو کامپیوتر WOL و یک جایگاه رزرو برای آینده", R.drawable.ic_desktop),
                params(-1, -2, dp(2), 0, 0, dp(10)));

        // Two active Wake-on-LAN destinations. The third slot is kept disabled for a future computer.
        final String[] computerNames = {"کامپیوتر LENOVO", "کامپیوتر HP", "جایگاه کامپیوتر آینده"};
        final String[] computerDetails = {"FARAZIPCSERVICE  •  192.168.1.109  •  WOL", "HP3  •  192.168.1.103  •  WOL2", "فعلاً دستگاهی ثبت نشده است؛ بعداً فعال می‌شود"};
        final String[] macPreferenceKeys = {"mac_pc_1", "mac_pc_2", "mac_pc_3"};
        final String[] defaultMacs = {"6C:4B:90:24:AE:F2", "10:E7:C6:B8:EC:97", ""};
        final int[] computerColors = {
                Color.rgb(36, 105, 165), Color.rgb(22, 126, 135), Color.rgb(93, 91, 166)
        };
        SharedPreferences devicePrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        for (int i = 0; i < 3; i++) {
            final int index = i;
            LinearLayout pcCard = makeSurfaceCard(19, 13);
            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            topRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

            ImageView pcIcon = iconBadge(R.drawable.ic_desktop,
                    computerColors[i], blend(computerColors[i], Color.WHITE, 0.91f), 48);
            topRow.addView(pcIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));

            LinearLayout pcTexts = new LinearLayout(this);
            pcTexts.setOrientation(LinearLayout.VERTICAL);
            pcTexts.setPadding(0, 0, dp(11), 0);
            TextView pcName = textView(computerNames[i], 15, ink, true);
            pcTexts.addView(pcName);
            pcTexts.addView(textView(computerDetails[i], 10, muted, false),
                    params(-1, -2, 0, dp(4), 0, 0));
            topRow.addView(pcTexts, new LinearLayout.LayoutParams(0, -2, 1f));

            wolButtons[i] = makeIconButton("روشن کن", computerColors[i], R.drawable.ic_bolt);
            wolButtons[i].setTextSize(12);
            wolButtons[i].setPadding(dp(8), 0, dp(8), 0);
            wolButtons[i].setEnabled(false);
            wolButtons[i].setAlpha(0.48f);
            wolButtons[i].setText(i == 2 ? "رزرو" : "روشن کن");
            wolButtons[i].setOnClickListener(v -> sendWolCommand(index));
            topRow.addView(wolButtons[i], new LinearLayout.LayoutParams(dp(112), dp(45)));
            pcCard.addView(topRow, params(-1, -2, 0, 0, 0, dp(12)));

            TextView macLabel = textView("آدرس MAC", 11, muted, true);
            pcCard.addView(macLabel, params(-1, -2, 0, 0, 0, dp(5)));
            macInputs[i] = makeInput("AA:BB:CC:DD:EE:FF", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            macInputs[i].setTextDirection(View.TEXT_DIRECTION_LTR);
            macInputs[i].setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            String savedMac = devicePrefs.getString(macPreferenceKeys[i], "");
            if (savedMac == null || savedMac.trim().isEmpty()) {
                savedMac = defaultMacs[i];
                if (!savedMac.isEmpty()) {
                    devicePrefs.edit().putString(macPreferenceKeys[i], savedMac).apply();
                }
            }
            macInputs[i].setText(savedMac);
            if (i == 2) {
                macInputs[i].setEnabled(false);
                macInputs[i].setAlpha(0.55f);
                macInputs[i].setHint("برای کامپیوتر آینده رزرو شده است");
                macInputs[i].setFocusable(false);
            }
            macInputs[i].addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(macPreferenceKeys[index], s.toString().trim().toUpperCase(java.util.Locale.US))
                            .apply();
                }
                @Override public void afterTextChanged(Editable e) { }
            });
            pcCard.addView(macInputs[i], params(-1, dp(48), 0, 0, 0, dp(10)));

            LinearLayout pcShutdownRow = new LinearLayout(this);
            pcShutdownRow.setOrientation(LinearLayout.HORIZONTAL);
            pcShutdownRow.setGravity(Gravity.CENTER_VERTICAL);
            pcShutdownRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            shutdownButtons[i] = makeOutlinedIconButton("خاموش کردن", Color.rgb(174, 57, 62), R.drawable.ic_power);
            shutdownButtons[i].setTextSize(11);
            cancelShutdownButtons[i] = makeOutlinedIconButton("لغو خاموشی", Color.rgb(70, 91, 112), R.drawable.ic_logout);
            cancelShutdownButtons[i].setTextSize(11);
            boolean activeShutdownSlot = i < 2;
            shutdownButtons[i].setEnabled(false);
            shutdownButtons[i].setAlpha(activeShutdownSlot ? 0.48f : 0.35f);
            cancelShutdownButtons[i].setEnabled(false);
            cancelShutdownButtons[i].setAlpha(activeShutdownSlot ? 0.48f : 0.35f);
            shutdownButtons[i].setText(activeShutdownSlot ? "خاموش کردن" : "رزرو");
            cancelShutdownButtons[i].setText(activeShutdownSlot ? "لغو خاموشی" : "رزرو");
            shutdownButtons[i].setOnClickListener(v -> confirmShutdown(
                    index == 0 ? "کامپیوتر LENOVO" : "کامپیوتر HP",
                    index == 0 ? "SHUTDOWN2" : "SHUTDOWN3"));
            cancelShutdownButtons[i].setOnClickListener(v -> confirmCancelShutdown(
                    index == 0 ? "کامپیوتر LENOVO" : "کامپیوتر HP",
                    index == 0 ? "CANCEL2" : "CANCEL3"));
            if (!activeShutdownSlot) {
                shutdownButtons[i].setEnabled(false);
                cancelShutdownButtons[i].setEnabled(false);
            }
            pcShutdownRow.addView(shutdownButtons[i], new LinearLayout.LayoutParams(0, dp(43), 1f));
            LinearLayout.LayoutParams pcCancelParams = new LinearLayout.LayoutParams(0, dp(43), 1f);
            pcCancelParams.setMargins(dp(8), 0, 0, 0);
            pcShutdownRow.addView(cancelShutdownButtons[i], pcCancelParams);
            pcCard.addView(pcShutdownRow, params(-1, -2, 0, 0, 0, 0));
            root.addView(pcCard, params(-1, -2, 0, 0, 0, dp(10)));
        }

        // Dedicated physical power action for the Lenovo computer servo.
        LinearLayout powerCard = makeSurfaceCard(19, 14);
        LinearLayout powerRow = new LinearLayout(this);
        powerRow.setOrientation(LinearLayout.HORIZONTAL);
        powerRow.setGravity(Gravity.CENTER_VERTICAL);
        powerRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ImageView powerIcon = iconBadge(R.drawable.ic_power, Color.rgb(28, 139, 97), Color.rgb(232, 247, 239), 47);
        powerRow.addView(powerIcon, new LinearLayout.LayoutParams(dp(47), dp(47)));
        LinearLayout powerTexts = new LinearLayout(this);
        powerTexts.setOrientation(LinearLayout.VERTICAL);
        powerTexts.setPadding(0, 0, dp(11), 0);
        powerTexts.addView(textView("پاور فیزیکی لپ‌تاپ LENOVO", 14, ink, true));
        powerTexts.addView(textView("LENOVO-LAPTOP.local  •  192.168.1.102  •  سرووموتور", 10, muted, false),
                params(-1, -2, 0, dp(4), 0, 0));
        powerRow.addView(powerTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        powerButton = makeIconButton("POWER", Color.rgb(26, 132, 91), R.drawable.ic_power);
        powerButton.setTextSize(12);
        powerButton.setEnabled(false);
        powerButton.setAlpha(0.48f);
        powerButton.setOnClickListener(v -> sendCommand("POWER"));
        powerRow.addView(powerButton, new LinearLayout.LayoutParams(dp(112), dp(46)));
        powerCard.addView(powerRow);

        LinearLayout laptopShutdownRow = new LinearLayout(this);
        laptopShutdownRow.setOrientation(LinearLayout.HORIZONTAL);
        laptopShutdownRow.setGravity(Gravity.CENTER_VERTICAL);
        laptopShutdownRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        laptopShutdownButton = makeOutlinedIconButton("خاموش کردن ویندوز", Color.rgb(174, 57, 62), R.drawable.ic_power);
        laptopShutdownButton.setTextSize(11);
        laptopCancelShutdownButton = makeOutlinedIconButton("لغو خاموشی", Color.rgb(70, 91, 112), R.drawable.ic_logout);
        laptopCancelShutdownButton.setTextSize(11);
        laptopShutdownButton.setEnabled(false);
        laptopShutdownButton.setAlpha(0.48f);
        laptopCancelShutdownButton.setEnabled(false);
        laptopCancelShutdownButton.setAlpha(0.48f);
        laptopShutdownButton.setOnClickListener(v -> confirmShutdown("لپ‌تاپ LENOVO", "SHUTDOWN1"));
        laptopCancelShutdownButton.setOnClickListener(v -> confirmCancelShutdown("لپ‌تاپ LENOVO", "CANCEL1"));
        laptopShutdownRow.addView(laptopShutdownButton, new LinearLayout.LayoutParams(0, dp(43), 1f));
        LinearLayout.LayoutParams laptopCancelParams = new LinearLayout.LayoutParams(0, dp(43), 1f);
        laptopCancelParams.setMargins(dp(8), 0, 0, 0);
        laptopShutdownRow.addView(laptopCancelShutdownButton, laptopCancelParams);
        powerCard.addView(laptopShutdownRow, params(-1, -2, 0, dp(11), 0, 0));
        root.addView(powerCard, params(-1, -2, 0, 0, 0, dp(17)));

        // PIR sensor status panel.
        LinearLayout motionOuter = new LinearLayout(this);
        motionOuter.setOrientation(LinearLayout.VERTICAL);
        motionOuter.setPadding(dp(14), dp(13), dp(14), dp(13));
        motionOuter.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        motionOuter.setBackground(makeRounded(Color.WHITE, dp(21), border));
        motionOuter.setElevation(dp(2));

        LinearLayout motionHeader = new LinearLayout(this);
        motionHeader.setOrientation(LinearLayout.HORIZONTAL);
        motionHeader.setGravity(Gravity.CENTER_VERTICAL);
        motionHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ImageView motionHeaderIcon = iconBadge(R.drawable.ic_motion, Color.rgb(36, 105, 165), Color.rgb(235, 243, 250), 42);
        motionHeader.addView(motionHeaderIcon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout motionHeaderTexts = new LinearLayout(this);
        motionHeaderTexts.setOrientation(LinearLayout.VERTICAL);
        motionHeaderTexts.setPadding(0, 0, dp(10), 0);
        motionHeaderTexts.addView(textView("پایش هوشمند حرکت", 15, ink, true));
        motionHeaderTexts.addView(textView("سنسور حرکتی PIR • همگام با روبیکا", 10, muted, false),
                params(-1, -2, 0, dp(3), 0, 0));
        motionHeader.addView(motionHeaderTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        motionOuter.addView(motionHeader, params(-1, -2, 0, 0, 0, dp(11)));

        motionCard = new LinearLayout(this);
        motionCard.setOrientation(LinearLayout.HORIZONTAL);
        motionCard.setGravity(Gravity.CENTER_VERTICAL);
        motionCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        motionCard.setPadding(dp(13), dp(11), dp(13), dp(11));
        motionCard.setBackground(makeRounded(Color.rgb(239, 243, 248), dp(16), Color.rgb(221, 229, 238)));

        motionIcon = new ImageView(this);
        motionIcon.setImageResource(R.drawable.ic_motion);
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        motionCard.addView(motionIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout motionTexts = new LinearLayout(this);
        motionTexts.setOrientation(LinearLayout.VERTICAL);
        motionTexts.setGravity(Gravity.CENTER_VERTICAL);
        motionTexts.setPadding(0, 0, dp(10), 0);
        motionTitle = textView("تشخیص حرکت (PIR)", 14, ink, true);
        motionTexts.addView(motionTitle, params(-1, -2, 0, 0, 0, dp(4)));
        motionDetail = textView("در انتظار وضعیت سنسور...", 11, muted, false);
        motionDetail.setMaxLines(2);
        motionTexts.addView(motionDetail, params(-1, -2, 0, 0, 0, 0));
        motionCard.addView(motionTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        motionOuter.addView(motionCard, params(-1, -2, 0, 0, 0, dp(9)));

        LinearLayout alarmControls = new LinearLayout(this);
        alarmControls.setOrientation(LinearLayout.HORIZONTAL);
        alarmControls.setGravity(Gravity.CENTER_VERTICAL);
        alarmControls.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        alarmToggle = new CheckBox(this);
        alarmToggle.setText("پخش زنگ هشدار هنگام تشخیص حرکت");
        alarmToggle.setTextSize(12);
        alarmToggle.setTextColor(ink);
        alarmToggle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        alarmToggle.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(36, 105, 165)));
        alarmToggle.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        alarmToggle.setChecked(getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("motion_alarm_enabled", true));
        alarmToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("motion_alarm_enabled", isChecked).apply();
            sendAlarmPreference(isChecked);
            status.setText(isChecked
                    ? "زنگ هشدار حرکت فعال شد."
                    : "صدای هشدار غیرفعال شد؛ اعلان حرکت همچنان نمایش داده می‌شود.");
        });
        alarmControls.addView(alarmToggle, new LinearLayout.LayoutParams(0, dp(48), 1f));

        stopAlarmButton = makeOutlinedIconButton("قطع صدا", Color.rgb(174, 57, 62), R.drawable.ic_alarm);
        stopAlarmButton.setTextSize(11);
        stopAlarmButton.setVisibility(View.GONE);
        stopAlarmButton.setOnClickListener(v -> {
            Intent alarmIntent = new Intent(this, RubikaSyncService.class);
            alarmIntent.setAction(RubikaSyncService.ACTION_STOP_ALARM);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(alarmIntent);
            else startService(alarmIntent);
            status.setText("صدای هشدار متوقف شد؛ پایش حرکت ادامه دارد.");
        });
        alarmControls.addView(stopAlarmButton, new LinearLayout.LayoutParams(dp(104), dp(42)));
        motionOuter.addView(alarmControls, params(-1, -2, 0, 0, 0, 0));

        root.addView(motionOuter, params(-1, -2, 0, 0, 0, dp(14)));
        setMotionWaiting("سرویس پایش پس‌زمینه پس از اتصال روشن می‌شود.");

        // Operation status panel.
        LinearLayout statusCard = makeSurfaceCard(17, 13);
        LinearLayout statusHeader = new LinearLayout(this);
        statusHeader.setOrientation(LinearLayout.HORIZONTAL);
        statusHeader.setGravity(Gravity.CENTER_VERTICAL);
        statusHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ImageView statusIcon = iconBadge(R.drawable.ic_link, Color.rgb(93, 105, 127), Color.rgb(241, 244, 248), 34);
        statusHeader.addView(statusIcon, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView statusCaption = textView("گزارش وضعیت", 13, ink, true);
        statusCaption.setPadding(0, 0, dp(9), 0);
        statusHeader.addView(statusCaption);
        statusCard.addView(statusHeader, params(-1, -2, 0, 0, 0, dp(8)));

        status = textView("شماره روبیکا و شناسه یا نام‌کاربری ربات را وارد کن.", 12,
                Color.rgb(65, 81, 101), false);
        status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        status.setLineSpacing(dp(2), 1f);
        status.setPadding(dp(12), dp(11), dp(12), dp(11));
        status.setBackground(makeRounded(Color.rgb(246, 248, 251), dp(13), Color.rgb(231, 236, 243)));
        statusCard.addView(status, params(-1, -2, 0, 0, 0, 0));
        root.addView(statusCard, params(-1, -2, 0, 0, 0, dp(12)));

        LinearLayout noteCard = new LinearLayout(this);
        noteCard.setOrientation(LinearLayout.HORIZONTAL);
        noteCard.setGravity(Gravity.CENTER_VERTICAL);
        noteCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        noteCard.setPadding(dp(13), dp(12), dp(13), dp(12));
        noteCard.setBackground(makeRounded(Color.rgb(255, 249, 235), dp(16), Color.rgb(245, 230, 199)));
        TextView noteIcon = textView("i", 16, Color.rgb(157, 111, 34), true);
        noteIcon.setGravity(Gravity.CENTER);
        GradientDrawable noteIconBg = new GradientDrawable();
        noteIconBg.setShape(GradientDrawable.OVAL);
        noteIconBg.setColor(Color.rgb(250, 235, 205));
        noteIcon.setBackground(noteIconBg);
        noteCard.addView(noteIcon, new LinearLayout.LayoutParams(dp(29), dp(29)));
        TextView note = textView("برای پایش در پس‌زمینه، اجرای خودکار را مجاز و محدودیت باتری را روی «بدون محدودیت» بگذار. برای توقف پایش از خروج حساب استفاده کن.",
                10, Color.rgb(119, 88, 42), false);
        note.setLineSpacing(dp(2), 1f);
        note.setPadding(0, 0, dp(10), 0);
        noteCard.addView(note, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(noteCard, params(-1, -2, 0, 0, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(bg);
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
    }

    private void addNetworkStatusRow(LinearLayout parent, int index, String title, String detail, int iconRes, int accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ImageView icon = iconBadge(iconRes, accent, blend(accent, Color.WHITE, 0.90f), 40);
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(0, 0, dp(10), 0);
        labels.addView(textView(title, 13, Color.rgb(29, 48, 69), true));
        TextView detailView = textView(detail, 9, Color.rgb(111, 126, 144), false);
        detailView.setTextDirection(View.TEXT_DIRECTION_LTR);
        labels.addView(detailView, params(-1, -2, 0, dp(3), 0, 0));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView state = textView("در انتظار Ping", 10, Color.rgb(105, 121, 140), true);
        state.setGravity(Gravity.CENTER);
        state.setPadding(dp(9), dp(6), dp(9), dp(6));
        state.setBackground(makeRounded(Color.rgb(239, 243, 248), dp(20), Color.rgb(220, 228, 237)));
        networkStatusViews[index] = state;
        row.addView(state, new LinearLayout.LayoutParams(-2, dp(32)));
        parent.addView(row, params(-1, -2, 0, dp(4), 0, dp(4)));
    }

    private void addNetworkStatusDivider(LinearLayout parent) {
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(235, 239, 244));
        parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void restoreNetworkStatuses() {
        if (networkStatusViews[0] == null) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String[] ids = {"LAPTOP_LENOVO", "LENOVO_PC", "HP_PC"};
        for (int i = 0; i < ids.length; i++) {
            String state = prefs.getString("pc_state_" + ids[i], "UNKNOWN");
            applyNetworkStatus(i, state);
        }
    }

    private void applyNetworkStatus(int index, String state) {
        if (index < 0 || index >= networkStatusViews.length || networkStatusViews[index] == null) return;
        TextView view = networkStatusViews[index];
        int textColor;
        int fill;
        int stroke;
        String label;
        if ("ONLINE".equalsIgnoreCase(state)) {
            label = "آنلاین";
            textColor = Color.rgb(24, 126, 83);
            fill = Color.rgb(231, 247, 239);
            stroke = Color.rgb(190, 226, 205);
        } else if ("OFFLINE".equalsIgnoreCase(state)) {
            label = "آفلاین";
            textColor = Color.rgb(174, 66, 60);
            fill = Color.rgb(255, 239, 237);
            stroke = Color.rgb(241, 202, 198);
        } else {
            label = "در انتظار Ping";
            textColor = Color.rgb(105, 121, 140);
            fill = Color.rgb(239, 243, 248);
            stroke = Color.rgb(220, 228, 237);
        }
        view.setText(label);
        view.setTextColor(textColor);
        view.setBackground(makeRounded(fill, dp(20), stroke));
    }

    private TextView textView(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setIncludeFontPadding(true);
        return view;
    }

    private LinearLayout makeSurfaceCard(int radiusDp, int paddingDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp));
        card.setBackground(makeRounded(Color.WHITE, dp(radiusDp), Color.rgb(228, 235, 243)));
        card.setElevation(dp(2));
        return card;
    }

    private GradientDrawable makeRounded(int fillColor, int radiusPx, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(radiusPx);
        if (strokeColor != Color.TRANSPARENT) drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private ImageView iconBadge(int iconRes, int iconColor, int fillColor, int sizeDp) {
        ImageView image = new ImageView(this);
        image.setImageResource(iconRes);
        image.setColorFilter(iconColor);
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        GradientDrawable badge = new GradientDrawable();
        badge.setShape(GradientDrawable.OVAL);
        badge.setColor(fillColor);
        image.setBackground(badge);
        int inset = sizeDp > 44 ? 11 : 9;
        image.setPadding(dp(inset), dp(inset), dp(inset), dp(inset));
        return image;
    }

    private TextView makePill(String value, int textColor, int backgroundColor) {
        TextView pill = textView(value, 10, textColor, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(11), 0, dp(11), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(backgroundColor);
        shape.setCornerRadius(dp(30));
        shape.setStroke(dp(1), 0x33FFFFFF);
        pill.setBackground(shape);
        return pill;
    }

    private LinearLayout sectionHeading(String title, String subtitle, int iconRes) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ImageView icon = iconBadge(iconRes, Color.rgb(43, 105, 150), Color.rgb(230, 240, 248), 39);
        row.addView(icon, new LinearLayout.LayoutParams(dp(39), dp(39)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(0, 0, dp(10), 0);
        texts.addView(textView(title, 15, Color.rgb(29, 48, 69), true));
        texts.addView(textView(subtitle, 10, Color.rgb(111, 126, 144), false),
                params(-1, -2, 0, dp(3), 0, 0));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    private EditText makeInput(String hint, int inputType) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(13);
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setTextColor(Color.rgb(28, 41, 59));
        edit.setHintTextColor(Color.rgb(130, 140, 153));
        edit.setPadding(dp(15), 0, dp(15), 0);
        edit.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(13));
        bg.setStroke(dp(1), Color.rgb(220, 228, 237));
        edit.setBackground(bg);
        edit.setSelectAllOnFocus(false);
        edit.setBackgroundTintList(null);
        return edit;
    }

    private Button makeIconButton(String text, int color, int iconRes) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        button.setPadding(dp(18), 0, dp(18), 0);

        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{color, blend(color, Color.BLACK, 0.12f)});
        shape.setCornerRadius(dp(15));
        shape.setStroke(dp(1), blend(color, Color.WHITE, 0.20f));
        android.graphics.drawable.RippleDrawable ripple = new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), shape, null);
        button.setBackground(ripple);
        button.setElevation(dp(2));
        button.setMinHeight(0);
        button.setMinimumHeight(0);

        android.graphics.drawable.Drawable icon = getDrawable(iconRes).mutate();
        icon.setTint(Color.WHITE);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(11));
        return button;
    }

    private Button makeOutlinedIconButton(String text, int color, int iconRes) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(12);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(color);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        button.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.rgb(255, 242, 242));
        shape.setCornerRadius(dp(13));
        shape.setStroke(dp(1), Color.rgb(239, 198, 198));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22AE393E), shape, null));
        android.graphics.drawable.Drawable icon = getDrawable(iconRes).mutate();
        icon.setTint(color);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(9));
        return button;
    }

    private int blend(int base, int overlay, float amount) {
        float inverse = 1f - amount;
        int r = Math.round(Color.red(base) * inverse + Color.red(overlay) * amount);
        int g = Math.round(Color.green(base) * inverse + Color.green(overlay) * amount);
        int b = Math.round(Color.blue(base) * inverse + Color.blue(overlay) * amount);
        return Color.rgb(r, g, b);
    }

    private void sendAlarmPreference(boolean enabled) {
        // Persist the choice even while logged out; the service reads it on the next PIR event.
        if (!connected) return;
        Intent intent = new Intent(this, RubikaSyncService.class);
        intent.setAction(RubikaSyncService.ACTION_SET_ALARM_ENABLED);
        intent.putExtra(RubikaSyncService.EXTRA_ENABLED, enabled);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
        else startService(intent);
    }

    private void beginLogin() {
        String phone = phoneInput.getText().toString().trim();
        String target = targetInput.getText().toString().trim();
        if (phone.isEmpty() || target.isEmpty()) {
            status.setText("شماره موبایل و شناسه یا نام‌کاربری ربات را وارد کن.");
            return;
        }
        if (!phone.startsWith("+")) {
            status.setText("شماره را با کد کشور وارد کن؛ برای ایران با +98 شروع شود.");
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("phone", phone)
                .putString("target", target)
                .apply();
        connected = false;
        setButtonsEnabled(false);
        status.setText("در حال شروع سرویس اتصال زنده روبیکا...");
        startSyncService(RubikaSyncService.ACTION_CONNECT, phone, target, null, null);
    }

    private void startSyncService(String action, String phone, String target, String code, String command) {
        Intent intent = new Intent(this, RubikaSyncService.class);
        intent.setAction(action);
        if (phone != null) intent.putExtra(RubikaSyncService.EXTRA_PHONE, phone);
        if (target != null) intent.putExtra(RubikaSyncService.EXTRA_TARGET, target);
        if (code != null) intent.putExtra(RubikaSyncService.EXTRA_CODE, code);
        if (command != null) intent.putExtra(RubikaSyncService.EXTRA_COMMAND, command);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
        else startService(intent);
    }

    private void handleServiceEvent(String event) {
        if ("LOGOUT_OK".equals(event)) {
            connected = false;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply();
            phoneInput.setText("");
            targetInput.setText("");
            logoutButton.setVisibility(View.GONE);
            connectButton.setText("ورود اولیه / اتصال زنده روبیکا");
            setButtonsEnabled(false);
            setMotionWaiting("برای شروع پایش، دوباره به حساب روبیکا متصل شو.");
            status.setText("از حساب روبیکا خارج شدی؛ نشست ذخیره‌شده پاک شد.");
        } else if (event.startsWith("LOGOUT_WARNING|")) {
            status.setText(event.substring("LOGOUT_WARNING|".length()));
        } else if (event.startsWith("PROMPT|")) {
            showVerificationPrompt(event.substring("PROMPT|".length()));
        } else if ("SESSION_RESTORE".equals(event)) {
            status.setText("نشست قبلی پیدا شد؛ در حال اتصال مجدد بدون کد ورود...");
        } else if ("SESSION_FIRST_LOGIN".equals(event)) {
            status.setText("ورود اولیه است؛ کد روبیکا فقط همین بار لازم است.");
        } else if ("LOGIN_WORKING".equals(event)) {
            status.setText("در حال اتصال حساب و ایجاد کانال زنده روبیکا...");
        } else if ("LOGIN_OK".equals(event)) {
            connected = true;
            connectButton.setText("اتصال زنده روبیکا فعال است");
            logoutButton.setVisibility(View.VISIBLE);
            setButtonsEnabled(true);
            status.setText("حساب متصل است؛ سرویس پایش پس‌زمینه فعال می‌شود.");
        } else if (event.startsWith("SESSION_SAVED|")) {
            status.setText("نشست ورود ذخیره شد؛ دفعه بعد کد ورود لازم نیست.");
        } else if (event.startsWith("SESSION_SAVE_WARNING|")) {
            status.setText(event.substring("SESSION_SAVE_WARNING|".length()));
        } else if ("SYNC_LISTENING".equals(event)) {
            status.setText("اتصال زنده روبیکا فعال است؛ پیام‌های PIR و وضعیت رایانه‌ها دریافت می‌شوند.");
        } else if (event.startsWith("PC_STATUS|")) {
            String[] parts = event.split("\\|", 3);
            if (parts.length == 3) {
                String deviceId = parts[1];
                String stateValue = parts[2];
                int index = "LAPTOP_LENOVO".equals(deviceId) ? 0
                        : "LENOVO_PC".equals(deviceId) ? 1
                        : "HP_PC".equals(deviceId) ? 2 : -1;
                if (index >= 0) applyNetworkStatus(index, stateValue);
                status.setText(("ONLINE".equals(stateValue) ? "دستگاه آنلاین شد: " : "دستگاه آفلاین شد: ") + deviceLabel(deviceId));
            }
        } else if (event.startsWith("PC_POWER|")) {
            String[] parts = event.split("\\|", 4);
            if (parts.length >= 3) {
                String deviceId = parts[1];
                String action = parts[2];
                String label = deviceLabel(deviceId);
                if ("SHUTDOWN_SCHEDULED".equals(action)) {
                    status.setText("فرمان خاموشی برای " + label + " پذیرفته شد؛ ۳۰ ثانیه فرصت ذخیره اطلاعات داری.");
                } else if ("SHUTDOWN_CANCELLED".equals(action)) {
                    status.setText("فرمان لغو خاموشی برای " + label + " ارسال شد.");
                } else {
                    String detail = parts.length >= 4 ? parts[3] : "خطای نامشخص";
                    status.setText("خطای سرویس خاموشی " + label + ": " + detail);
                }
            }
        } else if (event.startsWith("MOTION_DEBUG|")) {
            String detail = event.substring("MOTION_DEBUG|".length());
            motionDetail.setText(detail);
            status.setText(detail);
        } else if ("MOTION_ON".equals(event)) {
            setMotionState(true);
            restoreMotionState();
            status.setText("هشدار جدید حرکت از روبیکا دریافت شد.");
        } else if ("MOTION_OFF".equals(event)) {
            setMotionState(false);
            restoreMotionState();
            status.setText("پیام پایان حرکت از روبیکا دریافت شد؛ صدای هشدار قطع شد.");
        } else if ("ALARM_PLAYING".equals(event)) {
            status.setText("زنگ هشدار حرکت در حال پخش است.");
        } else if ("ALARM_STOPPED".equals(event)) {
            status.setText("صدای هشدار متوقف شد.");
        } else if ("ALARM_DISABLED".equals(event)) {
            status.setText("صدای هشدار غیرفعال است؛ اعلان حرکت فعال می‌ماند.");
        } else if (event.startsWith("ALARM_ERROR|")) {
            status.setText(event.substring("ALARM_ERROR|".length()));
        } else if ("MOTION_WAIT".equals(event)) {
            setMotionWaiting("سنسور PIR در حال آماده‌سازی است.");
        } else if (event.startsWith("MOTION_ERROR|")) {
            motionDetail.setText("پایش زنده: " + event.substring("MOTION_ERROR|".length()));
            status.setText("سرویس روبیکا در حال بازیابی اتصال است.");
        } else if (event.startsWith("COMMAND_RESULT|")) {
            String[] parts = event.split("\\|", 3);
            String command = parts.length > 1 ? parts[1] : "";
            String error = parts.length > 2 ? parts[2] : "";
            if (error.isEmpty()) status.setText("فرمان " + command + " از حساب شخصی ارسال شد.");
            else status.setText("خطا در ارسال فرمان: " + error);
            setButtonsEnabled(connected);
        } else if (event.startsWith("LOGIN_ERROR|")) {
            connected = false;
            connectButton.setText("تلاش دوباره برای اتصال");
            logoutButton.setVisibility(getSharedPreferences(PREFS, MODE_PRIVATE).getString("phone", "").isEmpty() ? View.GONE : View.VISIBLE);
            setButtonsEnabled(false);
            status.setText("خطای ورود: " + event.substring("LOGIN_ERROR|".length()));
            setMotionWaiting("برای فعال‌شدن پایش، حساب روبیکا را متصل کن.");
        }
    }

    private String deviceLabel(String id) {
        if ("LAPTOP_LENOVO".equals(id)) return "لپ‌تاپ LENOVO";
        if ("LENOVO_PC".equals(id)) return "کامپیوتر LENOVO";
        if ("HP_PC".equals(id)) return "کامپیوتر HP";
        return id;
    }

    private void setButtonsEnabled(boolean enabled) {
        for (int i = 0; i < wolButtons.length; i++) {
            Button button = wolButtons[i];
            if (button != null) {
                boolean activeSlot = i < 2;
                button.setEnabled(enabled && activeSlot);
                button.setAlpha(enabled && activeSlot ? 1f : 0.48f);
            }
        }
        powerButton.setEnabled(enabled);
        powerButton.setAlpha(enabled ? 1f : 0.48f);
        if (laptopShutdownButton != null) {
            laptopShutdownButton.setEnabled(enabled);
            laptopShutdownButton.setAlpha(enabled ? 1f : 0.48f);
        }
        if (laptopCancelShutdownButton != null) {
            laptopCancelShutdownButton.setEnabled(enabled);
            laptopCancelShutdownButton.setAlpha(enabled ? 1f : 0.48f);
        }
        for (int i = 0; i < shutdownButtons.length; i++) {
            boolean activeSlot = i < 2;
            if (shutdownButtons[i] != null) {
                shutdownButtons[i].setEnabled(enabled && activeSlot);
                shutdownButtons[i].setAlpha(enabled && activeSlot ? 1f : 0.48f);
            }
            if (cancelShutdownButtons[i] != null) {
                cancelShutdownButtons[i].setEnabled(enabled && activeSlot);
                cancelShutdownButtons[i].setAlpha(enabled && activeSlot ? 1f : 0.48f);
            }
        }
        connectButton.setEnabled(true);
    }

    private void showVerificationPrompt(String hint) {
        if (promptVisible || isFinishing()) return;
        promptVisible = true;
        boolean password = hint.toLowerCase().contains("password") || hint.contains("رمز");
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(password ? "رمز دومرحله‌ای روبیکا" : "کد تأیید روبیکا");
        new AlertDialog.Builder(this)
                .setTitle(password ? "تأیید دومرحله‌ای" : "کد ورود روبیکا")
                .setMessage("کد را فقط در همین برنامه وارد کن.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("تأیید", (dialog, which) -> {
                    promptVisible = false;
                    startSyncService(RubikaSyncService.ACTION_SUBMIT_CODE, null, null, input.getText().toString(), null);
                })
                .setNegativeButton("لغو", (dialog, which) -> {
                    promptVisible = false;
                    startSyncService(RubikaSyncService.ACTION_SUBMIT_CODE, null, null, "", null);
                })
                .setOnDismissListener(dialog -> promptVisible = false)
                .show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("خروج از حساب روبیکا")
                .setMessage("با خروج، نشست ذخیره‌شده روبیکا از این گوشی پاک می‌شود و برای اتصال بعدی باید دوباره کد ورود را دریافت کنی. ادامه می‌دهی؟")
                .setNegativeButton("انصراف", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("خروج از حساب", (dialog, which) -> {
                    status.setText("در حال خروج امن از حساب روبیکا...");
                    setButtonsEnabled(false);
                    startSyncService(RubikaSyncService.ACTION_LOGOUT, null, null, null, null);
                })
                .show();
    }

    private void confirmShutdown(String deviceName, String command) {
        new AlertDialog.Builder(this)
                .setTitle("خاموش کردن " + deviceName)
                .setMessage("فرمان خاموشی با تأخیر ۳۰ ثانیه ارسال می‌شود. قبل از ادامه، فایل‌های باز را ذخیره کن.")
                .setNegativeButton("انصراف", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("تأیید خاموشی", (dialog, which) -> sendCommand(command))
                .show();
    }

    private void confirmCancelShutdown(String deviceName, String command) {
        new AlertDialog.Builder(this)
                .setTitle("لغو خاموشی " + deviceName)
                .setMessage("درخواست لغو خاموشیِ در حال انتظار به کامپیوتر ارسال شود؟")
                .setNegativeButton("انصراف", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("لغو خاموشی", (dialog, which) -> sendCommand(command))
                .show();
    }

    private void sendWolCommand(int index) {
        if (index < 0 || index >= 2) {
            status.setText("جایگاه کامپیوتر چهارم برای آینده رزرو شده است.");
            return;
        }
        if (!connected) {
            status.setText("اتصال زنده روبیکا برقرار نیست.");
            return;
        }
        String mac = macInputs[index].getText().toString().trim().toUpperCase(java.util.Locale.US);
        if (!mac.matches("(?i)^([0-9A-F]{2}[:-]){5}[0-9A-F]{2}$")) {
            String[] names = {"LENOVO", "HP", "اضافه"};
            status.setText("آدرس MAC کامپیوتر " + names[index] + " را به شکل AA:BB:CC:DD:EE:FF وارد کن.");
            macInputs[index].requestFocus();
            return;
        }
        // Wemos command names: Lenovo=WOL, HP=WOL2, Additional=WOL3.
        String command = (index == 0 ? "WOL" : index == 1 ? "WOL2" : "WOL3") + " " + mac;
        sendCommand(command);
    }

    private void sendCommand(String command) {
        if (!connected) {
            status.setText("اتصال زنده روبیکا برقرار نیست.");
            return;
        }
        setButtonsEnabled(false);
        status.setText("در حال ارسال " + command + " از حساب شخصی...");
        startSyncService(RubikaSyncService.ACTION_SEND_COMMAND, null, null, null, command);
    }

    private void restoreMotionState() {
        if (motionTitle == null) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String state = prefs.getString("motion_state", "UNKNOWN");
        if ("ON".equals(state)) setMotionState(true);
        else if ("OFF".equals(state)) setMotionState(false);
        else setMotionWaiting("در انتظار وضعیت سنسور از اتصال زنده روبیکا...");
        String lastText = prefs.getString("motion_last_text", "");
        long lastAt = prefs.getLong("motion_last_at", 0L);
        if (!lastText.isEmpty()) {
            String time = lastAt > 0
                    ? new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date(lastAt))
                    : "";
            motionDetail.setText(time.isEmpty() ? lastText : lastText + "  •  " + time);
        }
    }

    private void setMotionWaiting(String detail) {
        if (motionTitle == null || motionDetail == null || motionIcon == null || motionCard == null) return;
        motionTitle.setText("تشخیص حرکت (PIR)");
        motionDetail.setText(detail);
        if (stopAlarmButton != null) stopAlarmButton.setVisibility(View.GONE);
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(238, 242, 247));
        bg.setCornerRadius(dp(15));
        bg.setStroke(dp(1), Color.rgb(220, 226, 234));
        motionCard.setBackground(bg);
    }

    private void setMotionState(boolean detected) {
        if (stopAlarmButton != null) stopAlarmButton.setVisibility(detected ? View.VISIBLE : View.GONE);
        motionTitle.setText(detected ? "حرکت تشخیص داده شد" : "محیط آرام است");
        motionDetail.setText(detected
                ? "هشدار زنده از Wemos و روبیکا دریافت شد."
                : "اتصال زنده برقرار است؛ حرکتی گزارش نمی‌شود.");
        int accent = detected ? Color.rgb(204, 64, 55) : Color.rgb(35, 137, 98);
        motionIcon.setColorFilter(accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(detected ? Color.rgb(255, 235, 232) : Color.rgb(231, 246, 239));
        bg.setCornerRadius(dp(15));
        bg.setStroke(dp(1), detected ? Color.rgb(242, 196, 190) : Color.rgb(190, 225, 207));
        motionCard.setBackground(bg);
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
