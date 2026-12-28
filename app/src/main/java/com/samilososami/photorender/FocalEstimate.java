package com.samilososami.photorender;

/**
 * EXIF 35mm-equivalent focal length estimates only. No sensor-size inference or metric-pose claim.
 */
final class FocalEstimate {
  static double[] from35mm(double equivalentMm, int width, int height) {
    if (!Double.isFinite(equivalentMm)
        || equivalentMm < 10
        || equivalentMm > 400
        || width < 32
        || height < 32) return null;
    double f = equivalentMm * Math.hypot(width, height) / Math.hypot(36., 24.);
    if (f < .12 * width || f < .12 * height || f >= 12. * width || f >= 12. * height) return null;
    return new double[] {f, f, (width - 1) * .5, (height - 1) * .5};
  }

  private FocalEstimate() {}
}
