package com.samilososami.photorender;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.CancellationException;
import org.json.JSONObject;

/** One local reconstruction at a time; renders in a scratch directory, preserving older results. */
public class ReconstructionService extends Service {
  static final String RUN = "photorender.RECONSTRUCT",
      CANCEL = "photorender.CANCEL",
      DIR = "scan_dir";
  static final String CHANNEL = "photorender_reconstruction_v1";
  static final int NOTICE = 7031;
  static volatile File current;
  private volatile boolean cancelling;
  private volatile RenderLifecycle lifecycle;
  private volatile Thread task;
  private volatile int percent;
  private volatile String stage = "Preparing reconstruction";
  private long lastSaved;
  private NotificationManager nm;

  @Override
  public void onCreate() {
    super.onCreate();
    nm = getSystemService(NotificationManager.class);
    NotificationChannel ch =
        new NotificationChannel(
            CHANNEL, "Local reconstruction", NotificationManager.IMPORTANCE_LOW);
    ch.setDescription("Progress and controls for on-device reconstruction");
    nm.createNotificationChannel(ch);
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  private static PendingIntent pi(
      Context c, File d, String action, boolean service, String jobToken) {
    Intent i =
        new Intent(c, service ? ReconstructionService.class : MainActivity.class)
            .setAction(action)
            .putExtra(DIR, d.getPath())
            .setData(
                new android.net.Uri.Builder()
                    .scheme("photorender")
                    .authority("scan")
                    .appendPath(d.getName())
                    .appendPath(jobToken == null ? "project" : jobToken)
                    .build());
    if (service) i.putExtra("jobToken", jobToken);
    int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    if (!service) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    return service
        ? PendingIntent.getService(c, 0, i, flags)
        : PendingIntent.getActivity(c, 0, i, flags);
  }

  private Notification notification(File d, String title, String detail, int p, boolean ongoing) {
    Notification.Builder b =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.pr_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(new Notification.BigTextStyle().bigText(detail))
            .setColor(0xff889643)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi(this, d, "photorender.OPEN", false, null));
    if (ongoing) {
      b.setOngoing(true).setProgress(100, Math.max(0, Math.min(100, p)), p < 1);
      RenderLifecycle job = lifecycle;
      if (job != null && job.active())
        b.addAction(
            new Notification.Action.Builder(null, "Cancel", pi(this, d, CANCEL, true, job.token))
                .build());
      if (Build.VERSION.SDK_INT >= 31)
        b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    } else b.setAutoCancel(true);
    return b.build();
  }

