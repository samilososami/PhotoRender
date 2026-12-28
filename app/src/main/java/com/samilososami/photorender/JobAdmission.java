package com.samilososami.photorender;

import java.io.File;
import java.util.function.BiConsumer;

/** An unreadable unrelated project is not a render lock. A verified active job still is. */
final class JobAdmission {
  interface ReadStatus {
    String read(File d) throws Exception;
  }

  static boolean hasActive(
      Iterable<File> projects, ReadStatus read, BiConsumer<File, Exception> skipped) {
    for (File d : projects)
      try {
        String s = read.read(d);
        if ("queued".equals(s) || "rendering".equals(s)) return true;
      } catch (Exception e) {
        skipped.accept(d, e);
      }
    return false;
  }

  private JobAdmission() {}
}
