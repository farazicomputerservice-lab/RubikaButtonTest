package ir.rubika.buttontest;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    EditText tokenInput, chatInput;
    TextView status;
    ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.rgb(244,247,251));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(20));
        root.setBackgroundColor(Color.rgb(244,247,251));

        TextView title = new TextView(this);
        title.setText("کنترل روبیکا");
        title.setTextColor(Color.rgb(24,38,58));
        title.setTextSize(25);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, lp(-1,-2,0,0,0,dp(8)));

        TextView subtitle = new TextView(this);
        subtitle.setText("آزمایش اتصال مستقیم به API بات روبیکا");
        subtitle.setTextColor(Color.rgb(95,108,125));
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, lp(-1,-2,0,0,0,dp(20)));

        tokenInput = new EditText(this);
        tokenInput.setSingleLine(true);
        tokenInput.setHint("توکن بات روبیکا");
        tokenInput.setInputType( android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setPadding(dp(14),dp(12),dp(14),dp(12));
        root.addView(tokenInput, lp(-1,dp(54),0,0,0,dp(10)));

        chatInput = new EditText(this);
        chatInput.setSingleLine(true);
        chatInput.setHint("شناسه گفت‌وگوی مقصد (chat_id)");
        chatInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        chatInput.setPadding(dp(14),dp(12),dp(14),dp(12));
        root.addView(chatInput, lp(-1,dp(54),0,0,0,dp(20)));

        root.addView(makeButton("WOL  ·  ارسال پیام آزمایشی", "#174A7E", v -> send("WOL")), lp(-1,dp(62),0,0,0,dp(14)));
        root.addView(makeButton("POWER  ·  ارسال پیام آزمایشی", "#176344", v -> send("POWER")), lp(-1,dp(62),0,0,0,dp(18)));

        status = new TextView(this);
        status.setText("آماده آزمایش");
        status.setTextColor(Color.rgb(70,82,98));
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER);
        root.addView(status, lp(-1,-2,0,dp(12),0,dp(16)));

        TextView note = new TextView(this);
        note.setText("توجه: این نسخه فقط پیام را از طرف بات به گفت‌وگوی مقصد می‌فرستد. پیام خروجی بات به getUpdates برنمی‌گردد؛ بنابراین هنوز فرمان Wemos را اجرا نمی‌کند. این نسخه برای آزمایش اتصال API است.");
        note.setTextColor(Color.rgb(142,82,24));
        note.setTextSize(13);
        note.setPadding(dp(14),dp(14),dp(14),dp(14));
        note.setBackgroundColor(Color.rgb(255,239,213));
        root.addView(note, lp(-1,-2,0,0,0,0));
        setContentView(root);
    }

    interface Click { void run(View v); }
    Button makeButton(String text, String color, Click click) {
        Button b = new Button(this);
        b.setText(text); b.setTextSize(16); b.setTypeface(null,Typeface.BOLD);
        b.setTextColor(Color.WHITE); b.setAllCaps(false);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor(color)));
        b.setElevation(dp(7)); b.setOnClickListener(v -> click.run(v));
        return b;
    }

    void send(String command) {
        String token = tokenInput.getText().toString().trim();
        String chat = chatInput.getText().toString().trim();
        if(token.isEmpty() || chat.isEmpty()) { status.setText("توکن و chat_id را وارد کن."); return; }
        status.setText("در حال ارسال " + command + " ...");
        executor.execute(() -> {
            HttpURLConnection c = null;
            try {
                URL url = new URL("https://botapi.rubika.ir/v3/" + token + "/sendMessage");
                c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(12000); c.setReadTimeout(12000);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                JSONObject body = new JSONObject();
                body.put("chat_id", chat);
                body.put("text", command);
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                try(OutputStream os=c.getOutputStream()) { os.write(data); }
                int code = c.getResponseCode();
                InputStream is = (code >= 200 && code < 400) ? c.getInputStream() : c.getErrorStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[2048]; int n;
                while((n=is.read(buf))!=-1) out.write(buf,0,n);
                String response = out.toString("UTF-8");
                String result = "HTTP " + code + "\n" + response;
                runOnUiThread(() -> status.setText(result));
            } catch(Exception e) {
                runOnUiThread(() -> status.setText("خطا در اتصال: " + e.getMessage()));
            } finally { if(c!=null) c.disconnect(); }
        });
    }

    LinearLayout.LayoutParams lp(int w,int h,int l,int t,int r,int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w,h);
        p.setMargins(l,t,r,b); return p;
    }
    int dp(int v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
    @Override protected void onDestroy(){ super.onDestroy(); executor.shutdownNow(); }
}
