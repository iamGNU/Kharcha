package app.fin.sms;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Once a day (after 8 am), a single quiet notification when something needs you: an instalment
 * due today or overdue, a premium within a week, an FD maturing within a week, a policy renewing
 * within 15 days. Works from the copy on the phone, so no network is needed.
 */
public class Reminders extends JobService {
    private static final int JOB_ID = 3;
    private static final String CHANNEL = "due";

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(JOB_ID) != null) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, Reminders.class))
                .setPeriodic(3 * 60 * 60 * 1000L)
                .setPersisted(true)
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                check(getApplicationContext());
            } catch (RuntimeException ignored) {
                // a reminder is never worth a crash
            }
            jobFinished(params, false);
        }, "fin-remind").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }

    static void check(Context c) {
        if (LocalTime.now().getHour() < 8) return;
        if (!Store.prefs(c).getBoolean("remind", true)) return;       // switched off in settings
        String today = LocalDate.now().toString();
        if (today.equals(Store.prefs(c).getString("reminded_on", ""))) return;
        if (Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        Ledger L = Ledger.load(c);
        if (!L.loaded) return;
        List<String> lines = new ArrayList<>();
        for (Wealth.Due d : L.w.due(15)) {
            long days = ChronoUnit.DAYS.between(LocalDate.now(), Wealth.date(d.date));
            String amt = d.amount == null || d.amount.signum() == 0 ? "" : " " + L.fmt(d.amount);
            if (d.rec != null) {
                boolean premium = "premium".equals(d.rec.kind);
                if (days < 0) lines.add(d.name + amt + " is overdue");
                else if (days == 0) lines.add(d.name + amt + " is due today");
                else if (premium && days <= 7) lines.add(d.name + amt + " is due " + WealthUi.shortDate(d.date));
            } else if (d.fd != null && days <= 7) {
                lines.add(d.fd.account + (days <= 0 ? " has matured" : " matures " + WealthUi.shortDate(d.date)) + amt);
            } else if (d.policy != null) {
                lines.add(d.name + " " + (days < 0 ? "was due " : "") + WealthUi.shortDate(d.date));
            }
        }
        if (lines.isEmpty()) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Payments due", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
        String title = lines.size() == 1 ? lines.get(0) : lines.size() + " things need you";
        String text = String.join("\n", lines);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(lines.size() == 1 ? "Tap to mark it paid" : lines.get(0) + "…")
                .setStyle(new Notification.BigTextStyle().bigText(lines.size() == 1 ? "Tap to mark it paid" : text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        nm.notify(1, n);
        Store.prefs(c).edit().putString("reminded_on", today).apply();
    }
}
