package ir.rubika.buttontest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Restarts the live Rubika monitor after a normal device reboot. */
public class BootReceiver extends BroadcastReceiver {
    private static final String PREFS = "control_settings";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;

        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String phone = prefs.getString("phone", "");
        String target = prefs.getString("target", "");
        if (phone.isEmpty() || target.isEmpty()) return;

        Intent service = new Intent(context, RubikaSyncService.class);
        service.setAction(RubikaSyncService.ACTION_CONNECT);
        service.putExtra(RubikaSyncService.EXTRA_PHONE, phone);
        service.putExtra(RubikaSyncService.EXTRA_TARGET, target);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
        else context.startService(service);
    }
}
