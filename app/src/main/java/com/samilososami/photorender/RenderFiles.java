package com.samilososami.photorender;

import java.io.*;
import java.nio.file.*;

/**
 * Crash-recoverable multi-file publication. project.json is the commit record, written last by the
 * service.
 */
final class RenderFiles {
  static final String[] OUTPUTS = {
    "model.ply", "result.json", "model.obj", "model.glb", "model.mtl"
  };

  static void linkOrCopy(File source, File target) throws IOException {
    try {
      Files.createLink(target.toPath(), source.toPath());
    } catch (IOException | UnsupportedOperationException ex) {
      Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
  }

  static void checkpoint(File dest, File tmp) throws IOException {
    File backup = new File(tmp, "previous");
    if (!backup.mkdir()) throw new IOException("Cannot save previous model.");
    // The marker is created only after every previous output has a recoverable copy.
    for (String n : OUTPUTS) {
      File target = new File(dest, n);
      if (target.isFile()) linkOrCopy(target, new File(backup, n));
    }
    if (!new File(tmp, "publishing").createNewFile())
      throw new IOException("Could not commit reconstruction.");
  }

  static void publish(File dest, File tmp) throws IOException {
    if (!new File(tmp, "publishing").isFile()) throw new IOException("No publication checkpoint.");
    for (String n : OUTPUTS) {
      File fresh = new File(tmp, n), target = new File(dest, n);
      if (fresh.exists())
        Files.move(
            fresh.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE);
      else Files.deleteIfExists(target.toPath());
    }
  }

  static synchronized void restore(File dest, boolean committed) throws IOException {
    File tmp = new File(dest, ".render-work"),
        backup = new File(tmp, "previous"),
        marker = new File(tmp, "publishing");
    if (!marker.exists()) return;
    if (!committed) {
      for (String n : OUTPUTS) {
        File prev = new File(backup, n), out = new File(dest, n);
        if (prev.exists()) {
          // Restore atomically even if this recovery process itself is killed.
          File restoring = new File(tmp, "restore-" + n);
          Files.deleteIfExists(restoring.toPath());
          linkOrCopy(prev, restoring);
          Files.move(
              restoring.toPath(),
              out.toPath(),
              StandardCopyOption.REPLACE_EXISTING,
              StandardCopyOption.ATOMIC_MOVE);
        } else Files.deleteIfExists(out.toPath());
      }
    }
    Files.deleteIfExists(marker.toPath());
  }

  private RenderFiles() {}
}
