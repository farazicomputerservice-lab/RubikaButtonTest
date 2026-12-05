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
    private final EditText[] macInputs = new EditText[3];
    private Button powerButton;
    private LinearLayout motionCard;
    private ImageView motionIcon;
    private TextView motionTitle;
    private TextView motionDetail;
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
        buildUi();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        phoneInput.setText(prefs.getString("phone", ""));
        targetInput.setText(prefs.getString("target", ""));
        logoutButton.setVisibility(prefs.getString("phone", "").isEmpty() ? View.GONE : View.VISIBLE);
        restoreMotionState();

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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(18), dp(18), dp(18), dp(24));
        root.setBackgroundColor(Color.rgb(243, 247, 252));

        // Branded header card
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setPadding(dp(18), dp(20), dp(18), dp(20));
        GradientDrawable headerBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(24, 47, 78), Color.rgb(35, 83, 129)});
        headerBg.setCornerRadius(dp(24));
        header.setBackground(headerBg);
        header.setElevation(dp(4));

        ImageView brandIcon = new ImageView(this);
        brandIcon.setImageResource(R.drawable.ic_network);
        brandIcon.setColorFilter(Color.WHITE);
        brandIcon.setContentDescription("شبکه کامپیوترها");
        GradientDrawable iconCircle = new GradientDrawable();
        iconCircle.setShape(GradientDrawable.OVAL);
        iconCircle.setColor(0x2AFFFFFF);
        iconCircle.setStroke(dp(1), 0x55FFFFFF);
        brandIcon.setBackground(iconCircle);
        brandIcon.setPadding(dp(12), dp(12), dp(12), dp(12));
        header.addView(brandIcon, new LinearLayout.LayoutParams(dp(62), dp(62)));

        LinearLayout headerTexts = new LinearLayout(this);
        headerTexts.setOrientation(LinearLayout.VERTICAL);
        headerTexts.setPadding(0, 0, dp(14), 0);
        TextView title = new TextView(this);
        title.setText("روشن کردن شبکه‌های کامپیوتری");
        title.setTextColor(Color.WHITE);
        title.setTextSize(25);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headerTexts.addView(title, params(-1, -2, 0, 0, 0, dp(5)));

        TextView subtitle = new TextView(this);
        subtitle.setText("مدیریت سه رایانه و پایش زنده با روبیکا");
        subtitle.setTextColor(0xFFD9E7F5);
        subtitle.setTextSize(13);
        headerTexts.addView(subtitle, params(-1, -2, 0, 0, 0, 0));
        header.addView(headerTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(header, params(-1, -2, 0, 0, 0, dp(20)));

        TextView accountLabel = new TextView(this);
        accountLabel.setText("اتصال به حساب روبیکا");
        accountLabel.setTextColor(Color.rgb(39, 57, 79));
        accountLabel.setTextSize(15);
        accountLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(accountLabel, params(-1, -2, dp(3), 0, 0, dp(9)));

        phoneInput = makeInput("شماره موبایل روبیکا با کد کشور، مثل +98912...", InputType.TYPE_CLASS_PHONE);
        root.addView(phoneInput, params(-1, dp(56), 0, 0, 0, dp(10)));

        targetInput = makeInput("شناسه ربات با b0... یا نام‌کاربری @bot", InputType.TYPE_CLASS_TEXT);
        root.addView(targetInput, params(-1, dp(56), 0, 0, 0, dp(12)));

        connectButton = makeIconButton("اتصال زنده روبیکا", Color.rgb(58, 76, 105), R.drawable.ic_link);
        connectButton.setOnClickListener(v -> beginLogin());
        root.addView(connectButton, params(-1, dp(56), 0, 0, 0, dp(9)));

        logoutButton = makeOutlinedIconButton("خروج از حساب روبیکا", Color.rgb(174, 57, 62), R.drawable.ic_logout);
        logoutButton.setVisibility(View.GONE);
        logoutButton.setOnClickListener(v -> confirmLogout());
        root.addView(logoutButton, params(-1, dp(48), 0, 0, 0, dp(22)));

        TextView commandsLabel = new TextView(this);
        commandsLabel.setText("کامپیوترهای شبکه  •  Wake-on-LAN");
        commandsLabel.setTextColor(Color.rgb(39, 57, 79));
        commandsLabel.setTextSize(15);
        commandsLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(commandsLabel, params(-1, -2, dp(3), 0, 0, dp(10)));

        // Three configurable Wake-on-LAN targets. MAC addresses are saved on this phone.
        final String[] computerNames = {"لپ‌تاپ Lenovo", "کامپیوتر دوم", "کامپیوتر سوم"};
        final String[] macPreferenceKeys = {"mac_pc_1", "mac_pc_2", "mac_pc_3"};
        final String[] defaultMacs = {"6C:4B:90:24:AE:F2", "", ""};
        final int[] computerColors = {
                Color.rgb(27, 91, 151), Color.rgb(37, 112, 145), Color.rgb(74, 91, 155)
        };
        SharedPreferences devicePrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        for (int i = 0; i < 3; i++) {
            final int index = i;
            LinearLayout pcCard = new LinearLayout(this);
            pcCard.setOrientation(LinearLayout.VERTICAL);
            pcCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            pcCard.setPadding(dp(13), dp(11), dp(13), dp(13));
            GradientDrawable pcCardBg = new GradientDrawable();
            pcCardBg.setColor(Color.WHITE);
            pcCardBg.setCornerRadius(dp(17));
            pcCardBg.setStroke(dp(1), Color.rgb(222, 230, 239));
            pcCard.setBackground(pcCardBg);
            pcCard.setElevation(dp(2));

            TextView pcName = new TextView(this);
            pcName.setText(computerNames[i]);
            pcName.setTextSize(15);
            pcName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            pcName.setTextColor(Color.rgb(36, 53, 75));
            pcCard.addView(pcName, params(-1, -2, 0, 0, 0, dp(7)));

            macInputs[i] = makeInput("MAC مثل AA:BB:CC:DD:EE:FF", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            macInputs[i].setTextDirection(View.TEXT_DIRECTION_LTR);
            macInputs[i].setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            macInputs[i].setText(devicePrefs.getString(macPreferenceKeys[i], defaultMacs[i]));
            macInputs[i].addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(macPreferenceKeys[index], s.toString().trim().toUpperCase(java.util.Locale.US))
                            .apply();
                }
                @Override public void afterTextChanged(Editable e) { }
            });
            pcCard.addView(macInputs[i], params(-1, dp(49), 0, 0, 0, dp(9)));

            wolButtons[i] = makeIconButton("روشن کردن " + computerNames[i], computerColors[i], R.drawable.ic_bolt);
            wolButtons[i].setEnabled(false);
            wolButtons[i].setAlpha(0.48f);
            wolButtons[i].setOnClickListener(v -> sendWolCommand(index));
            pcCard.addView(wolButtons[i], params(-1, dp(56), 0, 0, 0, 0));
            root.addView(pcCard, params(-1, -2, 0, 0, 0, dp(11)));
        }

        powerButton = makeIconButton("فشار دکمه پاور لپ‌تاپ  •  POWER", Color.rgb(25, 119, 83), R.drawable.ic_power);
        powerButton.setEnabled(false);
        powerButton.setAlpha(0.48f);
        powerButton.setOnClickListener(v -> sendCommand("POWER"));
        root.addView(powerButton, params(-1, dp(66), 0, 0, 0, dp(20)));

        // PIR status card
        motionCard = new LinearLayout(this);
        motionCard.setOrientation(LinearLayout.HORIZONTAL);
        motionCard.setGravity(Gravity.CENTER_VERTICAL);
        motionCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        motionCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        motionIcon = new ImageView(this);
        motionIcon.setImageResource(R.drawable.ic_motion);
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        motionCard.addView(motionIcon, new LinearLayout.LayoutParams(dp(58), dp(58)));

        LinearLayout motionTexts = new LinearLayout(this);
        motionTexts.setOrientation(LinearLayout.VERTICAL);
        motionTexts.setGravity(Gravity.CENTER_VERTICAL);
        motionTexts.setPadding(dp(14), 0, dp(8), 0);
        motionTitle = new TextView(this);
        motionTitle.setText("پایش حرکت  (PIR)");
        motionTitle.setTextColor(Color.rgb(35, 49, 68));
        motionTitle.setTextSize(16);
        motionTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        motionTexts.addView(motionTitle, params(-1, -2, 0, 0, 0, dp(5)));
        motionDetail = new TextView(this);
        motionDetail.setText("در انتظار وضعیت سنسور...");
        motionDetail.setTextColor(Color.rgb(105, 116, 132));
        motionDetail.setTextSize(12);
        motionTexts.addView(motionDetail, params(-1, -2, 0, 0, 0, 0));
        motionCard.addView(motionTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(motionCard, params(-1, dp(94), 0, 0, 0, dp(15)));
        setMotionWaiting("سرویس پایش پس‌زمینه پس از اتصال روشن می‌شود.");

        status = new TextView(this);
        status.setText("شماره روبیکا و شناسه یا نام‌کاربری ربات را وارد کن.");
        status.setTextColor(Color.rgb(55, 70, 90));
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable statusBg = new GradientDrawable();
        statusBg.setColor(Color.WHITE);
        statusBg.setCornerRadius(dp(15));
        statusBg.setStroke(dp(1), Color.rgb(226, 232, 240));
        status.setBackground(statusBg);
        root.addView(status, params(-1, -2, 0, 0, 0, dp(14)));

        TextView note = new TextView(this);
        note.setText("نکته: پس از اتصال، پایش زنده روبیکا در پس‌زمینه فعال می‌ماند. در گوشی‌های شیائومی، اجرای خودکار را مجاز و محدودیت باتری را روی «بدون محدودیت» قرار بده. برای توقف پایش از خروج حساب استفاده کن.");
        note.setTextColor(Color.rgb(112, 79, 34));
        note.setTextSize(12);
        note.setLineSpacing(dp(2), 1f);
        note.setPadding(dp(15), dp(14), dp(15), dp(14));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(Color.rgb(255, 244, 222));
        noteBg.setCornerRadius(dp(17));
        noteBg.setStroke(dp(1), Color.rgb(247, 226, 188));
        note.setBackground(noteBg);
        root.addView(note, params(-1, -2, 0, 0, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(Color.rgb(243, 247, 252));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
    }

    private EditText makeInput(String hint, int inputType) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(14);
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setTextColor(Color.rgb(28, 41, 59));
        edit.setHintTextColor(Color.rgb(130, 140, 153));
        edit.setPadding(dp(16), 0, dp(16), 0);
        edit.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Color.rgb(215, 225, 237));
        edit.setBackground(bg);
        return edit;
    }

    private Button makeIconButton(String text, int color, int iconRes) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        button.setPadding(dp(18), 0, dp(18), 0);

        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{color, blend(color, Color.BLACK, 0.12f)});
        shape.setCornerRadius(dp(17));
        shape.setStroke(dp(1), blend(color, Color.WHITE, 0.20f));
        android.graphics.drawable.RippleDrawable ripple = new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), shape, null);
        button.setBackground(ripple);
        button.setElevation(dp(3));

        android.graphics.drawable.Drawable icon = getDrawable(iconRes).mutate();
        icon.setTint(Color.WHITE);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(11));
        return button;
    }

    private Button makeOutlinedIconButton(String text, int color, int iconRes) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(13);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(color);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        button.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.rgb(255, 242, 242));
        shape.setCornerRadius(dp(15));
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
            status.setText("اتصال زنده روبیکا فعال است؛ پیام‌های PIR پیوسته دریافت می‌شوند.");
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
            status.setText("پیام پایان حرکت از روبیکا دریافت شد.");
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

    private void setButtonsEnabled(boolean enabled) {
        for (Button button : wolButtons) {
            if (button != null) {
                button.setEnabled(enabled);
                button.setAlpha(enabled ? 1f : 0.48f);
            }
        }
        powerButton.setEnabled(enabled);
        powerButton.setAlpha(enabled ? 1f : 0.48f);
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

    private void sendWolCommand(int index) {
        if (index < 0 || index >= macInputs.length) return;
        if (!connected) {
            status.setText("اتصال زنده روبیکا برقرار نیست.");
            return;
        }
        String mac = macInputs[index].getText().toString().trim().toUpperCase(java.util.Locale.US);
        if (!mac.matches("(?i)^([0-9A-F]{2}[:-]){5}[0-9A-F]{2}$")) {
            status.setText("آدرس MAC کامپیوتر " + (index + 1) + " را به شکل AA:BB:CC:DD:EE:FF وارد کن.");
            macInputs[index].requestFocus();
            return;
        }
        sendCommand("WOL" + (index + 1) + "-" + mac);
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
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(238, 242, 247));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.rgb(220, 226, 234));
        motionCard.setBackground(bg);
    }

    private void setMotionState(boolean detected) {
        motionTitle.setText(detected ? "حرکت تشخیص داده شد" : "محیط آرام است");
        motionDetail.setText(detected
                ? "هشدار زنده از Wemos و روبیکا دریافت شد."
                : "اتصال زنده برقرار است؛ حرکتی گزارش نمی‌شود.");
        int accent = detected ? Color.rgb(204, 64, 55) : Color.rgb(35, 137, 98);
        motionIcon.setColorFilter(accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(detected ? Color.rgb(255, 235, 232) : Color.rgb(231, 246, 239));
        bg.setCornerRadius(dp(14));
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
