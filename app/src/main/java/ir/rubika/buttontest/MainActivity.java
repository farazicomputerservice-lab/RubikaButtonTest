package ir.rubika.buttontest;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView status;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(244, 247, 251));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(26), dp(22), dp(22));
        root.setBackgroundColor(Color.rgb(244, 247, 251));

        TextView title = new TextView(this);
        title.setText("کنترل لپ‌تاپ");
        title.setTextColor(Color.rgb(24, 38, 58));
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, params(-1, -2, 0, 0, 0, dp(8)));

        TextView subtitle = new TextView(this);
        subtitle.setText("ارسال فرمان از حساب شخصی روبیکای شما");
        subtitle.setTextColor(Color.rgb(95, 108, 125));
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, params(-1, -2, 0, 0, 0, dp(28)));

        Button wol = makeButton("⚡   ارسال فرمان WOL", Color.rgb(23, 74, 126));
        wol.setOnClickListener(v -> shareAsUser("WOL"));
        root.addView(wol, params(-1, dp(64), 0, 0, 0, dp(16)));

        Button power = makeButton("⏻   ارسال فرمان POWER", Color.rgb(23, 99, 68));
        power.setOnClickListener(v -> shareAsUser("POWER"));
        root.addView(power, params(-1, dp(64), 0, 0, 0, dp(22)));

        status = new TextView(this);
        status.setText("آماده ارسال");
        status.setTextColor(Color.rgb(55, 70, 90));
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER);
        root.addView(status, params(-1, -2, 0, 0, 0, dp(18)));

        TextView note = new TextView(this);
        note.setText("روش کار: با زدن هر دکمه، روبیکا باز می‌شود و متن فرمان آماده اشتراک‌گذاری است. گفتگوی بات خود را انتخاب کنید و دکمه ارسال را داخل روبیکا بزنید. پس از ارسال، پیام به نام حساب شخصی شما در چت ثبت می‌شود و Wemos می‌تواند آن را با getUpdates دریافت کند.\n\nاین نسخه از Bot API و توکن بات برای ارسال استفاده نمی‌کند. ارسال نهایی باید توسط خودتان در روبیکا تأیید شود.");
        note.setTextColor(Color.rgb(105, 74, 28));
        note.setTextSize(13);
        note.setPadding(dp(15), dp(15), dp(15), dp(15));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(Color.rgb(255, 239, 213));
        noteBg.setCornerRadius(dp(14));
        note.setBackground(noteBg);
        root.addView(note, params(-1, -2, 0, 0, 0, 0));

        setContentView(root);
    }

    private Button makeButton(String text, int color) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(17);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        button.setElevation(dp(7));
        return button;
    }

    private void shareAsUser(String command) {
        Intent rubikaIntent = new Intent(Intent.ACTION_SEND);
        rubikaIntent.setType("text/plain");
        rubikaIntent.putExtra(Intent.EXTRA_TEXT, command);
        // Try opening Rubika directly. If its share activity is unavailable,
        // fall back to Android's normal share chooser.
        rubikaIntent.setPackage("app.rbmain.a");
        try {
            status.setText("روبیکا باز می‌شود؛ گفتگوی بات را انتخاب و ارسال را تأیید کنید.");
            startActivity(rubikaIntent);
        } catch (ActivityNotFoundException ex) {
            Intent chooserIntent = new Intent(Intent.ACTION_SEND);
            chooserIntent.setType("text/plain");
            chooserIntent.putExtra(Intent.EXTRA_TEXT, command);
            try {
                status.setText("روبیکا را از فهرست اشتراک‌گذاری انتخاب کنید.");
                startActivity(Intent.createChooser(chooserIntent, "ارسال فرمان با حساب روبیکای من"));
            } catch (ActivityNotFoundException chooserError) {
                status.setText("برنامه‌ای برای ارسال متن پیدا نشد. نصب بودن روبیکا را بررسی کنید.");
            }
        }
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
