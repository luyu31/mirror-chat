package com.mirror.chat;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

/**
 * 后台保活前台服务。
 *
 * 只用「常驻通知 + 前台服务」把进程优先级抬高，让 WebView 里的定时器/本地消息逻辑
 * 在切后台后还有机会跑；它不提供真正的离线推送能力。
 * 在卓易通容器里，鸿蒙 Push Kit 不可用，进程被彻底杀掉后仍然收不到消息。
 */
public class KeepAliveService extends Service {

    public static final String ACTION_START = "com.mirror.chat.KEEPALIVE_START";
    public static final String ACTION_STOP = "com.mirror.chat.KEEPALIVE_STOP";
    private static final int NOTI_ID = 1001;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        MirrorNotifyPlugin.createChannels(this);

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, NOTI_ID, open, piFlags);

        Notification n = new NotificationCompat.Builder(this, MirrorNotifyPlugin.CHANNEL_KEEPALIVE)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Mirror 正在后台运行")
                .setContentText("保持消息接收，点按回到聊天")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pi)
                .build();

        int type = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
        }
        try {
            ServiceCompat.startForeground(this, NOTI_ID, n, type);
        } catch (Exception e) {
            // Android 14 缺少类型权限、或系统限制后台启动时，退化成普通通知并结束服务
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
            } catch (Exception ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }

        // 被杀后由系统尝试重建，保活逻辑不依赖 WebView 是否存活
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
