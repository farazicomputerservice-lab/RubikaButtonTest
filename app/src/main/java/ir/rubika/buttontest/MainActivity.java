package ir.rubika.buttontest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import ir.rubika.nativebridge.rubikabridge.Client;
import ir.rubika.nativebridge.rubikabridge.Rubikabridge;

public class MainActivity extends Activity {
    private static final String PREFS = "control_settings";
    private static final String KEY_ALIAS = "rubika_account_session_key_v1";
    private static final String KEY_PASSPHRASE = "encrypted_session_passphrase";

    private Client bridge;
    private EditText phoneInput;
    private EditText targetInput;
    private TextView status;
    private Button connectButton;
    private Button wolButton;
    private Button powerButton;
    private LinearLayout motionCard;
    private ImageView motionIcon;
    private TextView motionTitle;
    private TextView motionDetail;
    private boolean motionStateKnown = false;
    private boolean motionDetected = false;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean eventPumpRunning = true;
    private volatile boolean connected = false;
    private volatile boolean loginStarted = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(244, 247, 251));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        bridge = Rubikabridge.createClient();
        buildUi();
        startEventPump();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String savedPhone = prefs.getString("phone", "");
        String savedTarget = prefs.getString("target", "");
        phoneInput.setText(savedPhone);
        targetInput.setText(savedTarget);
        if (!savedPhone.isEmpty() && !savedTarget.isEmpty()) {
            status.setText("در حال بازیابی نشست رمزنگاری‌شده روبیکا...");
            setMotionWaiting("در انتظار اتصال حساب روبیکا و سنسور Wemos");
            phoneInput.postDelayed(this::beginLogin, 500);
        }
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
        subtitle.setText("ارسال مستقیم فرمان از حساب شخصی روبیکا");
        subtitle.setTextColor(Color.rgb(95, 108, 125));
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, params(-1, -2, 0, 0, 0, dp(18)));

        phoneInput = makeInput("شماره موبایل روبیکا با کد کشور، مثل +98912...", InputType.TYPE_CLASS_PHONE);
        root.addView(phoneInput, params(-1, dp(54), 0, 0, 0, dp(10)));

        targetInput = makeInput("شناسه ربات با b0... یا نام‌کاربری @bot", InputType.TYPE_CLASS_TEXT);
        root.addView(targetInput, params(-1, dp(54), 0, 0, 0, dp(12)));

        connectButton = makeButton("ورود اولیه / اتصال به حساب روبیکا", Color.rgb(67, 83, 112));
        connectButton.setOnClickListener(v -> beginLogin());
        root.addView(connectButton, params(-1, dp(56), 0, 0, 0, dp(18)));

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
        GradientDrawable motionBackground = new GradientDrawable();
        motionBackground.setColor(Color.rgb(238, 242, 247));
        motionBackground.setCornerRadius(dp(14));
        motionBackground.setStroke(dp(1), Color.rgb(220, 226, 234));
        motionCard.setBackground(motionBackground);

        motionIcon = new ImageView(this);
        motionIcon.setImageResource(R.drawable.ic_motion);
        motionIcon.setColorFilter(Color.rgb(120, 132, 148));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(54), dp(54));
        iconParams.setMargins(0, 0, 0, 0);
        motionCard.addView(motionIcon, iconParams);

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
        motionDetail.setText("در انتظار اتصال به سنسور Wemos");
        motionDetail.setTextColor(Color.rgb(105, 116, 132));
        motionDetail.setTextSize(12);
        motionTexts.addView(motionDetail, params(-1, -2, 0, 0, 0, 0));

        motionCard.addView(motionTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(motionCard, params(-1, dp(88), 0, 0, 0, dp(16)));

        status = new TextView(this);
        status.setText("برای شروع، شماره روبیکا و شناسه یا نام‌کاربری ربات را وارد کن.");
        status.setTextColor(Color.rgb(55, 70, 90));
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), dp(6), dp(8), dp(6));
        root.addView(status, params(-1, -2, 0, 0, 0, dp(14)));

        TextView note = new TextView(this);
        note.setText("ورود اولیه با کد تأیید روبیکا انجام می‌شود؛ با بستن و بازکردن عادی برنامه، نشست رمزنگاری‌شده به‌طور خودکار بازیابی می‌شود. پاک‌کردن داده‌ها یا حذف برنامه می‌تواند ورود دوباره را لازم کند. وضعیت PIR از Wemos دریافت می‌شود. دکمه‌ها پیام را مستقیم از حساب شما می‌فرستند؛ برنامه روبیکا باز نمی‌شود. این اتصال از کتابخانه غیررسمی استفاده می‌کند.");
        note.setTextColor(Color.rgb(105, 74, 28));
        note.setTextSize(12);
        note.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(Color.rgb(255, 239, 213));
        noteBg.setCornerRadius(dp(14));
        note.setBackground(noteBg);
        root.addView(note, params(-1, -2, 0, 0, 0, 0));

        setContentView(root);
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
        if (loginStarted || connected) return;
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
        boolean saved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("phone", phone)
                .putString("target", target)
                .commit();
        if (!saved) {
            status.setText("ذخیره تنظیمات ورود در حافظه گوشی ناموفق بود.");
            return;
        }
        try {
            String passphrase = getSessionPassphrase();
            String sessionPath = new File(getFilesDir(), "rubika-user-session.db").getAbsolutePath();
            // ParsRubika FileStore appends ".bin" unless the path already ends with it.
            boolean hasSessionFile = new File(sessionPath).exists()
                    || new File(sessionPath + ".bin").exists();
            status.setText(hasSessionFile
                    ? "نشست قبلی پیدا شد؛ در حال بازیابی خودکار حساب..."
                    : "ورود اولیه روبیکا؛ پس از تأیید، نشست ذخیره می‌شود.");
            loginStarted = true;
            connectButton.setEnabled(false);
            status.setText("در حال اتصال امن به حساب روبیکا...");
            bridge.beginLogin(phone, sessionPath, passphrase);
        } catch (Exception e) {
            loginStarted = false;
            connectButton.setEnabled(true);
            status.setText("آماده‌سازی فضای امن نشست ناموفق بود: " + e.getMessage());
        }
    }

    private String getSessionPassphrase() throws Exception {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        SecretKey key = (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        String saved = prefs.getString(KEY_PASSPHRASE, null);

        // If the Keystore key is missing, any previously encrypted session
        // is unrecoverable. Remove both possible FileStore filenames before
        // creating a new key; this avoids repeatedly trying a stale ciphertext.
        File oldSession = new File(getFilesDir(), "rubika-user-session.db");
        File oldSessionWithSuffix = new File(getFilesDir(), "rubika-user-session.db.bin");
        boolean hasOldSession = oldSession.exists() || oldSessionWithSuffix.exists();
        if (key == null && (saved != null || hasOldSession)) {
            if (oldSession.exists() && !oldSession.delete()) {
                throw new IllegalStateException("فایل نشست قدیمی قابل پاک‌سازی نیست.");
            }
            if (oldSessionWithSuffix.exists() && !oldSessionWithSuffix.delete()) {
                throw new IllegalStateException("فایل نشست رمزنگاری‌شده قدیمی قابل پاک‌سازی نیست.");
            }
            if (!prefs.edit().remove(KEY_PASSPHRASE).commit()) {
                throw new IllegalStateException("پاک‌سازی کلید نشست ناموفق بود.");
            }
            saved = null;
        }

        if (key == null) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build();
            generator.init(spec);
            key = generator.generateKey();
        }

        if (saved != null) {
            byte[] packed = Base64.decode(saved, Base64.NO_WRAP);
            if (packed.length < 29) {
                throw new IllegalStateException("اطلاعات کلید نشست ناقص است؛ داده‌های برنامه را پاک و دوباره وارد شو.");
            }
            byte[] iv = new byte[12];
            byte[] encrypted = new byte[packed.length - iv.length];
            System.arraycopy(packed, 0, iv, 0, iv.length);
            System.arraycopy(packed, iv.length, encrypted, 0, encrypted.length);
            Cipher decrypt = Cipher.getInstance("AES/GCM/NoPadding");
            decrypt.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return new String(decrypt.doFinal(encrypted), StandardCharsets.UTF_8);
        }

        byte[] randomSecret = new byte[32];
        new SecureRandom().nextBytes(randomSecret);
        Cipher encrypt = Cipher.getInstance("AES/GCM/NoPadding");
        encrypt.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = encrypt.getIV();
        byte[] encrypted = encrypt.doFinal(randomSecret);
        byte[] packed = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, packed, 0, iv.length);
        System.arraycopy(encrypted, 0, packed, iv.length, encrypted.length);
        boolean stored = prefs.edit()
                .putString(KEY_PASSPHRASE, Base64.encodeToString(packed, Base64.NO_WRAP))
                .commit();
        if (!stored) {
            throw new IllegalStateException("ذخیره کلید نشست در حافظه گوشی ناموفق بود.");
        }
        return Base64.encodeToString(randomSecret, Base64.NO_WRAP);
    }

    private void setMotionWaiting(String detail) {
        if (motionTitle == null || motionDetail == null || motionIcon == null || motionCard == null) return;
        motionStateKnown = false;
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
        motionStateKnown = true;
        motionDetected = detected;
        motionTitle.setText(detected ? "حرکت تشخیص داده شد" : "محیط آرام است");
        motionDetail.setText(detected
                ? "هشدار از سنسور PIR روی Wemos دریافت شد."
                : "سنسور PIR فعال است؛ حرکتی گزارش نمی‌شود.");
        int accent = detected ? Color.rgb(204, 64, 55) : Color.rgb(35, 137, 98);
        motionIcon.setColorFilter(accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(detected ? Color.rgb(255, 235, 232) : Color.rgb(231, 246, 239));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), detected ? Color.rgb(242, 196, 190) : Color.rgb(190, 225, 207));
        motionCard.setBackground(bg);
    }

    private void startMotionMonitorAfterLogin() {
        String target = targetInput.getText().toString().trim();
        setMotionWaiting("در حال فعال‌سازی پایش پیام‌های PIR از Wemos...");
        executor.execute(() -> {
            String error = bridge.startMotionMonitor(target);
            runOnUiThread(() -> {
                if (error == null || error.isEmpty()) {
                    if (!motionStateKnown) {
                        setMotionWaiting("پایش فعال است؛ در انتظار وضعیت سنسور Wemos...");
                    }
                    status.setText("حساب روبیکا متصل شد؛ بازیابی نشست و پایش سنسور فعال است.");
                } else {
                    setMotionWaiting("اتصال به سنسور برقرار نشد: " + error);
                    status.setText("حساب روبیکا متصل است، اما پایش PIR فعال نشد.");
                }
            });
        });
    }

    private void startEventPump() {
        Thread pump = new Thread(() -> {
            while (eventPumpRunning) {
                try {
                    String event = bridge.nextEvent();
                    if (event == null) continue;
                    runOnUiThread(() -> handleBridgeEvent(event));
                    if ("CLOSED".equals(event)) return;
                } catch (Exception e) {
                    if (eventPumpRunning) runOnUiThread(() -> status.setText("ارتباط داخلی برنامه قطع شد: " + e.getMessage()));
                    return;
                }
            }
        }, "RubikaAccountEvents");
        pump.setDaemon(true);
        pump.start();
    }

    private void handleBridgeEvent(String event) {
        if (event.startsWith("PROMPT|")) {
            showVerificationPrompt(event.substring("PROMPT|".length()));
        } else if ("SESSION_RESTORE".equals(event)) {
            status.setText("نشست رمزنگاری‌شده قبلی پیدا شد؛ بدون درخواست کد بازیابی می‌شود...");
        } else if ("SESSION_FIRST_LOGIN".equals(event)) {
            status.setText("ورود اولیه است؛ پس از تأیید، نشست برای دفعات بعد ذخیره می‌شود.");
        } else if ("LOGIN_WORKING".equals(event)) {
            status.setText("در حال اتصال به حساب روبیکا...");
        } else if ("LOGIN_OK".equals(event)) {
            connected = true;
            loginStarted = false;
            connectButton.setEnabled(true);
            connectButton.setText("حساب روبیکا متصل است");
            wolButton.setEnabled(true);
            wolButton.setAlpha(1f);
            powerButton.setEnabled(true);
            powerButton.setAlpha(1f);
            status.setText("اتصال موفق است. نشست برای اجراهای بعدی ذخیره شد.");
            startMotionMonitorAfterLogin();
        } else if ("MOTION_ON".equals(event)) {
            setMotionState(true);
        } else if ("MOTION_OFF".equals(event)) {
            setMotionState(false);
        } else if ("MOTION_WAIT".equals(event)) {
            setMotionWaiting("سنسور PIR در حال آماده‌سازی است؛ پس از پایان راه‌اندازی وضعیت نمایش داده می‌شود.");
        } else if (event.startsWith("MOTION_ERROR|")) {
            motionDetail.setText("پایش سنسور: " + event.substring("MOTION_ERROR|".length()));
        } else if (event.startsWith("LOGIN_ERROR|")) {
            connected = false;
            loginStarted = false;
            connectButton.setEnabled(true);
            connectButton.setText("تلاش دوباره برای اتصال");
            wolButton.setEnabled(false);
            wolButton.setAlpha(0.48f);
            powerButton.setEnabled(false);
            powerButton.setAlpha(0.48f);
            status.setText("خطای ورود: " + event.substring("LOGIN_ERROR|".length()));
            setMotionWaiting("برای پایش سنسور ابتدا حساب روبیکا را متصل کن.");
        }
    }

    private void showVerificationPrompt(String hint) {
        boolean password = hint.toLowerCase().contains("password") || hint.contains("رمز");
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(password ? "رمز دومرحله‌ای روبیکا" : "کد تأیید روبیکا");
        new AlertDialog.Builder(this)
                .setTitle(password ? "تأیید دومرحله‌ای" : "کد ورود روبیکا")
                .setMessage("کد را فقط در همین برنامه وارد کن. این کد برای سازنده برنامه ارسال نمی‌شود.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("تأیید", (dialog, which) -> bridge.submitCode(input.getText().toString()))
                .setNegativeButton("لغو", (dialog, which) -> bridge.submitCode(""))
                .show();
    }

    private void sendCommand(String command) {
        if (!connected) {
            status.setText("ابتدا حساب روبیکا را متصل کن.");
            return;
        }
        String target = targetInput.getText().toString().trim();
        wolButton.setEnabled(false);
        powerButton.setEnabled(false);
        status.setText("در حال ارسال " + command + " از حساب شخصی شما...");
        executor.execute(() -> {
            String error = bridge.sendMessage(target, command);
            runOnUiThread(() -> {
                wolButton.setEnabled(true);
                powerButton.setEnabled(true);
                if (error == null || error.isEmpty()) {
                    status.setText("پیام " + command + " با موفقیت از حساب شخصی شما ارسال شد.");
                } else {
                    status.setText(error);
                }
            });
        });
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        eventPumpRunning = false;
        if (bridge != null) bridge.close();
        executor.shutdownNow();
        super.onDestroy();
    }
}
