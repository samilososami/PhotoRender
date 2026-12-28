package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.io.IOException;
import java.util.*;

/**
 * Camera depth is an estimate, even when adjacent maps agree. Check a bounded
 * selection against image parallax without letting the estimated maps choose the depth
 * interval or veto the independent stereo. This is a conservative rejection test, not
 * a universal accuracy check. No candidate pixels are fused or substituted.
 */
final class ReconStereoChallenge {
  static boolean challengeable(View a) {
    if (!a.metric) return false;
    int estimated = 0, measured = 0;
    for (byte kind : a.support) {
      if (kind == SMOOTHED) estimated++;
      else if (kind == SENSOR) measured++;
    }
    // Never change the measured-depth route. In ordinary captured frames the entire
    // recorded map has one provenance. Probe sparse footprints only when they
    // could possibly satisfy the existing absolute contradiction count.
    return estimated >= 64 && measured == 0;
  }

  static boolean hasChallengeEstimates(List<View> views) {
    int count = 0;
    for (View a : views) if (challengeable(a) && ++count >= 2) return true;
    return false;
  }

  private static View blank(View a) {
    View probe = new View(a.id, a.w, a.h, a.rgb, a.k);
    probe.r = a.r;
    probe.c = a.c;
    probe.metric = a.metric;
    // Sparse tracked features are independent calibration anchors. No automatic depth,
    // support, estimated range, or predicted pixels copy into this challenger.
    probe.featureDepth = a.featureDepth;
    return probe;
  }

  // For a small footprint, only add a new veto when the prior itself has enough
  // cross-view support that it could survive as geometry. An isolated erroneous
  // patch which already has no witness should remain for the usual fusion gates.
  private static boolean priorWitness(View a, double[] point, List<View> near, double[] uv) {
    for (View b : near) {
      if (!distinctWitness(a, b, point)) continue;
      b.project(point, uv);
      int j = b.index(uv[0], uv[1]);
      if (uv[2] > 0 && j >= 0 && b.support[j] >= STEREO
          && Math.abs(b.z[j] - uv[2]) <= Math.max(.022, uv[2] * .075)) return true;
    }
    return false;
  }

  static final class Result {
    int tested, verified, conflictingViews;
    boolean contradictory;
  }

  static Result evaluate(List<View> views, int limit, Tick tick) throws Exception {
    Result out = new Result();
    ArrayList<View> candidates = new ArrayList<>();
    for (View a : views) if (challengeable(a)) candidates.add(a);
    if (candidates.size() < 2) return out;
    int cap = Math.max(2, Math.min(6, limit));
    ArrayList<View> probes = new ArrayList<>(), selected = new ArrayList<>();
    Set<View> included = Collections.newSetFromMap(new IdentityHashMap<>());
    // Pair each spread probe with a nearby estimated view where possible. Therefore
    // a large orbit doesn't waste all probes on views with no mutual overlap.
    for (int id : spread(candidates.size())) {
      tick.run();
      View a = candidates.get(id);
      if (!included.add(a)) continue;
      View probe = blank(a);
      selected.add(a);
      probes.add(probe);
      if (probes.size() >= cap) break;
      for (View b : neighbors(probe, candidates, 7, true)) {
        if (!included.add(b)) continue;
        selected.add(b);
        probes.add(blank(b));
        break;
      }
      if (probes.size() >= cap) break;
    }
    for (View probe : probes) {
      tick.run();
      // Balanced hypotheses bound additional runtime even for Detail. The wide search
      // is computed by the same matcher from the sparse features or camera geometry.
      ReconStereo.estimate(probe, views, false, tick);
      out.tested++;
    }
    int[] stats = ReconScene.verify(probes, tick);
    out.verified = stats[STEREO];
    if (out.verified < 128) return out;

    double[] point = new double[3], prior = new double[3], uv = new double[3], old = new double[3], witnessUv = new double[3];
    ArrayList<View> conflicting = new ArrayList<>();
    for (int k = 0; k < probes.size(); k++) {
      tick.run();
      View probe = probes.get(k), a = selected.get(k);
      List<View> near = neighbors(probe, probes, 8);
      int estimated = 0;
      for (byte kind : a.support) if (kind == SMOOTHED) estimated++;
      // A 65% conflict in a >=16% footprint necessarily qualifies for the
      // earlier 10%-of-image guard; only inspect potential fusion for smaller footprints.
      boolean smallFootprint = estimated < a.n * .16;
      List<View> priorNear = smallFootprint ? neighbors(a, views, 8) : Collections.emptyList();
      int supported = 0, conflicts = 0;
      int candidateSupport = 0, contradictedSupport = 0;
      int[] cells = new int[16];
      for (int i = 0; i < a.n; i++) {
        if ((i & 4095) == 0) tick.run();
        if (a.support[i] != SMOOTHED) continue;
        if (smallFootprint) a.world(i % a.w, i / a.w, a.z[i], prior);
        boolean potentiallyFused = smallFootprint && priorWitness(a, prior, priorNear, witnessUv);
        if (potentiallyFused) candidateSupport++;
        if (probe.support[i] != STEREO) continue;
        supported++;
        // Require gross depth disagreement rather than rejecting modest depth noise.
        if (Math.abs(probe.z[i] - a.z[i]) <= .25 * Math.min(probe.z[i], a.z[i])) continue;
        probe.world(i % a.w, i / a.w, probe.z[i], point);
        if (!smallFootprint) a.world(i % a.w, i / a.w, a.z[i], prior);
        boolean independent = false;
        for (View b : near) {
          if (!distinctWitness(probe, b, point)) continue;
          b.project(point, uv);
          int j = b.index(uv[0], uv[1]);
          if (uv[2] <= 0 || j < 0 || b.support[j] != STEREO
              || Math.abs(b.z[j] - uv[2]) > Math.max(.022, uv[2] * .075)) continue;
          b.project(prior, old);
          // Depth discrepancy must actually move the projected image feature by more
          // than the local patch uncertainty, not just imply a large radial Z difference.
          if (old[2] > 0 && Math.hypot(old[0] - uv[0], old[1] - uv[1]) >= 2.5) {
            independent = true;
            break;
          }
        }
        if (!independent) continue;
        conflicts++;
        if (potentiallyFused) contradictedSupport++;
        cells[(i / a.w * 4 / a.h) * 4 + (i % a.w * 4 / a.w)]++;
      }
      int spread = 0;
      for (int n : cells) if (n >= 12) spread++;
      boolean substantial = conflicts >= a.n * .10 && conflicts >= estimated * .30;
      // A mostly wrong, corroborated estimated footprint can supply the entire
      // resulting mesh even if it occupies <10% of the camera image. Maintain
      // the spatial spread, absolute count and independent-parallax requirements.
      boolean footprint = smallFootprint && conflicts >= estimated * .65
          && contradictedSupport >= 64 && contradictedSupport >= candidateSupport * .70;
      if (conflicts >= 64 && (substantial || footprint) && conflicts >= supported * .70
          && spread >= 4) {
        conflicting.add(probe);
      }
    }
    out.conflictingViews = conflicting.size();
    for (View a : conflicting) for (View b : conflicting)
      if (distance(a.c, b.c) >= .017) out.contradictory = true;
    return out;
  }

  static Result check(List<View> views, int limit, Tick tick) throws Exception {
    Result result = evaluate(views, limit, tick);
    if (result.contradictory)
      throw new IOException(
          "Estimated camera depth conflicts with substantial independently matched image parallax. "
              + "No new model was saved. Try better lighting, slower movement, a different "
              + "tracked pass or photo-only mode.");
    return result;
  }

  private ReconStereoChallenge() {}
}
