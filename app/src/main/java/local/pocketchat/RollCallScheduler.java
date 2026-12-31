package local.pocketchat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

/**
 * Android background scheduler &amp; local notification publisher for evening roll-call check-in.
 *
 * <p>Uses persistent {@link JobScheduler} via existing {@link AppUpdateJob} with
 * {@link JobInfo#NETWORK_TYPE_ANY} so scheduled check-ins survive app kill, Doze mode, and
 * device reboots without requiring any extra Manifest components or exact-alarm exemptions.
 */
final class RollCallScheduler {
  private RollCallScheduler() {}

  static final int JOB_ID = 49701;
  private static final String CHANNEL_ID = "rollcall-alerts";
  private static final int NOTIF_ID = 49702;
  private static final ZoneOffset CST = ZoneOffset.ofHours(8);

  /** Computes next scheduled trigger epoch millis (CST UTC+8), or {@code -1} if disabled/invalid. */
  static long computeNextTriggerAtMs(
      RollCallModel.Config cfg, RollCallModel.RuntimeState state, ZonedDateTime nowCst) {
    if (cfg == null || !cfg.autoEnabled || !cfg.hasAnyCredential() || !cfg.hasLocation()) {
      return -1L;
    }
    int[] ws = RollCallClient.parseClockHm(cfg.schedule.windowStart);
    int[] we = RollCallClient.parseClockHm(cfg.schedule.windowEnd);
    int winStart = ws != null ? ws[0] * 60 + ws[1] : 21 * 60 + 30;
    int winEnd = we != null ? we[0] * 60 + we[1] : 23 * 60 + 59;
    int jitterMax = (int) Math.max(0, Math.min(20, cfg.schedule.timeJitterMinutes));

    LocalDate baseDate = nowCst.toLocalDate();
    long nowMs = nowCst.toInstant().toEpochMilli();
    String todayStr = baseDate.toString();

    for (int dayOffset = 0; dayOffset <= 14; dayOffset++) {
      LocalDate date = baseDate.plusDays(dayOffset);
      String dateStr = date.toString();
      if (dayOffset == 0 && state != null && todayStr.equals(state.lastSuccessDate)) {
        continue;
      }
      if (RollCallClient.matchedVacation(cfg, date) != null) {
        continue;
      }
      long earliestForDay = Long.MAX_VALUE;
      for (String slot : cfg.schedule.times) {
        int[] hm = RollCallClient.parseClockHm(slot);
        if (hm == null) continue;
        int baseMin = hm[0] * 60 + hm[1];
        if (baseMin < winStart || baseMin > winEnd) continue;
        int offset = deterministicJitter(dateStr, slot, jitterMax);
        int targetMin = Math.min(baseMin + offset, winEnd);
        ZonedDateTime target =
            ZonedDateTime.of(date, LocalTime.of(targetMin / 60, targetMin % 60), CST);
        long triggerMs = target.toInstant().toEpochMilli();
        String slotKey = dateStr + "|" + slot;
        if (state != null && slotKey.equals(state.lastSlotKey)) continue;
        if (triggerMs > nowMs + 15_000L && triggerMs < earliestForDay) {
          earliestForDay = triggerMs;
        }
      }
      if (earliestForDay < Long.MAX_VALUE) {
        return earliestForDay;
      }
    }
    return -1L;
  }

  static synchronized void reschedule(Context context) {
    Context app = context.getApplicationContext();
    JobScheduler js = app.getSystemService(JobScheduler.class);
    if (js == null) return;
    js.cancel(JOB_ID);

    RollCallModel.Config cfg = RollCallStore.loadConfig(app);
    if (cfg == null || !cfg.autoEnabled) return;
    RollCallModel.RuntimeState st = RollCallStore.loadState(app);
    long nowMs = System.currentTimeMillis();
    long triggerAt = computeNextTriggerAtMs(cfg, st, RollCallClient.cstNow());
    if (triggerAt <= nowMs) return;

    long delayMs = Math.max(15_000L, triggerAt - nowMs);
    JobInfo info =
        new JobInfo.Builder(JOB_ID, new ComponentName(app, AppUpdateJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(delayMs)
            .setOverrideDeadline(delayMs + 180_000L)
            .setPersisted(true)
            .build();
    try {
      js.schedule(info);
    } catch (RuntimeException ignored) {}
  }

  static void postLocalNotification(Context context, String title, String detail) {
    Context app = context.getApplicationContext();
    if (Build.VERSION.SDK_INT >= 33
        && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
      return;
    }
    NotificationManager nm = app.getSystemService(NotificationManager.class);
    if (nm == null) return;
    NotificationChannel ch =
        new NotificationChannel(CHANNEL_ID, "晚点名签到提醒", NotificationManager.IMPORTANCE_DEFAULT);
    nm.createNotificationChannel(ch);
    PendingIntent openApp =
        PendingIntent.getActivity(
            app,
            NOTIF_ID,
            new Intent(app, WindowHomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    Notification n =
        new Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(new Notification.BigTextStyle().bigText(detail))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build();
    nm.notify(NOTIF_ID, n);
  }

  static int deterministicJitter(String date, String slot, int maxMin) {
    if (maxMin <= 0) return 0;
    String key = date + "|" + slot;
    int hash = 0x811c9dc5;
    for (int i = 0; i < key.length(); i++) {
      hash ^= (key.charAt(i) & 0xFF);
      hash *= 16777619;
    }
    return Integer.remainderUnsigned(hash, maxMin + 1);
  }
}
