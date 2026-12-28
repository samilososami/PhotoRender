package com.samilososami.photorender;

import java.io.IOException;

/** A document-picker result belongs only to its original launch target, never current navigation. */
final class PhotoPickTarget {
  interface Checked<T> { T check(String path) throws Exception; }

  static <T> T resolve(String pendingPath, boolean accepted, Checked<T> checked) throws Exception {
    if (!accepted) return null;
    if (pendingPath == null || pendingPath.trim().isEmpty())
      throw new IOException("The original photo import project is unavailable. No photos were imported.");
    return checked.check(pendingPath);
  }

  private PhotoPickTarget() {}
}
