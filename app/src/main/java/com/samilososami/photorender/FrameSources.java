package com.samilososami.photorender;

import java.util.*;

/**
 * Selection policy for recorded camera passes. Counts describe eligible source metadata, not a
 * reconstruction result.
 */
final class FrameSources {
  static final String AUTO = "auto", PHOTOS = "photos", TRACKED = "tracked:";
  int unreadable, untracked, total;
  final LinkedHashMap<String, Integer> passes = new LinkedHashMap<>();

  void photo() {
    total++;
    untracked++;
  }

  void tracked(String session) {
    total++;
    String id = session == null || session.trim().isEmpty() ? "legacy" : session;
    passes.put(id, passes.getOrDefault(id, 0) + 1);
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
    final String source;
    final int count, passNumber;

    Choice(String source, int count, int index) {
      this.source = source;
      this.count = count;
      passNumber = index;
    }
  }

  List<Choice> choices() {
    List<Choice> choices = new ArrayList<>();
    int i = 0;
    for (Map.Entry<String, Integer> pass : passes.entrySet()) {
      i++;
      if (pass.getValue() >= 2)
        choices.add(new Choice(TRACKED + pass.getKey(), pass.getValue(), i));
    }
    if (total >= 3) choices.add(new Choice(PHOTOS, total, 0));
    return choices;
  }
}
