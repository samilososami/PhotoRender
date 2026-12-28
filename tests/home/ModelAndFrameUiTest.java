package com.samilososami.photorender;

import java.io.File;

/** Host checks for exact source checkpoint, metadata display and frame-index input validation. */
public final class ModelAndFrameUiTest {
  static void check(boolean yes, String message) {
    if (!yes) throw new AssertionError(message);
  }

  static File f(String stem) {
    return new File(stem + ".json");
  }

  public static void main(String[] args) {
    File[] originals = {f("00001"), f("00003")};
    String snapshot = FrameRevision.of(originals);
    check(
        !FrameRevision.changed(2, snapshot, new File[] {originals[1], originals[0]}),
        "order-only variation must not invalidate completed model");
    check(
        FrameRevision.changed(2, snapshot, new File[] {originals[0], originals[1], f("00004")}),
        "new committed frame after cold death invalidates old model");
    check(
        FrameRevision.changed(2, snapshot, new File[] {originals[0], f("00004")}),
        "same count with changed durable IDs is detected");
    check(
        FrameRevision.changed(2, snapshot, new File[] {originals[0]}),
        "removed source ID invalidates old model");
    check(
        !FrameRevision.changed(2, "", originals)
            && FrameRevision.changed(2, "", new File[] {originals[0], originals[1], f("00004")}),
        "legacy count-only checkpoint handled without false demotion");
    check(
        FrameRevision.of(new File[0]).equals(FrameRevision.of(new File[0])),
        "empty baseline stable");
    check(
        FrameNavigation.index("251", 2000) == 250
            && FrameNavigation.index("1", 2000) == 0
            && FrameNavigation.index("2000", 2000) == 1999
            && FrameNavigation.index(" 00251 ", 2000) == 250,
        "navigation exact endpoints and arbitrary index");
    for (String invalid :
        new String[] {"", "0", "-1", "2001", "1.5", "1e2", "abc", "99999999999999999999999999999"})
      check(FrameNavigation.index(invalid, 2000) == -1, "invalid frame accepted: " + invalid);
    check(FrameNavigation.index("1", 0) == -1, "no frames means no destination");
    check(
        ModelFacts.metric(null) == null
            && ModelFacts.scale(null).equals("Unknown scale")
            && ModelFacts.metric("false") == null
            && ModelFacts.metric("true") == null
            && ModelFacts.metric(1) == null,
        "missing or malformed metric flag must be unknown, never relative");
    check(
        ModelFacts.scale(false).equals("Relative scale")
            && ModelFacts.scale(true).equals("Metric estimate"),
        "explicit scale flags differentiated");
    check(
        ModelFacts.count(null) == null
            && ModelFacts.count(-1) == null
            && ModelFacts.count("0") == null
            && ModelFacts.count(2.4) == null,
        "unknown counts not defaulted to zero");
    check(
        ModelFacts.count(0) == 0
            && ModelFacts.count(34242) == 34242
            && ModelFacts.count(67654.0) == 67654,
        "actual recorded integer geometry counts retained");
    System.out.println(
        "PASS: capture source checkpoint detects actual ID/count change without false demotion;"
            + " frame 251/endpoints/invalid inputs; unknown vs explicit scale and real geometry"
            + " counts.");
  }
}
