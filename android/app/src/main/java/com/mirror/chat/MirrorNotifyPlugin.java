package com.mirror.chat;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Mirror 原生通知桥。
 *
 * 说明（鸿蒙 / 卓易通场景）：
 * APK 运行在卓易通（Android 兼容容器）里，容器内部没有鸿蒙 Push Kit 的通道，
 * 所以只能做「本进程/本地通知」：应用进程活着（或前台服务活着）时能把消息弹出来，
 * 进程被系统彻底杀掉后收不到任何离线推送。详见 README 的「通知能力限制」。
 */
@CapacitorPlugin(name = "MirrorNotify")
public class MirrorNotifyPlugin extends Plugin {

    /** 聊天消息渠道：重要级别 HIGH（横幅 + 声音 + 震动） */
    public static final String CHANNEL_MESSAGES = "mirror_messages";
    /** 前台服务常驻通知：低优先级，不打扰 */
    public static final String CHANNEL_KEEPALIVE = "mirror_keepalive";

    private static final int REQ_POST_NOTIFICATIONS = 7401;
    private static PluginCall pendingPermissionCall;

    @Override
    public void load() {
        createChannels(getContext());
    }

    /** 创建通知渠道。IMPORTANCE_HIGH 才会在鸿蒙容器里显示横幅（heads-up）。 */
    public static void createChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel msg = new NotificationChannel(
                CHANNEL_MESSAGES, "聊天消息", NotificationManager.IMPORTANCE_HIGH);
        msg.setDescription("收到新消息时提醒");
        msg.enableLights(true);
        msg.enableVibration(true);
        msg.setVibrationPattern(new long[]{0, 260, 160, 260});
        msg.setShowBadge(true);
        msg.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        msg.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, attrs);
        // IMPORTANCE_HIGH 本身就会横幅+响铃；显式设置避免被厂商 ROM 改成静默
        msg.setBypassDnd(false);
        nm.createNotificationChannel(msg);

        NotificationChannel ka = new NotificationChannel(
                CHANNEL_KEEPALIVE, "后台保活", NotificationManager.IMPORTANCE_LOW);
        ka.setDescription("保持消息接收时显示的常驻通知");
        ka.setShowBadge(false);
        ka.setSound(null, null);
        ka.enableVibration(false);
        nm.createNotificationChannel(ka);
    }

    /** 当前是否已获得 POST_NOTIFICATIONS（Android 13+ 运行时权限） */
    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return NotificationManagerCompat.from(getContext()).areNotificationsEnabled();
        }
        return ActivityCompat.checkSelfPermission(getContext(), Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @PluginMethod
    public void checkPermission(PluginCall call) {
        createChannels(getContext());
        JSObject ret = new JSObject();
        ret.put("granted", hasNotificationPermission());
        ret.put("notificationsEnabled", NotificationManagerCompat.from(getContext()).areNotificationsEnabled());
        ret.put("sdkInt", Build.VERSION.SDK_INT);
        call.resolve(ret);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        if (hasNotificationPermission()) {
            call.resolve(permissionResult(true));
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // 旧系统没有运行时权限，只能跳到系统通知设置
            call.resolve(permissionResult(NotificationManagerCompat.from(getContext()).areNotificationsEnabled()));
            return;
        }
        if (getActivity() == null) {
            call.reject("no activity");
            return;
        }
        pendingPermissionCall = call;
        ActivityCompat.requestPermissions(
                getActivity(), new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
    }

    /** 由 MainActivity 转发权限回调 */
    public static void handlePermissionResult(int requestCode, int[] grantResults) {
        if (requestCode != REQ_POST_NOTIFICATIONS || pendingPermissionCall == null) return;
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        pendingPermissionCall.resolve(permissionResult(granted));
        pendingPermissionCall = null;
    }

    private static JSObject permissionResult(boolean granted) {
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        return ret;
    }

    /**
     * 发一条聊天消息通知：
     * 渠道 IMPORTANCE_HIGH + setPriority(PRIORITY_HIGH) + setDefaults(DEFAULT_ALL)。
     */
    @PluginMethod
    public void notifyMessage(PluginCall call) {
        String title = call.getString("title", "Mirror");
        String body = call.getString("body", "");
        Integer idArg = call.getInt("id");
        int id = idArg == null ? (int) (System.currentTimeMillis() % 100000) : idArg;

        if (!hasNotificationPermission()) {
            JSObject ret = new JSObject();
            ret.put("shown", false);
            ret.put("reason", "permission_denied");
            call.resolve(ret);
            return;
        }

        Context ctx = getContext();
        createChannels(ctx);

        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("mirror_notification", true);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, id, open, flags);

        android.app.Notification n = new androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL_MESSAGES)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new androidx.core.app.NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                .setDefaults(androidx.core.app.NotificationCompat.DEFAULT_ALL)
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setContentIntent(pi)
                .build();

        try {
            NotificationManagerCompat.from(ctx).notify(id, n);
        } catch (SecurityException e) {
            JSObject ret = new JSObject();
            ret.put("shown", false);
            ret.put("reason", "security_exception");
            call.resolve(ret);
            return;
        }

        JSObject ret = new JSObject();
        ret.put("shown", true);
        call.resolve(ret);
    }

    /** 启动前台服务保活（带常驻通知），防止切后台/锁屏后进程被冻结 */
    @PluginMethod
    public void startKeepAlive(PluginCall call) {
        Context ctx = getContext();
        Intent svc = new Intent(ctx, KeepAliveService.class);
        svc.setAction(KeepAliveService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc);
            else ctx.startService(svc);
            call.resolve(keepAliveResult(true));
        } catch (Exception e) {
            // Android 12+ 在后台启动前台服务会抛异常，交给前端提示
            call.resolve(keepAliveResult(false));
        }
    }

    @PluginMethod
    public void stopKeepAlive(PluginCall call) {
        Context ctx = getContext();
        Intent svc = new Intent(ctx, KeepAliveService.class);
        svc.setAction(KeepAliveService.ACTION_STOP);
        try {
            ctx.startService(svc);
        } catch (Exception ignored) {
        }
        call.resolve(keepAliveResult(false));
    }

    private static JSObject keepAliveResult(boolean running) {
        JSObject ret = new JSObject();
        ret.put("running", running);
        return ret;
    }

    /** 打开「本应用的通知设置」，用户拒绝权限后引导用 */
    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        Context ctx = getContext();
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
        } else {
            intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + ctx.getPackageName()));
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
            call.resolve();
        } catch (Exception e) {
            call.reject("cannot open settings", e);
        }
    }

    /** 打开电池优化设置（鸿蒙里对应「电池 → 应用耗电管理」） */
    @PluginMethod
    public void openBatterySettings(PluginCall call) {
        Context ctx = getContext();
        Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
            call.resolve();
        } catch (Exception e) {
            try {
                ctx.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                call.resolve();
            } catch (Exception e2) {
                call.reject("cannot open battery settings", e2);
            }
        }
    }
}
