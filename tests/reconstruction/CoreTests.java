package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.util.*;

/**
 * Small deterministic independent checks. Run with run.sh; needs only Java, not the Android SDK.
 */
public final class CoreTests {
  static int checks;

  static void expect(boolean v, String s) {
    if (!v) throw new AssertionError(s);
    checks++;
  }

  static View plane(double x, boolean hole) {
    int w = 100, h = 80;
    int[] rgb = new int[w * h];
    for (int i = 0; i < rgb.length; i++)
      rgb[i] = 0xff000000 | ((i % w) * 2 << 16) | ((i / w) * 3 << 8) | 147;
    View a = new View("plane", w, h, rgb, new double[] {100, 100, 49.5, 39.5});
    a.ar(new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, x, 0, 0, 1});
    Arrays.fill(a.z, 1);
    Arrays.fill(a.support, (byte) SENSOR);
    if (hole)
      for (int y = 30; y <= 50; y++)
        for (int xx = 40; xx <= 60; xx++) {
          int i = y * w + xx;
          a.z[i] = 0;
          a.support[i] = 0;
        }
    return a;
  }

  static void projection() {
    View a = plane(.28, false);
    double ang = .43, co = Math.cos(ang), si = Math.sin(ang);
    a.ar(new double[] {co, 0, -si, 0, 0, 1, 0, 0, si, 0, co, 0, -.7, .32, 1.21, 1});
    double[] xyz = new double[3], uv = new double[3];
    a.world(17.2, 38.5, 1.91, xyz);
    a.project(xyz, uv);
    expect(
        Math.abs(uv[0] - 17.2) + Math.abs(uv[1] - 38.5) + Math.abs(uv[2] - 1.91) < 1e-8,
        "3D axial-depth projection round trip");
  }

  static void photoOrientation() {
    // Independent image-coordinate reference: clockwise raster display rotation maps
    // raw (u,v) to (-v,u) at 90°, and the raw seed world has Y upward (v downward).
    double[][] expectedUp = {{0, 1, 0}, {-1, 0, 0}, {0, -1, 0}, {1, 0, 0}};
    int[] degrees = {0, 90, 180, 270};
    for (int d = 0; d < degrees.length; d++) {
      int rotation = degrees[d];
      expect(photoDisplayRotation("camera-photo", rotation) == rotation
          && photoDisplayRotation("camera-tracked", (double) rotation) == rotation,
          "genuine numeric native camera display orientation " + rotation);
      View seed = plane(0, false), other = plane(0, false), metric = plane(.2, false);
      seed.metric = other.metric = false;
      double a = .43, co = Math.cos(a), si = Math.sin(a);
      other.setRt(new double[] {co, 0, -si, 0, -1, 0, -si, 0, -co},
          new double[] {.21, -.12, .05});
      seed.featureDepth = new float[seed.n];
      seed.featureDepth[14] = 2.0f;
      double[] c = other.c.clone(), r = other.r.clone(), k = other.k.clone();
      double[] mC = metric.c.clone(), mR = metric.r.clone();
      double[] xyz = {.18, -.07, -2.0}, before = new double[3], after = new double[3];
      other.project(xyz, before);
      double base = distance(other.c, seed.c);
      View rejected = new View("pruned", 2, 2, new int[4], new double[] {1, 1, .5, .5});
      orientPhotoWorld(Arrays.asList(seed, other, metric, rejected), rotation);

      double[] point = rotation == 90 ? new double[] {xyz[1], -xyz[0], xyz[2]}
          : rotation == 180 ? new double[] {-xyz[0], -xyz[1], xyz[2]}
          : rotation == 270 ? new double[] {-xyz[1], xyz[0], xyz[2]} : xyz.clone();
      other.project(point, after);
      double[] back = new double[3];
      other.world(after[0], after[1], after[2], back);
      double[] seedTop = expectedUp[d];
      seed.project(new double[] {0, 0, -2}, before); // principal point
      // In displayed image, the original point one world unit along corrected Y
      // must come from the raw ray indicated independently by our reference.
      double[] rawPixel = {seed.k[2] + 50 * seedTop[0], seed.k[3] - 50 * seedTop[1]};
      seed.world(rawPixel[0], rawPixel[1], 2, back);
      expect(distance(back, new double[] {0, 1, -2}) < 1e-10,
          "display-top ray actually goes up " + rotation);

      double[] old = new double[3];
      View pristine = plane(0, false); pristine.r = r; pristine.c = c;
      pristine.project(xyz, old);
      expect(distance(after, old) < 1e-10 && Math.abs(distance(other.c, seed.c)-base) < 1e-12
          && Arrays.equals(other.k, k) && seed.featureDepth[14] == 2,
          "multi-view projections, baseline, intrinsics and sparse axial depth invariant " + rotation);
      other.world(after[0], after[1], after[2], back);
      expect(distance(back, point) < 1e-10, "oriented camera unprojects to the rotated world " + rotation);
      expect(Arrays.equals(metric.r, mR) && Arrays.equals(metric.c, mC) && rejected.r == null,
          "tracked and pruned observations untouched " + rotation);
      if (rotation == 0)
        expect(Arrays.equals(other.r, r) && Arrays.equals(other.c, c), "zero does no arithmetic");
    }
    for (Object invalid : new Object[] {null, true, "90", 89, -90, 360, 90.01, Double.NaN, Double.POSITIVE_INFINITY})
      expect(photoDisplayRotation("camera-photo", invalid) == 0, "invalid or absent rotation is not coerced " + invalid);
    for (Object source : new Object[] {null, "import", "camera-photo ", true, "synthetic"})
      expect(photoDisplayRotation(source, 90) == 0, "unrelated source is not oriented " + source);
  }

  static void surface() throws Exception {
    List<View> v = Arrays.asList(plane(-.06, false), plane(0, false), plane(.06, false));
    int[] stats = ReconScene.verify(v, () -> {});
    expect(stats[0] > 10000, "independent observations retained");
    ReconVolume vol = new ReconVolume(v, false, false);
    for (View a : v) vol.integrate(a, () -> {});
    ReconVolume.Mesh mesh = vol.surface(() -> {});
    expect(mesh.nf > 200, "flat surface has real triangles");
    double err = 0;
    int correct = 0;
    for (int i = 0; i < mesh.nv; i++) err += Math.abs(mesh.xyz[i * 3 + 2] + 1);
    for (int i = 0; i < mesh.nf; i++) {
      int a = mesh.tri[3 * i] * 3, b = mesh.tri[3 * i + 1] * 3, c = mesh.tri[3 * i + 2] * 3;
      float ax = mesh.xyz[b] - mesh.xyz[a],
          ay = mesh.xyz[b + 1] - mesh.xyz[a + 1],
          bx = mesh.xyz[c] - mesh.xyz[a],
          by = mesh.xyz[c + 1] - mesh.xyz[a + 1];
      if (ax * by - bx * ay > 0) correct++;
    }
    expect(err / mesh.nv < .001, "plane Z stays metric");
    expect(correct == mesh.nf, "outward winding faces cameras");
    vol.freezeDirect();
    float[] before = vol.sdf.clone();
    int[] colors = vol.rgb.clone();
    View fake = plane(0, false);
    Arrays.fill(fake.support, (byte) NEURAL);
    Arrays.fill(fake.z, .86f);
    Arrays.fill(fake.rgb, 0x0000ff00);
    vol.integrate(fake, () -> {}, true);
    boolean unchanged = true;
    for (int i = vol.directSeen.nextSetBit(0); i >= 0; i = vol.directSeen.nextSetBit(i + 1))
      if (Float.floatToIntBits(before[i]) != Float.floatToIntBits(vol.sdf[i])
          || colors[i] != vol.rgb[i]) unchanged = false;
    expect(unchanged, "neural data cannot alter measured TSDF or colour");
    expect(vol.neuralVoxels == 0, "distant neural phantom never joins direct volume");
  }

  static void neural() throws Exception {
    View a = plane(0, false);
    int w = a.w;
    float[] exact = new float[a.n], flat = new float[a.n];
    Arrays.fill(flat, 5);
    // gradient gives reliable affine inverse-depth anchors; right half is genuinely unobserved
    // background.
    for (int y = 0; y < a.h; y++)
      for (int x = 0; x < w; x++) {
        int i = y * w + x;
        double inverse = 1 / (.4 + .004 * x + .001 * y);
        exact[i] = (float) ((inverse - .25) / .72);
        if (x < 55) {
          a.z[i] = (float) (1. / inverse);
          a.support[i] = SENSOR;
        } else {
          a.z[i] = 0;
          a.support[i] = 0;
        }
      }
    for (int y = 8; y < a.h - 8; y += 4)
      for (int x = 8; x < 48; x += 5) {
        int i = y * w + x;
        a.z[i] = 0;
        a.support[i] = 0;
      }
    float[] guide = ReconPrior.guide(a);
    ReconPrior.Fit fit = ReconPrior.fit(a, exact);
    expect(guide != null && fit != null, "real holes and reliable calibration detected");
    expect(
        Math.abs(fit.a - .72) < .0001 && Math.abs(fit.b - .25) < .0001,
        "raw inverse-depth affine calibration recovered");
    expect(ReconPrior.fit(a, flat) == null, "constant uninformative neural map rejected");
    expect(ReconPrior.complete(a, exact, fit, guide) > 20, "enclosed supported holes eligible");
    int extrap = 0;
    for (int y = 0; y < a.h; y++)
      for (int x = 55; x < a.w; x++) if (a.support[y * w + x] != 0) extrap++;
    expect(extrap == 0, "no neural extrapolation past measured silhouette");
    View p = plane(0, false), b = plane(.05, false), c = plane(-.05, false);
    p.support[40 * p.w + 50] = NEURAL;
    ReconScene.verify(Arrays.asList(p, b), () -> {});
    expect(p.support[40 * p.w + 50] == 0, "single witness is not enough for neural data");
    p.support[40 * p.w + 50] = NEURAL;
    ReconScene.verify(Arrays.asList(p, b, c), () -> {});
    expect(
        p.support[40 * p.w + 50] == NEURAL,
        "two consistent measured witnesses admit bounded neural depth");
  }

  static void provenance() throws Exception {
    int i = 40 * 100 + 50;
    View a = plane(0, false), b = plane(.05, false), c = plane(.05, false);
    a.support[i] = NEURAL;
    ReconScene.verify(Arrays.asList(a, b, c), () -> {});
    expect(a.support[i] == 0, "identical camera poses do not count as two neural witnesses");
    a.support[i] = NEURAL;
    c = plane(-.05, false);
    Arrays.fill(b.support, (byte) SMOOTHED);
    Arrays.fill(c.support, (byte) SMOOTHED);
    int[] stats = ReconScene.verify(Arrays.asList(a, b, c), () -> {});
    expect(a.support[i] == 0, "smoothed depth cannot independently corroborate neural");
    expect(
        stats[SMOOTHED] > 10000 && stats[SENSOR] > 5000,
        "smoothed and physical sample provenance distinct");
    expect(
        fusionWeight(SMOOTHED) < fusionWeight(STEREO)
            && fusionWeight(STEREO) < fusionWeight(SENSOR),
        "estimated depth downweighted");
    expect(
        depthSupport("arcore-automatic") == SMOOTHED
            && depthSupport("arcore-raw") == SMOOTHED
            && depthSupport("physical") == SENSOR
            && depthSupport("synthetic-reference") == SENSOR
            && depthSupport("") == SMOOTHED
            && depthSupport(null) == SMOOTHED
            && depthSupport("unknown") == SMOOTHED,
        "ARCore raw and unlabeled or unknown depth cannot become independent evidence");
    List<View> counted = new ArrayList<>();
    String[] labels = {"arcore-raw", "arcore-automatic", "", "physical", "synthetic-reference"};
    for (String label : labels) {
      View v = plane(0, false);
      v.depthSource = label;
      Arrays.fill(v.support, (byte) 0);
      v.support[0] = (byte) depthSupport(label);
      v.support[1] = STEREO;
      v.support[2] = NEURAL;
      counted.add(v);
    }
    DepthCounts counts = depthCounts(counted);
    expect(counts.estimated() == 3 && counts.raw == 1 && counts.smoothed == 2
        && counts.unlabeled == 1 && counts.measured() == 2
        && counts.physical == 1 && counts.synthetic == 1,
        "retained depth partitions count raw exactly once and keep reference measurements separate");
    List<View> smooth = Arrays.asList(plane(-.06, false), plane(0, false), plane(.06, false));
    for (View v : smooth) Arrays.fill(v.support, (byte) SMOOTHED);
    stats = ReconScene.verify(smooth, () -> {});
    ReconVolume vol = new ReconVolume(smooth, false, false);
    for (View v : smooth) vol.integrate(v, () -> {});
    expect(
        stats[SMOOTHED] > 10000 && stats[SENSOR] == 0 && vol.surface(() -> {}).nf > 200,
        "overlapping smooth-only estimation remains renderable");
  }

  static View witnessCamera(String id, double x) {
    View v = new View(id, 101, 101, new int[101 * 101], new double[] {50, 50, 50, 50});
    v.r = new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
    v.c = new double[] {x, 0, 0};
    v.metric = true;
    return v;
  }

  static void point(View v, int x, int support) {
    int i = 50 * 101 + x;
    v.z[i] = 1;
    v.support[i] = (byte) support;
  }

  static int[] rejectedWitnessCase(boolean reorder) throws Exception {
    View a = witnessCamera("a", 0), b = witnessCamera("b", .1498), c = witnessCamera("c", .2102);
    point(a, 50, NEURAL);
    point(b, 43, STEREO);
    point(c, 39, STEREO);
    // Exact counterexample: both preliminary stereo rays match the neural projection,
    // but their own independently checked reprojected support is rejected.
    for (View v : Arrays.asList(a, b, c))
      for (int y = 15; y < 45; y++)
        for (int x = 15; x < 80; x++) {
          int i = y * 101 + x;
          v.z[i] = 1;
          v.support[i] = SENSOR;
        }
    int[] total = verify(reorder ? Arrays.asList(c, a, b) : Arrays.asList(a, b, c), () -> {});
    expect(
        a.support[50 * 101 + 50] == 0
            && b.support[50 * 101 + 43] == 0
            && c.support[50 * 101 + 39] == 0,
        "pruned stereo witnesses cannot authorize neural geometry");
    expect(total[NEURAL] == 0 && total[STEREO] == 0, "counts exclude every rejected sample");
    return total;
  }

  static void verifiedWitnessPhases() throws Exception {
    int[] normal = rejectedWitnessCase(false), permuted = rejectedWitnessCase(true);
    expect(Arrays.equals(normal, permuted), "two-phase rejection is invariant to view ordering");
    // Aligned integer pixels of distinct view cameras at +/- .1m make a real reciprocal
    // stereo pair (Z axial). They remain valid even if no raw sensor data exists.
    View b = witnessCamera("b", .10), c = witnessCamera("c", -.10);
    for (View v : Arrays.asList(b, c)) {
      Arrays.fill(v.z, 1);
      Arrays.fill(v.support, (byte) STEREO);
    }
    int[] valid = verify(Arrays.asList(b, c), () -> {});
    expect(
        valid[STEREO] > 10000 && valid[SENSOR] == 0,
        "reciprocal stereo observations remain valid without a raw sensor");
    View a = witnessCamera("a", 0);
    point(a, 50, NEURAL);
    int i = 50 * 101 + 50;
    int[] both = verify(Arrays.asList(c, a, b), () -> {});
    expect(
        a.support[i] == NEURAL && both[NEURAL] == 1,
        "two distinct retained stereo witnesses still admit bounded neural depth");
    a.support[i] = NEURAL;
    Arrays.fill(c.support, (byte) SMOOTHED);
    int[] mixed = verify(Arrays.asList(b, a, c), () -> {});
    expect(
        a.support[i] == 0 && mixed[NEURAL] == 0,
        "one verified stereo ray and smoothed estimate are not independent corroboration");
  }

  static View closeAnglePlane(String id, double x, double y) {
    View v = new View(id, 101, 101, new int[101 * 101], new double[] {100, 100, 50, 50});
    v.r = new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
    v.c = new double[] {x, y, 0};
    v.metric = true;
    Arrays.fill(v.z, 1);
    Arrays.fill(v.support, (byte) SENSOR);
    return v;
  }

  static void allWitnessPairs() throws Exception {
    View a = closeAnglePlane("neural", 0, 0),
        middle = closeAnglePlane("middle", .12, 0),
        lower = closeAnglePlane("lower", .12, -.006),
        upper = closeAnglePlane("upper", .12, .006);
    double[] point = {0, 0, 1};
    expect(distinctWitness(lower, upper, point)
            && !distinctWitness(middle, lower, point)
            && !distinctWitness(middle, upper, point),
        "outer rays qualify but central ray is too close to either");
    int i = 50 * a.w + 50;
    a.support[i] = NEURAL;
    expect(verify(Arrays.asList(a, lower, upper), () -> {})[NEURAL] == 1,
        "outer separated measured pair accepts the neural point");
    a.support[i] = NEURAL;
    expect(verify(Arrays.asList(a, middle, lower, upper), () -> {})[NEURAL] == 1,
        "adding a closer agreeing central witness cannot invalidate a separated pair");
  }

  static int[] orphanClosure(int passBudget, boolean pureStereo, boolean reorder) throws Exception {
    View a = witnessCamera("a", 0),
        b = witnessCamera("b", .1498),
        c = witnessCamera("c", .2102),
        d = witnessCamera("d", -.609),
        e = witnessCamera("e", .609);
    point(a, 50, NEURAL);
    point(b, 43, STEREO);
    point(c, 39, STEREO);
    point(d, 81, STEREO);
    point(e, 19, STEREO);
    d.z[50 * 101 + 81] = 1.06f;
    e.z[50 * 101 + 19] = 1.06f;
    List<View> original = Arrays.asList(a, b, c, d, e);
    // B sees only D, C sees only E; D/E see neither reciprocal estimate. The neural
    // candidate sees B/C, but those become orphaned after D/E are rejected.
    for (View v : original)
      for (int y = 15; y < 45; y++)
        for (int x = 15; x < 80; x++) {
          int i = y * 101 + x;
          v.z[i] = 1;
          v.support[i] = (byte) (pureStereo ? STEREO : SENSOR);
        }
    List<View> order = reorder ? Arrays.asList(c, e, a, d, b) : original;
    int[] total = verify(order, () -> {}, passBudget);
    expect(
        total[NEURAL] == 0
            && a.support[50 * 101 + 50] == 0
            && b.support[50 * 101 + 43] == 0
            && c.support[50 * 101 + 39] == 0
            && d.support[50 * 101 + 81] == 0
            && e.support[50 * 101 + 19] == 0,
        "multi-hop orphan chain cannot authorize geometry");
    if (pureStereo) {
      expect(
          total[SENSOR] == 0 && total[STEREO] > 1000,
          "conservative cap fallback retains reciprocal stereo without raw depth");
      int[] again = verify(order, () -> {}, passBudget);
      expect(Arrays.equals(total, again), "pure-stereo fallback is stable when verified again");
    } else {
      expect(
          total[SENSOR] == 9750 && total[STEREO] == 0,
          "orphan pruning preserves measured plane exactly");
    }
    return total;
  }

  static void orphanClosureTests() throws Exception {
    int[] regular = orphanClosure(32, false, false), forced = orphanClosure(1, false, true);
    expect(
        Arrays.equals(regular, forced),
        "bounded fallback and full closure reject the same orphan chain");
    orphanClosure(1, true, false);
  }

  static void selection() throws Exception {
    LinkedHashMap<String, Integer> groups = new LinkedHashMap<>();
    groups.put("A", 2);
    try {
      ReconSelection.resolve("auto", 32, 30, groups);
      throw new AssertionError("mixed sources selected silently");
    } catch (java.io.IOException expected) {
      checks++;
    }
    expect(
        "photos".equals(ReconSelection.resolve("photos", 32, 30, groups)), "explicit all-RGB path");
    double[] originalPose = plane(.05, false).c;
    String photo = ReconSelection.resolve("photos", 32, 30, groups);
    expect(
        ReconSelection.poseForSource(photo, originalPose) == null,
        "explicit photos drops saved AR poses even when valid");
    String tracked = ReconSelection.resolve("tracked:A", 32, 30, groups);
    expect(
        ReconSelection.poseForSource(tracked, originalPose) == originalPose,
        "explicit tracked preserves its saved pose");
    expect(
        ReconSelection.sessionId("  ") == null
            && ReconSelection.sessionId(null) == null
            && ReconSelection.sessionId("legacy") == null
            && ReconSelection.sessionId("null") == null
            && ReconSelection.sessionId("FALSE") == null
            && ReconSelection.sessionId(Boolean.FALSE) == null
            && ReconSelection.sessionId(Boolean.TRUE) == null
            && ReconSelection.sessionId(0) == null
            && ReconSelection.sessionId(new Object()) == null
            && "A".equals(ReconSelection.sessionId("A")),
        "source inventory never invents a shared origin for unlabeled poses");

    expect(
        "tracked:A".equals(ReconSelection.resolve("tracked:A", 32, 30, groups)),
        "exact selected tracked session");
    try {
      ReconSelection.resolve("tracked:B", 32, 30, groups);
      throw new AssertionError("wrong group selected");
    } catch (java.io.IOException expected) {
      checks++;
    }
    expect(
        "tracked:A".equals(ReconSelection.resolve("auto", 2, 0, groups)),
        "unambiguous auto tracked");
    groups.put("B", 2);
    try {
      ReconSelection.resolve("auto", 4, 0, groups);
      throw new AssertionError("tracking origins mixed");
    } catch (java.io.IOException expected) {
      checks++;
    }
    groups.clear();
    expect(
        "photos".equals(ReconSelection.resolve("auto", 3, 3, groups)), "unambiguous auto photos");
  }

  public static void main(String[] args) throws Exception {
    projection();
    photoOrientation();
    surface();
    neural();
    provenance();
    verifiedWitnessPhases();
    orphanClosureTests();
    allWitnessPairs();
    selection();
    expect(
        requiredPhotoViews(40) == 10 && requiredPhotoViews(27) == 7 && requiredPhotoViews(3) == 3,
        "photo-only component must cover enough tested cameras");
    int[] order = spread(40);
    expect(
        Arrays.stream(order).distinct().count() == 40
            && Arrays.stream(order, 0, 4).min().getAsInt() == 0
            && Arrays.stream(order, 0, 4).max().getAsInt() == 39,
        "bounded neural work samples across the whole scan");
    System.out.println("PASS: " + checks + " geometry / independent-neural-support checks.");
  }
}
