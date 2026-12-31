package com.maojieshenyou.app;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 神游安全 · KeepAliveJobService。 */
public class KeepAliveJobService extends JobService {
  @Override // android.app.job.JobService
  public boolean onStartJob(final JobParameters jobParameters) {
    if (!Master.isOn(this)) {
      return false;
    }
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                try {
                  KeepAlive.ensureEnabled(KeepAliveJobService.this);
                  SelfGuard.runGuard(KeepAliveJobService.this);
                } catch (Throwable unused) {
                }
                KeepAliveJobService.this.jobFinished(jobParameters, false);
              }
            });
    return true;
  }

  @Override // android.app.job.JobService
  public boolean onStopJob(JobParameters jobParameters) {
    return true;
  }
}
