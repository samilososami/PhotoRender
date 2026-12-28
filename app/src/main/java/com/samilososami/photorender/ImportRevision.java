package com.samilososami.photorender;

import java.io.File;

/** Derive import outcome from the durable source inventory, not the worker's volatile count. */
final class ImportRevision {
  static final class Outcome {
    final boolean changed;
    final String feedback;

    Outcome(boolean changed, String feedback) {
      this.changed = changed;
      this.feedback = feedback;
    }

    String status(String previous) {
      return changed ? "draft" : previous;
    }

    String stage(String previous, boolean model) {
      if (!changed) return previous;
      return "Source photos changed." + (model ? " Previous model retained." : "");
    }
  }

  static Outcome reconcile(
      Integer baseline, String revision, File[] committed, boolean interrupted,
      boolean stopped, int duplicates, int skipped, String reason) {
    // Old releases wrote importProcess without recording an inventory. We cannot prove their
    // prior model is still current, so use a conservative draft and explicitly say why.
    if (baseline == null || baseline < 0 || revision == null || revision.isEmpty()) {
      return new Outcome(
          true,
          "Import interrupted. The previous source revision wasn't recorded; saved photos and any"
              + " previous model are kept. Check source photos before reconstructing.");
    }
    boolean changed = FrameRevision.changed(baseline, revision, committed);
    int added = committed.length - baseline;
    String summary =
        (interrupted ? "Import interrupted. " : stopped ? "Stopped. " : "")
            + (added < 0 || (added == 0 && changed)
                ? "Saved source photos changed."
                : added + " photo" + (added == 1 ? "" : "s") + " imported.");
    if (duplicates > 0)
      summary += " " + duplicates + (duplicates == 1 ? " duplicate" : " duplicates") + " ignored.";
    if (skipped > 0) summary += " " + skipped + " skipped.";
    if (reason != null && !reason.isEmpty()) summary += " " + reason;
    if (interrupted) summary += " Select any remaining photos again.";
    return new Outcome(changed, summary);
  }

  private ImportRevision() {}
}
