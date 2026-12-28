package com.samilososami.photorender;

/** Convert a human frame number (1..N) to a zero-based inspector index. */
final class FrameNavigation {
  static int index(String value, int count) {
    String s = value == null ? "" : value.trim();
    if (count < 1 || !s.matches("[0-9]+")) return -1;
    try {
      long n = Long.parseLong(s);
      return n >= 1 && n <= count ? (int) n - 1 : -1;
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private FrameNavigation() {}
}
