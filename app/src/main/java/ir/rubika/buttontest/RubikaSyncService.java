package ir.rubika.buttontest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ir.rubika.nativebridge.rubikabridge.Client;
import ir.rubika.nativebridge.rubikabridge.Rubikabridge;

/**
 * Owns the logged-in Rubika account and its WebSocket listener independently
 * from MainActivity. The foreground notification keeps Android from treating
 * the live sync as an ordinary, disposable background task.
 */
public class RubikaSyncService extends Service {
    public static final String ACTION_EVENT = "ir.rubika.buttontest.SYNC_EVENT";
    public static final String ACTION_CONNECT = "ir.rubika.buttontest.CONNECT";
    public static final String ACTION_SUBMIT_CODE = "ir.rubika.buttontest.SUBMIT_CODE";
    public static final String ACTION_SEND_COMMAND = "ir.rubika.buttontest.SEND_COMMAND";
    public static final String ACTION_LOGOUT = "ir.rubika.buttontest.LOGOUT";
    public static final String ACTION_STOP_ALARM = "ir.rubika.buttontest.STOP_ALARM";
    public static final String ACTION_SET_ALARM_ENABLED = "ir.rubika.buttontest.SET_ALARM_ENABLED";
    public static final String EXTRA_EVENT = "event";
    public static final String EXTRA_PHONE = "phone";
    public static final String EXTRA_TARGET = "target";
    public static final String EXTRA_CODE = "code";
    public static final String EXTRA_COMMAND = "command";
    public static final String EXTRA_ENABLED = "enabled";

    private static final String PREFS = "control_settings";
    private static final String CHANNEL_SYNC = "rubika_live_sync";
    private static final String CHANNEL_ALERT = "pir_motion_alarm_v2";
    private static final int NOTIFICATION_ID = 7101;
    private static final int MOTION_NOTIFICATION_ID = 7102;

    private Client bridge;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean eventLoopRunning = true;
    private volatile boolean connected = false;
    private volatile boolean loginStarted = false;
    private volatile boolean monitorStarted = false;
    private volatile boolean foregroundStarted = false;
    private String phone = "";
    private String target = "";
    private MediaPlayer motionAlarmPlayer;
    private volatile boolean motionActive = false;
    private volatile boolean motionAlarmManuallyStopped = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
        bridge = Rubikabridge.createClient();
        startNativeEventLoop();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureForeground("در حال آماده‌سازی اتصال زنده روبیکا...");

        if (intent == null) {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            phone = p.getString("phone", "");
            target = p.getString("target", "");
            connectIfNeeded();
            return START_STICKY;
        }

