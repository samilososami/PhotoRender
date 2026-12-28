package com.samilososami.photorender;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/** Host coverage for the exact source planner and render-generation gate used by Android. */
public class SourceAndLifecycleTest {
  static void check(boolean value, String what) {
    if (!value) throw new AssertionError(what);
  }

  public static void main(String[] args) throws Exception {
    FrameSources mixed = new FrameSources();
    mixed.tracked("smallPass");
    mixed.tracked("smallPass");
    for (int i = 0; i < 30; i++) mixed.photo();
    check(mixed.total == 32 && mixed.untracked == 30 && mixed.trackedCount() == 2, "source counts");
    check(mixed.mixed() && !mixed.allowed(FrameSources.AUTO), "mixed not silent auto");
    check(
        mixed.choices().size() == 2
            && mixed.choices().get(0).source.equals("tracked:smallPass")
            && mixed.choices().get(0).count == 2
            && mixed.choices().get(1).source.equals("photos")
            && mixed.choices().get(1).count == 32,
        "explicit choice counts");
    mixed.tracked("secondPass");
    mixed.tracked("secondPass");
    check(
        mixed.choices().size() == 3 && !mixed.allowed("tracked:missing"),
        "separate passes never merged");
    FrameSources split = new FrameSources();
    split.tracked("a");
    split.tracked("b");
    check(
        !split.possible() && !split.allowed("auto"),
        "two frames in distinct origins cannot reconstruct");
    split.photo();
    check(
        split.possible() && split.choices().size() == 1 && split.allowed("photos"),
        "explicit relative-scale only");
    FrameSources photos = new FrameSources();
    photos.photo();
    photos.photo();
    check(!photos.possible(), "minimum photo frames");
    photos.photo();
    check(photos.allowed("auto"), "pure photos automatic");
    FrameSources tracked = new FrameSources();
    tracked.tracked(null);
    tracked.tracked("");
    check(
        tracked.allowed("auto") && tracked.allowed("tracked:legacy"),
        "single legacy tracking session automatic");
    FrameSources invalid = new FrameSources();
    invalid.unreadable = 5;
    invalid.photo();
    check(!invalid.possible(), "bad metadata not a count toward minimum");

    RenderLifecycle first = new RenderLifecycle("old");
    check(!first.cancel("other"), "old notification token cannot cancel different job");
    check(first.beginCommit(), "mark publication boundary");
    check(!first.cancel("old"), "late cancel cannot alter publication");
    first.finish();
    check(!first.cancel("old") && first.finished(), "late cancel ignored after complete");
    RenderLifecycle stopped = new RenderLifecycle("next");
    check(stopped.cancel("next") && !stopped.beginCommit(), "cancel before boundary wins");
    stopped.finish();
    check(!stopped.cancel("next"), "repeat cancel ignored");
    for (int i = 0; i < 200; i++) {
      RenderLifecycle job = new RenderLifecycle("race");
      CountDownLatch ready = new CountDownLatch(1);
      AtomicBoolean cancelled = new AtomicBoolean(), committed = new AtomicBoolean();
      Thread a =
          new Thread(
              () -> {
                try {
                  ready.await();
                  cancelled.set(job.cancel("race"));
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              });
      Thread b =
          new Thread(
              () -> {
                try {
                  ready.await();
                  committed.set(job.beginCommit());
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              });
      a.start();
      b.start();
      ready.countDown();
      a.join();
      b.join();
      check(cancelled.get() != committed.get(), "exactly one cancellation/commit wins");
    }
    File malformed = new File("malformed"),
        healthy = new File("healthy"),
        active = new File("active");
    List<File> logged = new ArrayList<>();
    JobAdmission.ReadStatus status =
        d -> {
          if (d.equals(malformed)) throw new IOException("invalid json");
          return d.equals(active) ? "rendering" : "draft";
        };
    check(
        !JobAdmission.hasActive(List.of(malformed, healthy), status, (d, e) -> logged.add(d))
            && logged.equals(List.of(malformed)),
        "broken sibling doesn't block or disappear");
    check(
        JobAdmission.hasActive(List.of(malformed, healthy, active), status, (d, e) -> {}),
        "actual render still blocks");

    double[] f = FocalEstimate.from35mm(50, 600, 800),
        rotated = FocalEstimate.from35mm(50, 800, 600);
    check(
        f != null
            && rotated != null
            && Math.abs(f[0] - rotated[0]) < 1e-10
            && f[2] == 299.5
            && f[3] == 399.5,
        "EXIF rotation invariant focal and principal point");
    double[] scaled = FocalEstimate.from35mm(50, 300, 400);
    check(Math.abs(f[0] / 2 - scaled[0]) < 1e-10, "working-copy scale");
    for (double bad : new double[] {Double.NaN, 0, -12, 9999, 3})
      check(
          FocalEstimate.from35mm(bad, 600, 800) == null, "unknown or implausible focal is ignored");
    System.out.println(
        "PASS: mixed source policy, distinct sessions/minimum, 200 generation races,"
            + " corrupt-sibling admission, EXIF focal estimate.");
  }
}
