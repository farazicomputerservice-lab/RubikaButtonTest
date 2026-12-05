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
    private Button wolButton;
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
        root.setPadding(dp(22), dp(24), dp(22), dp(22));
        root.setBackgroundColor(Color.rgb(244, 247, 251));

        TextView title = new TextView(this);
        title.setText("کنترل لپ‌تاپ");
        title.setTextColor(Color.rgb(24, 38, 58));
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, params(-1, -2, 0, 0, 0, dp(5)));

        TextView subtitle = new TextView(this);
        subtitle.setText("اتصال زنده روبیکا برای کنترل و هشدار PIR");
        subtitle.setTextColor(Color.rgb(95, 108, 125));
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, params(-1, -2, 0, 0, 0, dp(18)));

        phoneInput = makeInput("شماره موبایل روبیکا با کد کشور، مثل +98912...", InputType.TYPE_CLASS_PHONE);
        root.addView(phoneInput, params(-1, dp(54), 0, 0, 0, dp(10)));

        targetInput = makeInput("شناسه ربات با b0... یا نام‌کاربری @bot", InputType.TYPE_CLASS_TEXT);
        root.addView(targetInput, params(-1, dp(54), 0, 0, 0, dp(12)));

        connectButton = makeButton("ورود اولیه / اتصال زنده روبیکا", Color.rgb(67, 83, 112));
        connectButton.setOnClickListener(v -> beginLogin());
        root.addView(connectButton, params(-1, dp(56), 0, 0, 0, dp(8)));

        logoutButton = makeButton("خروج از حساب روبیکا", Color.rgb(166, 57, 57));
        logoutButton.setVisibility(View.GONE);
        logoutButton.setOnClickListener(v -> confirmLogout());
        root.addView(logoutButton, params(-1, dp(44), 0, 0, 0, dp(14)));

        wolButton = makeButton("⚡   ارسال فرمان WOL", Color.rgb(23, 74, 126));
        wolButton.setEnabled(false);
        wolButton.setAlpha(0.48f);
        wolButton.setOnClickListener(v -> sendCommand("WOL"));
        root.addView(wolButton, params(-1, dp(64), 0, 0, 0, dp(12)));

        powerButton = makeButton("⏻   ارسال فرمان POWER", Color.rgb(23, 99, 68));
        powerButton.setEnabled(false);
        powerButton.setAlpha(0.48f);
        powerButton.setOnClickListener(v -> sendCommand("POWER"));
        root.addView(powerButton, params(-1, dp(64), 0, 0, 0, dp(14)));

        motionCard = new LinearLayout(this);
        motionCard.setOrientation(LinearLayout.HORIZONTAL);
        motionCard.setGravity(Gravity.CENTER_VERTICAL);
        motionCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        motionCard.setPadding(dp(15), dp(12), dp(15), dp(12));
        motionIcon = new ImageView(this);
        motionIcon.setImageResource(R.drawable.ic_motion);
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        motionCard.addView(motionIcon, new LinearLayout.LayoutParams(dp(54), dp(54)));

        LinearLayout motionTexts = new LinearLayout(this);
        motionTexts.setOrientation(LinearLayout.VERTICAL);
        motionTexts.setGravity(Gravity.CENTER_VERTICAL);
        motionTexts.setPadding(dp(12), 0, dp(8), 0);
        motionTitle = new TextView(this);
        motionTitle.setText("تشخیص حرکت (PIR)");
        motionTitle.setTextColor(Color.rgb(35, 49, 68));
        motionTitle.setTextSize(16);
        motionTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        motionTexts.addView(motionTitle, params(-1, -2, 0, 0, 0, dp(4)));
        motionDetail = new TextView(this);
        motionDetail.setText("در انتظار اتصال زنده به روبیکا و Wemos");
        motionDetail.setTextColor(Color.rgb(105, 116, 132));
        motionDetail.setTextSize(12);
        motionTexts.addView(motionDetail, params(-1, -2, 0, 0, 0, 0));
        motionCard.addView(motionTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(motionCard, params(-1, dp(88), 0, 0, 0, dp(16)));
        setMotionWaiting("سرویس پایش پس‌زمینه پس از اتصال روشن می‌شود.");

        status = new TextView(this);
        status.setText("شماره روبیکا و شناسه یا نام‌کاربری ربات را وارد کن.");
        status.setTextColor(Color.rgb(55, 70, 90));
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), dp(6), dp(8), dp(6));
        root.addView(status, params(-1, -2, 0, 0, 0, dp(12)));

        TextView note = new TextView(this);
        note.setText("پس از اتصال، سرویس دائمی روبیکا با اعلان ثابت در پس‌زمینه فعال می‌ماند؛ حتی اگر از صفحه برنامه خارج شوی. برای قطع پایش، برنامه را از تنظیمات اندروید Force Stop نکن. در گوشی‌های شیائومی، اجرای خودکار و محدودیت باتری را نیز مجاز کن.");
        note.setTextColor(Color.rgb(105, 74, 28));
        note.setTextSize(12);
        note.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(Color.rgb(255, 239, 213));
        noteBg.setCornerRadius(dp(14));
        note.setBackground(noteBg);
        root.addView(note, params(-1, -2, 0, 0, 0, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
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
        edit.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.rgb(220, 226, 234));
        edit.setBackground(bg);
        return edit;
    }

    private Button makeButton(String text, int color) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        button.setElevation(dp(5));
        return button;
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
            motionDetail.setText(event.substring("MOTION_DEBUG|".length()));
            status.setText("پیام PIR از روبیکا دریافت شد، اما منبع آن نیاز به بررسی دارد.");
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
        wolButton.setEnabled(enabled);
        wolButton.setAlpha(enabled ? 1f : 0.48f);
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
