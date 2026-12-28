package com.samilososami.photorender;

import java.io.File;

/** Test source-based import completion/cold recovery independent of Android UI. */
public final class ImportRevisionTest {
  static void check(boolean yes, String message) {
    if (!yes) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    File[] old = {new File("00001.json"), new File("00002.json")};
    String hash = FrameRevision.of(old);
    ImportRevision.Outcome zero = ImportRevision.reconcile(2, hash, old, true, false, 0, 0, "");
    check(!zero.changed && zero.status("complete").equals("complete")
        && zero.stage("Original ready stage", true).equals("Original ready stage")
        && zero.feedback.equals("Import interrupted. 0 photos imported. Select any remaining photos again."),
        "cold zero-commit preserves completed status and exact stage");
    File[] added = {old[0], old[1], new File("00003.json")};
    ImportRevision.Outcome cold = ImportRevision.reconcile(2, hash, added, true, false, 0, 0, "");
    check(cold.changed && cold.status("complete").equals("draft")
        && cold.stage("Original ready stage", true).equals("Source photos changed. Previous model retained.")
        && cold.feedback.contains("1 photo imported."), "cold append marks previous model stale");
    ImportRevision.Outcome duplicates = ImportRevision.reconcile(2, hash, new File[]{old[1], old[0]}, false, false, 2, 1, "Unreadable item.");
    check(!duplicates.changed && duplicates.status("error").equals("error")
        && duplicates.stage("Prior reconstruction error", true).equals("Prior reconstruction error")
        && duplicates.status("complete").equals("complete")
        && duplicates.feedback.equals("0 photos imported. 2 duplicates ignored. 1 skipped. Unreadable item."),
        "duplicate-only / skipped import preserves prior state and exact error stage; feedback independent");
    ImportRevision.Outcome stop = ImportRevision.reconcile(2, hash, old, false, true, 0, 0, "");
    check(!stop.changed && stop.feedback.equals("Stopped. 0 photos imported.") && stop.status("error").equals("error"),
        "stop before commit is not a source change");
    ImportRevision.Outcome normal = ImportRevision.reconcile(2, hash, added, false, false, 1, 0, "");
    check(normal.changed && normal.feedback.equals("1 photo imported. 1 duplicate ignored.")
        && normal.status("error").equals("draft"), "normal append after prior error supersedes status");
    ImportRevision.Outcome replaced = ImportRevision.reconcile(2, hash, new File[]{old[0], added[2]}, true, false, 0, 0, "");
    check(replaced.changed && replaced.feedback.contains("Saved source photos changed."), "different IDs despite same count");
    ImportRevision.Outcome legacy = ImportRevision.reconcile(null, "", old, true, false, 0, 0, "");
    check(legacy.changed && legacy.feedback.contains("revision wasn't recorded"), "legacy unknown checkpoint honest uncertainty");
    System.out.println("PASS: import checkpoint cold zero/append, duplicate-only error/complete preservation, stopped, skipped, changed IDs, legacy uncertainty.");
  }
}
