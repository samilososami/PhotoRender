package com.samilososami.photorender;

/** Missing geometry metadata is unknown, not zero or relative unless explicitly recorded. */
final class ModelFacts {
  static Boolean metric(Object value) {
    return value instanceof Boolean ? (Boolean) value : null;
  }

  static Integer count(Object value) {
    if (!(value instanceof Number)) return null;
    double n = ((Number) value).doubleValue();
    return Double.isFinite(n) && n >= 0 && n <= Integer.MAX_VALUE && n == Math.floor(n)
        ? (int) n
        : null;
  }

  static String scale(Object value) {
    Boolean metric = metric(value);
    return metric == null ? "Unknown scale" : metric ? "Metric estimate" : "Relative scale";
  }

  private ModelFacts() {}
}
