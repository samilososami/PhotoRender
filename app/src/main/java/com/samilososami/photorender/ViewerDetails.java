package com.samilososami.photorender;

import java.util.Locale;

/** Facts about the displayed mesh only; an empty selection must never borrow source bounds. */
final class ViewerDetails {
  static ViewerMesh shown(ViewerMesh original, ViewerMesh active) {
    return active != null ? active : original;
  }

  static String bounds(ViewerMesh shown, boolean metric) {
    if (shown.vertices() == 0) return "Unavailable for an empty selection.";
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 3; i++) {
      if (i > 0) text.append(" × ");
      text.append(String.format(Locale.US, "%.3g", shown.max[i] - shown.min[i]));
    }
    return text.append(metric ? " m" : " units").toString();
  }

  private ViewerDetails() {}
}
