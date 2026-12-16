package app.fin.sms;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Sends queued SMS and changes, and refreshes the copy of your finances, when the phone is on Wi-Fi. Android runs it for us: right after a bank SMS
 * arrives (retrying with back-off), and every hour as a safety net.
 */
public class SyncJob extends JobService {
    private static final int JOB_NOW = 1;
    private static final int JOB_PERIODIC = 2;

    static void scheduleNow(Context c) {
        if (Store.phoneOnly(c)) {          // nothing to send anywhere: just save it on the phone
            Local.commit(c);
            return;
        }
        JobScheduler js = c.getSystemService(JobScheduler.class);
        js.schedule(new JobInfo.Builder(JOB_NOW, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build());
        schedulePeriodic(c);
    }

    static void schedulePeriodic(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(JOB_PERIODIC) != null) return;
        js.schedule(new JobInfo.Builder(JOB_PERIODIC, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPeriodic(60 * 60 * 1000L)
                .setPersisted(true)
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (Store.phoneOnly(this)) {
            Local.commit(this);
            return false;
        }
        new Thread(() -> {
            boolean done = Api.sync(getApplicationContext());
            // Retry later (with back-off) if messages are still waiting.
            boolean retry = !done && (Store.queue(getApplicationContext()).length() > 0
                    || Store.ops(getApplicationContext()).length() > 0)
                    && params.getJobId() == JOB_NOW;
            jobFinished(params, retry);
        }, "fin-sync").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return params.getJobId() == JOB_NOW;
    }
}
