package com.samilososami.photorender;

import java.io.IOException;
import java.util.Map;

/** Resolve a user-selected source without mixing coordinate origins or silently dropping RGB. */
final class ReconSelection {
  static String sessionId(Object value) {
    if (!(value instanceof String)) return null;
    String id = ((String) value).trim();
    // A missing label cannot establish a shared coordinate origin. Legacy was the
    // old fallback label, not evidence that these poses came from the same pass.
    return id.isEmpty() || id.equalsIgnoreCase("legacy") || id.equalsIgnoreCase("unknown")
            || id.equalsIgnoreCase("null") || id.equalsIgnoreCase("true") || id.equalsIgnoreCase("false")
        ? null
        : id;
  }

  static double[] poseForSource(String resolved, double[] savedPose) {
    return resolved.startsWith("tracked:") ? savedPose : null;
  }

  static String resolve(String requested, int photos, int untracked, Map<String, Integer> groups)
      throws IOException {
    if ("photos".equals(requested)) {
      if (photos < 3)
        throw new IOException(
            "Photo-only reconstruction needs at least three complete, overlapping RGB views.");
      return "photos";
    }
    if (requested.startsWith("tracked:")) {
      String session = requested.substring("tracked:".length());
      if (sessionId(session) == null || groups.getOrDefault(session, 0) < 2)
        throw new IOException(
            "The chosen tracking session has fewer than two calibrated views. Choose another source"
                + " or capture more overlapping views.");
      return requested;
    }
    if (!"auto".equals(requested))
      throw new IOException(
          "Unknown reconstruction source. Choose a source in the project and try again.");
    if (groups.isEmpty()) return resolve("photos", photos, untracked, groups);
    if (groups.size() != 1 || untracked > 0)
      throw new IOException(
          "This project contains multiple tracking origins or ordinary photos. Choose a tracking"
              + " session or use all photos in photo-only mode.");
    return resolve("tracked:" + groups.keySet().iterator().next(), photos, untracked, groups);
  }
}