        String action = intent.getAction();
        if (ACTION_CONNECT.equals(action)) {
            String newPhone = intent.getStringExtra(EXTRA_PHONE);
            String newTarget = intent.getStringExtra(EXTRA_TARGET);
            if (newPhone != null && !newPhone.trim().isEmpty()) phone = newPhone.trim();
            if (newTarget != null && !newTarget.trim().isEmpty()) target = newTarget.trim();
            if (!phone.isEmpty() && !target.isEmpty()) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("phone", phone).putString("target", target).commit();
            }
            connectIfNeeded();
        } else if (ACTION_SUBMIT_CODE.equals(action)) {
            String code = intent.getStringExtra(EXTRA_CODE);
            bridge.submitCode(code == null ? "" : code);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("pending_prompt").apply();
        } else if (ACTION_SEND_COMMAND.equals(action)) {
            String command = intent.getStringExtra(EXTRA_COMMAND);
            sendCommand(command == null ? "" : command);
        } else if (ACTION_STOP_ALARM.equals(action)) {
            motionAlarmManuallyStopped = true;
            stopMotionAlarm();
            emit("ALARM_STOPPED");
            updateForeground("صدای هشدار حرکت متوقف شد؛ پایش PIR همچنان فعال است.");
        } else if (ACTION_SET_ALARM_ENABLED.equals(action)) {
            boolean enabled = intent.getBooleanExtra(EXTRA_ENABLED, true);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean("motion_alarm_enabled", enabled).apply();
            if (!enabled) {
                stopMotionAlarm();
                emit("ALARM_DISABLED");
            } else {
                motionAlarmManuallyStopped = false;
                if (motionActive) startMotionAlarm();
            }
        } else if (ACTION_LOGOUT.equals(action)) {
            performLogout();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void connectIfNeeded() {
        if (connected) {
            emit("LOGIN_OK");
            startMotionMonitorIfNeeded();
            return;
        }
        if (loginStarted) return;
        if (phone.isEmpty() || target.isEmpty()) {
            emit("LOGIN_ERROR|شماره و شناسه ربات ذخیره نشده است.");
            return;
        }
        loginStarted = true;
        String sessionPath = new File(getFilesDir(), "rubika-user-session.bin").getAbsolutePath();
        bridge.beginLogin(phone, sessionPath);
    }

    private void startNativeEventLoop() {
        Thread t = new Thread(() -> {
            while (eventLoopRunning) {
                String event;
                try {
                    event = bridge.nextEvent();
                } catch (Throwable error) {
                    if (eventLoopRunning) emit("MOTION_ERROR|دریافت رویداد روبیکا متوقف شد: " + error.getMessage());
                    return;
                }
                if (event == null) continue;
                handleNativeEvent(event);
                if ("CLOSED".equals(event)) return;
            }
        }, "RubikaForegroundSyncEvents");
        t.setDaemon(true);
        t.start();
    }

    private void handleNativeEvent(String event) {
        if (event.startsWith("PROMPT|")) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("pending_prompt", event).apply();
            updateForeground("برای تکمیل ورود، برنامه را باز کن و کد روبیکا را وارد کن.");
            emit(event);
            return;
        }
        if ("LOGIN_OK".equals(event)) {
            connected = true;
            loginStarted = false;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("pending_prompt").apply();
            updateForeground("اتصال زنده روبیکا برقرار است؛ پایش PIR فعال می‌شود.");
            emit(event);
            startMotionMonitorIfNeeded();
            return;
        }
        if (event.startsWith("LOGIN_ERROR|")) {
            connected = false;
            loginStarted = false;
            monitorStarted = false;
            updateForeground("اتصال قطع شد؛ برای اتصال دوباره برنامه را باز کن.");
            emit(event);
            return;
        }
        if (event.startsWith("PC_STATUS|")) {
            String[] parts = event.split("\\|", 3);
            if (parts.length == 3) {
                String id = parts[1];
                String state = parts[2].toUpperCase(java.util.Locale.US);
                if (("LAPTOP_LENOVO".equals(id) || "LENOVO_PC".equals(id) || "HP_PC".equals(id))
                        && ("ONLINE".equals(state) || "OFFLINE".equals(state))) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("pc_state_" + id, state)
                            .putLong("pc_state_" + id + "_at", System.currentTimeMillis())
                            .apply();
                    emit("PC_STATUS|" + id + "|" + state);
                }
            }
            return;
        }
        if (event.startsWith("PC_POWER|")) {
            emit(event);
            return;
        }
        if (event.startsWith("MOTION_ON")) {
            if (!motionActive) {
                motionActive = true;
                motionAlarmManuallyStopped = false;
            }
            saveMotionState("ON");
            updateForeground("هشدار: حرکت توسط سنسور PIR تشخیص داده شد.");
            showMotionNotification();
            startMotionAlarm();
            emit("MOTION_ON");
            return;
        }
        if (event.startsWith("MOTION_OFF")) {
            motionActive = false;
            motionAlarmManuallyStopped = false;
            stopMotionAlarm();
            saveMotionState("OFF");
            updateForeground("اتصال زنده برقرار است؛ محیط آرام است.");
            cancelMotionNotification();
            emit("MOTION_OFF");
            return;
        }
        if (event.startsWith("MOTION_WAIT")) {
            motionActive = false;
            stopMotionAlarm();
            saveMotionState("UNKNOWN");
            updateForeground("در انتظار آماده‌شدن سنسور PIR...");
            emit("MOTION_WAIT");
            return;
        }
        if (event.startsWith("MOTION_ERROR|")) {
            updateForeground("مشکل در ارتباط سنسور؛ تلاش برای اتصال مجدد...");
            emit(event);
            return;
        }
        if ("SYNC_LISTENING".equals(event)) {
            updateForeground("اتصال WebSocket روبیکا فعال است؛ دریافت زنده PIR ادامه دارد.");
            emit(event);
            return;
        }
        if (event.startsWith("MOTION_DEBUG|")) {
            emit(event);
            return;
        }
        if (event.startsWith("SESSION_") || "LOGIN_WORKING".equals(event)) {
            emit(event);
        }
    }

    private void startMotionMonitorIfNeeded() {
        if (!connected || monitorStarted || target.isEmpty()) return;
        monitorStarted = true;
        io.execute(() -> {
            String error = bridge.startMotionMonitor(target);
            if (error == null || error.isEmpty()) {
                emit("SYNC_LISTENING");
                updateForeground("اتصال زنده برقرار است؛ دریافت پیوسته هشدارهای PIR فعال است.");
            } else {
                monitorStarted = false;
                emit("MOTION_ERROR|" + error);
                updateForeground("پایش PIR فعال نشد؛ برنامه را باز کن.");
            }
        });
    }

    /** Play the phone's configured alarm tone while PIR reports motion. */
    private synchronized void startMotionAlarm() {
        boolean enabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean("motion_alarm_enabled", true);
        if (!enabled || motionAlarmManuallyStopped) return;
        if (motionAlarmPlayer != null && motionAlarmPlayer.isPlaying()) return;

        MediaPlayer player = null;
        try {
            Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (alarmUri == null) alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (alarmUri == null) alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (alarmUri == null) {
                emit("ALARM_ERROR|صدای هشدار پیش‌فرض روی گوشی تنظیم نشده است.");
                return;
            }

            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setDataSource(this, alarmUri);
            player.setLooping(true);
            player.setVolume(1.0f, 1.0f);
            final MediaPlayer activePlayer = player;
            player.setOnErrorListener((mp, what, extra) -> {
                synchronized (RubikaSyncService.this) {
                    if (motionAlarmPlayer == activePlayer) motionAlarmPlayer = null;
                }
                try { activePlayer.release(); } catch (Exception ignored) { }
                emit("ALARM_ERROR|پخش صدای هشدار با خطا متوقف شد.");
                return true;
            });
            player.prepare();
            motionAlarmPlayer = player;
            player.start();
            emit("ALARM_PLAYING");
        } catch (Exception error) {
            if (player != null) {
                try { player.release(); } catch (Exception ignored) { }
            }
            motionAlarmPlayer = null;
            emit("ALARM_ERROR|امکان پخش صدای هشدار وجود ندارد: " + error.getMessage());
        }
    }

    /** Stops the repeating alarm tone. Safe to call more than once. */
    private synchronized void stopMotionAlarm() {
        MediaPlayer player = motionAlarmPlayer;
        motionAlarmPlayer = null;
        if (player != null) {
            try {
                if (player.isPlaying()) player.stop();
            } catch (Exception ignored) { }
            try { player.reset(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
        }
    }

    private void performLogout() {
        motionActive = false;
        stopMotionAlarm();
        connected = false;
        loginStarted = false;
        monitorStarted = false;

        if (bridge != null) {
            try { bridge.close(); } catch (Throwable ignored) { }
        }

        File session = new File(getFilesDir(), "rubika-user-session.bin");
        deleteIfExists(session);
        deleteIfExists(new File(session.getAbsolutePath() + ".tmp"));
        deleteIfExists(new File(session.getAbsolutePath() + ".bak"));

        getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().commit();
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(MOTION_NOTIFICATION_ID);
            manager.cancel(NOTIFICATION_ID);
        }

        emit("LOGOUT_OK");
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        foregroundStarted = false;
        stopSelf();
    }

    private void deleteIfExists(File file) {
        if (file.exists() && !file.delete()) {
            emit("LOGOUT_WARNING|پاک‌کردن یکی از فایل‌های نشست کامل نشد: " + file.getName());
        }
    }

    private void sendCommand(String command) {
        if (!connected) {
            emit("COMMAND_RESULT|" + command + "|اتصال زنده روبیکا برقرار نیست.");
            return;
        }
        io.execute(() -> {
            String error = bridge.sendMessage(target, command);
            emit("COMMAND_RESULT|" + command + "|" + (error == null ? "" : error));
        });
    }

    private void saveMotionState(String state) {
        String message;
        if ("ON".equals(state)) {
            message = "هشدار: سنسور PIR حرکت را تشخیص داد.";
        } else if ("OFF".equals(state)) {
            message = "وضعیت: سنسور PIR پایان حرکت را گزارش کرد.";
        } else {
            message = "سنسور PIR در حال آماده‌سازی است.";
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("motion_state", state)
                .putString("motion_last_text", message)
                .putLong("motion_last_at", System.currentTimeMillis())
                .apply();
    }

    private void emit(String event) {
        Intent broadcast = new Intent(ACTION_EVENT);
        broadcast.setPackage(getPackageName());
        broadcast.putExtra(EXTRA_EVENT, event);
        sendBroadcast(broadcast);
    }

    private void ensureForeground(String detail) {
        if (foregroundStarted) {
            updateForeground(detail);
            return;
        }
        startForeground(NOTIFICATION_ID, buildNotification(CHANNEL_SYNC, "پایش زنده روبیکا", detail, false));
        foregroundStarted = true;
    }

    private void updateForeground(String detail) {
        if (!foregroundStarted) return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(NOTIFICATION_ID, buildNotification(CHANNEL_SYNC, "پایش زنده روبیکا", detail, false));
    }

    private Notification buildNotification(String channel, String title, String text, boolean alert) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(this, 7101, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channel)
                : new Notification.Builder(this);
        builder.setSmallIcon(alert ? android.R.drawable.ic_dialog_alert : android.R.drawable.stat_notify_sync)
                .setCategory(alert ? Notification.CATEGORY_ALARM : Notification.CATEGORY_SERVICE)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(!alert)
                .setAutoCancel(alert)
                .setOnlyAlertOnce(!alert);
        if (Build.VERSION.SDK_INT < 26) builder.setPriority(alert ? Notification.PRIORITY_HIGH : Notification.PRIORITY_LOW);
        if (alert) {
            Intent stopAlarm = new Intent(this, RubikaSyncService.class);
            stopAlarm.setAction(ACTION_STOP_ALARM);
            int actionFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) actionFlags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent stopPending = PendingIntent.getService(this, 7103, stopAlarm, actionFlags);
            builder.addAction(android.R.drawable.ic_media_pause, "قطع صدای هشدار", stopPending);
            builder.setVibrate(new long[]{0, 350, 180, 350});
        }
        return builder.build();
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel sync = new NotificationChannel(CHANNEL_SYNC, "اتصال زنده روبیکا", NotificationManager.IMPORTANCE_LOW);
        sync.setDescription("اتصال دائمی حساب روبیکا و دریافت وضعیت سنسور PIR");
        sync.setShowBadge(false);
        manager.createNotificationChannel(sync);
        NotificationChannel alert = new NotificationChannel(CHANNEL_ALERT, "هشدار تشخیص حرکت", NotificationManager.IMPORTANCE_HIGH);
        alert.setDescription("اعلان فوری هنگام تشخیص حرکت توسط PIR؛ صدای آژیر از داخل برنامه پخش می‌شود.");
        alert.setSound(null, null);
        alert.enableVibration(true);
        alert.setVibrationPattern(new long[]{0, 350, 180, 350});
        manager.createNotificationChannel(alert);
    }

    private void showMotionNotification() {
        try {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            manager.notify(MOTION_NOTIFICATION_ID,
                    buildNotification(CHANNEL_ALERT, "هشدار تشخیص حرکت", "سنسور PIR حرکت را تشخیص داده است.", true));
        } catch (SecurityException ignored) { }
    }

    private void cancelMotionNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.cancel(MOTION_NOTIFICATION_ID);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Deliberately keep the foreground sync alive when the user swipes
        // MainActivity away from the recent-apps screen.
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        motionActive = false;
        stopMotionAlarm();
        eventLoopRunning = false;
        if (bridge != null) bridge.close();
        io.shutdownNow();
        foregroundStarted = false;
        super.onDestroy();
    }
}
