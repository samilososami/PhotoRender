package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

public class ColorFixture {
  public static void main(String[] args) throws Exception {
    String scene = args[0], prefix = args[1], quality = args[2];
    boolean detail = quality.equals("detail");
    List<View> vs = new ArrayList<>();
    String root = args[4] + "/" + scene + "/frames";
    try (DataInputStream d =
        new DataInputStream(new BufferedInputStream(new FileInputStream(args[3])))) {
      int frames = d.readInt();
      for (int k = 0; k < frames; k++) {
        int w = d.readInt(), h = d.readInt();
        double[] K = new double[4], p = new double[16];
        for (int i = 0; i < 4; i++) K[i] = d.readDouble();
        for (int i = 0; i < 16; i++) p[i] = d.readDouble();
        int[] rgb = new int[w * h];
        for (int i = 0; i < rgb.length; i++) rgb[i] = d.readInt();
        View v = new View("" + k, w, h, rgb, K);
        v.ar(p);
        for (int i = 0; i < rgb.length; i++) {
          v.z[i] = d.readUnsignedShort() * .001f;
          v.support[i] = (byte) (v.z[i] > 0 ? 3 : 0);
        }
        if (!scene.equals("pottery") || k % 5 != 2) vs.add(v);
      }
    }
    ReconScene.verify(vs, () -> {});
    ReconVolume vol = new ReconVolume(vs, detail, scene.equals("pottery"));
    for (View v : vs) vol.integrate(v, () -> {});
    ReconVolume.Mesh m = vol.surface(() -> {});
    m.write(new File(prefix + "-base.ply"), true, () -> {});
    long started = System.nanoTime();
    ReconColor pass = new ReconColor(m, vol.vx);
    List<View> validation = new ArrayList<>();
    int iii = 0;
    for (View v : vs) {
      if (iii++ % 5 == 2) {
        validation.add(v);
        continue;
      }
      BufferedImage im =
          ImageIO.read(new File(root, String.format("%05d.jpg", Integer.parseInt(v.id))));
      int w = im.getWidth(), h = im.getHeight();
      int[] rgb = im.getRGB(0, 0, w, h, null, 0, w);
      pass.offer(v, new ReconColor.Image(w, h, rgb), () -> {});
    }
    for (View v : validation) {
      BufferedImage im =
          ImageIO.read(new File(root, String.format("%05d.jpg", Integer.parseInt(v.id))));
      int w = im.getWidth(), h = im.getHeight();
      pass.validate(v, new ReconColor.Image(w, h, im.getRGB(0, 0, w, h, null, 0, w)), () -> {});
    }
    System.out.println(
        "Gate "
            + pass.accepted()
            + " views "
            + pass.validationViews()
            + " MAE "
            + pass.beforeError()
            + " -> "
            + pass.afterError());
    System.out.println(
        "Recolored "
            + pass.apply()
            + " / "
            + m.nv
            + " vertices in "
            + ((System.nanoTime() - started) / 1e9)
            + "s");
    m.write(new File(prefix + "-color.ply"), true, () -> {});
  }
}
