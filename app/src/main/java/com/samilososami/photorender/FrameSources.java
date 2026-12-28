package com.samilososami.photorender;

import java.util.*;

/** Selected eligibility and a separate catalog of tracking passes recorded in the whole project. */
final class FrameSources {
  static final String AUTO = "auto", PHOTOS = "photos", TRACKED = "tracked:";
  int unreadable, untracked, total, unknownOrigin;
  final LinkedHashMap<String, Integer> passes = new LinkedHashMap<>();
  private final LinkedHashMap<String, Pass> catalog = new LinkedHashMap<>();

  static final class Pass {
    final String session, firstFrame;
    final int number;

    Pass(String session, String firstFrame, int number) {
      this.session = session;
      this.firstFrame = firstFrame;
      this.number = number;
    }

    String identity() {
      return "Pass " + number + (firstFrame.isEmpty() ? "" : " · starts frame " + firstFrame);
    }
  }

  void photo() {
    photo(true);
  }

  void photo(boolean included) {
    if (included) {
      total++;
      untracked++;
    }
  }

  void unknownOrigin(boolean included) {
    if (included) unknownOrigin++;
    photo(included);
  }

  void invalid(boolean included) {
    if (included) unreadable++;
  }

  void tracked(String session) {
    tracked(session, "", true);
  }

  void tracked(String session, String frameId, boolean included) {
    String id = ReconSelection.sessionId(session);
    if (id == null) {
      unknownOrigin(included);
      return;
    }
    // The full inventory is visited in original frame order, even for excluded records.
    if (!catalog.containsKey(id)) catalog.put(id, new Pass(id, frameId, catalog.size() + 1));
    if (included) {
      total++;
      passes.put(id, passes.getOrDefault(id, 0) + 1);
    }
  }

  Pass pass(String session) {
    return catalog.get(ReconSelection.sessionId(session));
  }

  int trackedCount() {
    return total - untracked;
  }

  boolean mixed() {
    return trackedCount() > 0 && (untracked > 0 || passes.size() > 1);
  }

  boolean possible() {
    return total >= 3 || passes.values().stream().anyMatch(n -> n >= 2);
  }

  boolean allowed(String source) {
    if (source == null) return false;
    try {
      ReconSelection.resolve(source, total, untracked, passes);
      return true;
    } catch (java.io.IOException e) {
      return false;
    }
  }

  static final class Choice {
    final String source, firstFrame;
    final int count, passNumber;

    Choice(String source, int count, int index, String firstFrame) {
      this.source = source;
      this.count = count;
      passNumber = index;
      this.firstFrame = firstFrame;
    }
  }

  List<Choice> choices() {
    List<Choice> choices = new ArrayList<>();
    for (Pass pass : catalog.values()) {
      int count = passes.getOrDefault(pass.session, 0);
      if (count >= 2)
        choices.add(new Choice(TRACKED + pass.session, count, pass.number, pass.firstFrame));
    }
    if (total >= 3) choices.add(new Choice(PHOTOS, total, 0, ""));
    return choices;
  }
}
