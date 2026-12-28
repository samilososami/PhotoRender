package com.samilososami.photorender;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONObject;

/**
 * Test APK only: exact cancellation intent sender from the target UID, with a genuine synthetic
 * prior model.
 */
public final class HomeServiceRunner {
  private final Instrumentation instrumentation;
  private final Bundle args;

  public HomeServiceRunner(Instrumentation instrumentation, Bundle args) {
    this.instrumentation = instrumentation;
    this.args = args;
  }

  private void out(String s) {
    Bundle b = new Bundle();
    b.putString("stream", s + "\n");
    instrumentation.sendStatus(1, b);
  }

  private void check(boolean b, String message) {
    if (!b) throw new AssertionError(message);
  }

  private String hash(File... files) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    Arrays.sort(files, Comparator.comparing(File::getName));
    byte[] buf = new byte[65536];
    for (File f : files) {
      if (!f.isFile()) continue;
      digest.update(f.getName().getBytes(StandardCharsets.UTF_8));
      try (InputStream in = new FileInputStream(f)) {
        int n;
        while ((n = in.read(buf)) != -1) digest.update(buf, 0, n);
      }
    }
    return android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP);
  }

  private String modelHash(File d) throws Exception {
    return hash(new File(d, "model.ply"), new File(d, "result.json"));
  }

  private String inputHash(File d) throws Exception {
    return hash(Objects.requireNonNull(new File(d, "frames").listFiles()));
  }

  private boolean until(java.util.function.BooleanSupplier ready, long timeout) {
    long end = SystemClock.elapsedRealtime() + timeout;
    while (SystemClock.elapsedRealtime() < end) {
      if (ready.getAsBoolean()) return true;
      SystemClock.sleep(10);
    }
    return false;
  }

  private JSONObject record(File d) {
    try {
      return ProjectStore.read(d);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private String state(File d) {
    return record(d).optString("status");
  }

  private void queue(Context c, File d, String token, String quality) throws Exception {
    check(
        until(() -> ReconstructionService.current == null, 10000),
        "previous service still running");
    ProjectStore.patch(
        d,
        "status",
        "queued",
        "queuedAt",
        System.currentTimeMillis(),
        "process",
        ProjectStore.PROCESS,
        "percent",
        0,
        "stage",
        "QA preparing",
        "jobToken",
        token,
        "jobPhase",
        "active",
        "quality",
        quality,
        "reconstructionSource",
        "auto");
    c.startForegroundService(
        new Intent(c, ReconstructionService.class)
            .setAction(ReconstructionService.RUN)
            .putExtra("scan_dir", d.getPath()));
    check(
        until(
            () ->
                state(d).equals("rendering")
                    || state(d).equals("error")
                    || state(d).equals("complete"),
            15000),
        "service did not start");
    check(state(d).equals("rendering"), "fixture did not remain rendering: " + record(d));
  }

  private void cancel(Context c, File d, String token) {
    c.startService(
        new Intent(c, ReconstructionService.class)
            .setAction(ReconstructionService.CANCEL)
            .putExtra("scan_dir", d.getPath())
            .putExtra("jobToken", token));
  }

  public void run() {
    Bundle result = new Bundle();
    try {
      String id = args.getString("scan", "");
      check(id.matches("[0-9a-f-]{36}"), "Only isolated UUID QA project accepted");
      Context c = instrumentation.getTargetContext();
      File d = ProjectStore.checked(c, new File(ProjectStore.root(c), id).getPath());
      JSONObject j = record(d);
      check(
          j.optBoolean("synthetic")
              && j.optString("name").startsWith("QA Home ")
              && ProjectStore.hasModel(d),
          "Only genuine synthetic QA project with prior model accepted");
      Intent show =
          new Intent(c, MainActivity.class)
              .setAction("photorender.OPEN")
              .putExtra("scan_dir", d.getPath())
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      android.app.Activity a = instrumentation.startActivitySync(show);
      instrumentation.waitForIdleSync();
      SystemClock.sleep(250);
      String inputs = inputHash(d), previous = modelHash(d), first = UUID.randomUUID().toString();
      queue(c, d, first, "detail");
      cancel(c, d, first);
      check(
          until(
              () ->
                  state(d).equals("draft")
                      || state(d).equals("error")
                      || state(d).equals("complete"),
              60000),
          "active cancel didn't settle");
      check(
          until(() -> ReconstructionService.current == null, 10000),
          "cancelled service didn't stop");
      check(
          state(d).equals("draft") && record(d).optString("stage").startsWith("Cancelled"),
          "active cancel not accepted: " + record(d));
      check(
          inputs.equals(inputHash(d)) && previous.equals(modelHash(d)),
          "cancel changed previous model or inputs");
      out("PASS accepted generation cancel; previous genuine model and source hashes unchanged");
      String second = UUID.randomUUID().toString();
      queue(c, d, second, "balanced");
      cancel(c, d, first);
      SystemClock.sleep(90);
      check(
          !"cancelling".equals(record(d).optString("jobPhase")),
          "stale token cancelled the new job");
      check(
          until(
              () ->
                  state(d).equals("complete")
                      || state(d).equals("error")
                      || state(d).equals("draft"),
              180000),
          "replacement didn't settle");
      check(state(d).equals("complete"), "replacement failed after stale cancel: " + record(d));
      out("PASS old generation token ignored; current generation reached a real completed model");
      String committed = modelHash(d);
      cancel(c, d, second);
      check(
          until(() -> ReconstructionService.current == null, 10000),
          "late-cancel service cleanup stuck");
      SystemClock.sleep(300);
      check(
          state(d).equals("complete")
              && record(d).optInt("percent") == 100
              && committed.equals(modelHash(d))
              && inputs.equals(inputHash(d)),
          "late token damaged the committed model/status");
      out(
          "PASS exact late cancellation intent ignored after durable completion; no stranded render"
              + " or changed input/model");
      a.finish();
      result.putString("stream", "\nHOME_SERVICE_PASS\n");
      instrumentation.finish(1, result);
    } catch (Throwable failure) {
      result.putString(
          "stream", "\nHOME_SERVICE_FAIL " + android.util.Log.getStackTraceString(failure) + "\n");
      instrumentation.finish(0, result);
    }
  }
}
