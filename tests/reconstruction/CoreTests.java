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
            && depthSupport("arcore-raw") == SENSOR
            && depthSupport("") == SENSOR,
        "recorded depth source mapping");
    List<View> smooth = Arrays.asList(plane(-.06, false), plane(0, false), plane(.06, false));
    for (View v : smooth) Arrays.fill(v.support, (byte) SMOOTHED);
    stats = ReconScene.verify(smooth, () -> {});
    ReconVolume vol = new ReconVolume(smooth, false, false);
    for (View v : smooth) vol.integrate(v, () -> {});
    expect(
        stats[SMOOTHED] > 10000 && stats[SENSOR] == 0 && vol.surface(() -> {}).nf > 200,
        "overlapping smooth-only estimation remains renderable");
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
        "legacy".equals(ReconSelection.sessionId("  "))
            && "legacy".equals(ReconSelection.sessionId(null))
            && "A".equals(ReconSelection.sessionId("A")),
        "source inventory normalizes blank sessions consistently");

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
    surface();
    neural();
    provenance();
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