  @Override
  public int onStartCommand(Intent i, int flags, int id) {
    File d;
    try {
      d = ProjectStore.checked(this, i == null ? null : i.getStringExtra(DIR));
    } catch (Exception e) {
      if (task == null) stopSelf(id);
      return START_NOT_STICKY;
    }
    if (CANCEL.equals(i.getAction())) {
      cancelRequested(d, i.getStringExtra("jobToken"));
      if (task == null) stopSelf(id);
      return START_NOT_STICKY;
    }
    if (!RUN.equals(i.getAction())) {
      if (task == null) stopSelf(id);
      return START_NOT_STICKY;
    }
    if (task != null) {
      if (!d.equals(current))
        try {
          ProjectStore.patch(
              d,
              "status",
              "error",
              "stage",
              "Another project is reconstructing. Try again when it finishes.");
          ProjectStore.changed(this, d);
        } catch (Exception ignored) {
        }
      return START_NOT_STICKY;
    }
    try {
      JSONObject j = ProjectStore.read(d);
      String state = j.optString("status");
      if (!state.equals("queued")) {
        stopSelf(id);
        return START_NOT_STICKY;
      }
      current = d;
      String token = j.optString("jobToken", "");
      if (token.isEmpty()) {
        token = java.util.UUID.randomUUID().toString();
        ProjectStore.patch(d, "jobToken", token);
      }
      lifecycle = new RenderLifecycle(token);
      cancelling = false;
      percent = 0;
      stage = "Preparing reconstruction";
      String name = j.optString("name", "Project");
      String quality = j.optString("quality", "balanced");
      startForeground(
          NOTICE,
          notification(d, name, stage, 0, true),
          ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      ProjectStore.patch(
          d,
          "status",
          "rendering",
          "process",
          ProjectStore.PROCESS,
          "percent",
          0,
          "stage",
          stage,
          "jobPhase",
          "active");
      ProjectStore.changed(this, d);
      task = new Thread(() -> work(d, quality, name), "photoreconstruction");
      task.start();
    } catch (Exception e) {
      try {
        ProjectStore.patch(d, "status", "error", "stage", ProjectStore.message(e));
        ProjectStore.changed(this, d);
      } catch (Exception ignored) {
      }
      current = null;
      stopForeground(STOP_FOREGROUND_REMOVE);
      stopSelf();
    }
    return START_NOT_STICKY;
  }

  private synchronized void cancelRequested(File d, String token) {
    RenderLifecycle job = lifecycle;
    if (!d.equals(current) || job == null || !job.cancel(token)) return;
    cancelling = true;
    persistNotify(d, percent, "Stopping after the current operation", true);
    Thread t = task;
    if (t != null) t.interrupt();
  }

  private synchronized void beginPublication(File d) {
    checkCancel();
    RenderLifecycle job = lifecycle;
    if (job == null || !job.beginCommit()) throw new CancellationException();
    persistNotify(d, 99, "Saving final model", true);
  }

  private synchronized void finishOutcome(File d, String outcome, String details, int progress)
      throws Exception {
    // This write and cancelRequested use the same lock. No accepted late cancel can replace it.
    RenderLifecycle job = lifecycle;
    if (job != null) job.finish();
    ProjectStore.patch(
        d,
        "status",
        outcome,
        "stage",
        details,
        "percent",
        progress,
        "jobPhase",
        "finished",
        "rendered",
        outcome.equals("complete")
            ? System.currentTimeMillis()
            : ProjectStore.read(d).optLong("rendered", 0));
  }

  private synchronized void persistNotify(File d, int p, String text, boolean force) {
    RenderLifecycle job = lifecycle;
    if (job == null || job.finished() || (!force && !job.active())) return;
    long now = SystemClock.elapsedRealtime();
    boolean changed = !stage.equals(text) || p != percent;
    if (!force && (!changed || (now - lastSaved < 500 && p < 100))) return;
    percent = Math.max(0, Math.min(100, p));
    stage = text == null ? "Reconstructing" : text;
    lastSaved = now;
    try {
      ProjectStore.patch(
          d,
          "status",
          "rendering",
          "percent",
          percent,
          "stage",
          stage,
          "process",
          ProjectStore.PROCESS,
          "jobPhase",
          job.finalizing() ? "finalizing" : job.cancelled() ? "cancelling" : "active");
      String name = ProjectStore.read(d).optString("name", "Project");
      nm.notify(NOTICE, notification(d, name, stage, percent, true));
      ProjectStore.changed(this, d);
    } catch (Exception e) {
      android.util.Log.w("PhotoRender", "Progress not saved", e);
    }
  }

  static synchronized void restorePublished(File d) throws Exception {
    File marker = new File(new File(d, ".render-work"), "publishing");
    if (marker.exists())
      RenderFiles.restore(d, "complete".equals(ProjectStore.read(d).optString("status")));
  }

  private void checkCancel() {
    if (cancelling || Thread.currentThread().isInterrupted()) throw new CancellationException();
  }

  private void work(File d, String quality, String name) {
    File tmp = new File(d, ".render-work");
    String end = "Reconstruction stopped";
    boolean ok = false;
    PowerManager.WakeLock cpu = null;
    try {
      android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
      // A foreground service does not by itself keep the CPU awake with the screen off.
      // Bound the lease even if a vendor inference runtime stops responding.
      if (checkSelfPermission(android.Manifest.permission.WAKE_LOCK)
          == android.content.pm.PackageManager.PERMISSION_GRANTED) {
        cpu =
            getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhotoRender:reconstruction");
        cpu.setReferenceCounted(false);
        cpu.acquire(45L * 60L * 1000L);
      }
      restorePublished(d);
      if (tmp.exists()) ProjectStore.erase(tmp);
      File outFrames = new File(tmp, "frames");
      if (!outFrames.mkdirs()) throw new IOException("Could not prepare reconstruction files.");
      RenderFiles.linkOrCopy(new File(d, "project.json"), new File(tmp, "project.json"));
      java.util.Set<String> excluded = ProjectStore.exclusions(ProjectStore.read(d));
      File[] files = new File(d, "frames").listFiles();
      if (files == null) throw new IOException("No source frames found.");
      for (File f : files) {
        checkCancel();
        String n = f.getName();
        if (f.isFile()
            && !n.startsWith(".")
            && !n.endsWith(".tmp")
            && SelectedFrames.used(f, excluded)) RenderFiles.linkOrCopy(f, new File(outFrames, n));
      }
      Reconstruction.run(
          this,
          tmp,
          quality,
          new Reconstruction.Progress() {
            public boolean cancelled() {
              return cancelling || Thread.currentThread().isInterrupted();
            }

            public void update(int p, String s) {
              checkCancel();
              persistNotify(d, Math.min(99, p), s, false);
            }
          });
      checkCancel();
      if (!ProjectStore.hasModel(tmp))
        throw new IOException("No 3D geometry was produced. Your source frames are safe.");
      JSONObject result =
          new JSONObject(
              new String(
                  Files.readAllBytes(new File(tmp, "result.json").toPath()),
                  java.nio.charset.StandardCharsets.UTF_8));
      if (result.optInt("vertices", 0) < 1)
        throw new IOException("No usable points in this reconstruction.");
      checkCancel();
      RenderFiles.checkpoint(d, tmp);
      beginPublication(d);
      RenderFiles.publish(d, tmp);
      end = "Reconstruction complete";
      finishOutcome(d, "complete", end, 100);
      ok = true;
    } catch (Throwable e) {
      boolean cancelled;
      synchronized (this) {
        cancelled =
            cancelling || e instanceof CancellationException || e instanceof InterruptedException;
        RenderLifecycle job = lifecycle;
        if (job != null) job.finish();
      }
      // An accepted cancellation interrupts the worker. Recovery must not inherit that interrupt.
      Thread.interrupted();
      end =
          cancelled
              ? "Cancelled. Your source frames are safe."
              : e instanceof OutOfMemoryError
                  ? "Device memory ran low. Try Balanced quality or fewer frames."
                  : ProjectStore.message(e);
      boolean repaired = true;
      try {
        restorePublished(d);
      } catch (Exception failedRestore) {
        repaired = false;
        end =
            "Previous model recovery is pending. Source frames are safe; reopen the project to"
                + " recover it.";
        android.util.Log.e("PhotoRender", "Cannot restore previous output yet", failedRestore);
      }
      try {
        finishOutcome(d, cancelled && repaired ? "draft" : "error", end, 0);
      } catch (Exception failedWrite) {
        android.util.Log.e("PhotoRender", "Cannot save job outcome", failedWrite);
      }
    } finally {
      if (cpu != null && cpu.isHeld())
        try {
          cpu.release();
        } catch (RuntimeException ignored) {
        }
      Thread.interrupted();
      try {
        if (ok || !new File(tmp, "publishing").exists()) ProjectStore.erase(tmp);
      } catch (Exception ignored) {
      }
      final String details = end;
      final boolean complete = ok;
      new Handler(Looper.getMainLooper())
          .post(
              () -> {
                task = null;
                current = null;
                stopForeground(STOP_FOREGROUND_REMOVE);
                if (!cancelling)
                  try {
                    nm.notify(
                        d.getName().hashCode(),
                        notification(
                            d,
                            name,
                            complete ? "3D model ready. Tap to open the project." : details,
                            0,
                            false));
                  } catch (Exception ignored) {
                  }
                ProjectStore.changed(this, d);
                stopSelf();
              });
    }
  }

  @Override
  public void onDestroy() {
    Thread t = task;
    RenderLifecycle job = lifecycle;
    if (t != null && job != null && job.cancel(job.token)) {
      cancelling = true;
      t.interrupt();
    }
    super.onDestroy();
  }
}
