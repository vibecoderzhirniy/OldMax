package ru.maxold.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/** Сервис переднего плана: пока включены уведомления, не даёт уснуть процессору и Wi-Fi. */
public class KeepAliveService extends Service {
    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            cpu = ((PowerManager) getSystemService(Context.POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OldMax");
            cpu.acquire();
            wifi = ((WifiManager) getSystemService(Context.WIFI_SERVICE))
                    .createWifiLock(WifiManager.WIFI_MODE_FULL, "OldMax");
            wifi.acquire();
        } catch (Exception e) {
            Log.d("OldMax", "lock: " + e);
        }
    }

    @Override
    public void onDestroy() {
        if (cpu != null && cpu.isHeld()) cpu.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = new Notification(R.drawable.icon, "OldMax работает", System.currentTimeMillis());
        Intent open = new Intent(this, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Notes.info(n, this, "OldMax", "Следит за новыми сообщениями",
                PendingIntent.getActivity(this, 0, open, 0));
        n.flags |= Notification.FLAG_ONGOING_EVENT;
        startForeground(2, n);
        return START_NOT_STICKY;
    }
}
