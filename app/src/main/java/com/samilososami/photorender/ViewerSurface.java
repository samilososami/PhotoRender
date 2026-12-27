package com.samilososami.photorender;

import static android.opengl.GLES30.*;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** On-demand rendering: five GPU buffers, one surface draw, no per-frame mesh traversal. */
final class ViewerSurface extends GLSurfaceView {
  interface Error {
    void show(String message);
  }

  final Engine engine;
  private final GestureDetector taps;
  private int fingers;
  private float prevX, prevY, prevSpan, downX, downY;
  private boolean moved;
  private boolean hasData;
  private static final String[] ACTIONS = {
    "Rotate left",
    "Rotate right",
    "Tilt up",
    "Tilt down",
    "Zoom in",
    "Zoom out",
    "Pan left",
    "Pan right",
    "Pan up",
    "Pan down",
    "Fit model"
  };
  private static final int ACTION_BASE = 0x010b0000;

  ViewerSurface(Context c, Error error) {
    super(c);
    setEGLContextClientVersion(3);
    setEGLConfigChooser(8, 8, 8, 8, 16, 0);
    setPreserveEGLContextOnPause(true);
    engine = new Engine(s -> post(() -> error.show(s)), getResources().getDisplayMetrics().density);
    setRenderer(engine);
    setRenderMode(RENDERMODE_WHEN_DIRTY);
    setFocusable(true);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    setContentDescription(
        "3D model viewport. Drag to orbit. Pinch to zoom. Drag two fingers to pan. Double tap to"
            + " fit.");
    taps =
        new GestureDetector(
            c,
            new GestureDetector.SimpleOnGestureListener() {
              public boolean onDown(MotionEvent e) {
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                fit();
                return true;
              }

              public boolean onSingleTapConfirmed(MotionEvent e) {
                performClick();
                return true;
              }
            });
  }

  void mesh(ViewerMesh m, ViewerMesh framing) {
    hasData = true;
    engine.pendingFrame = framing;
    engine.pendingData = m;
    requestRender();
  }

  void trimBox(int[] limits) {
    engine.trimLimits = limits == null ? null : limits.clone();
    requestRender();
  }

  void mode(int mode) {
    queueEvent(() -> engine.mode = mode);
    requestRender();
  }

  void backdrop(int bg) {
    queueEvent(() -> engine.bg = bg);
    requestRender();
  }

  void fit() {
    queueEvent(
        () -> {
          engine.zoom = 1;
          engine.panX = engine.panY = 0;
        });
    requestRender();
  }

  void orientation(int preset) {
    queueEvent(
        () -> {
          engine.orthographic = preset != 0;
          engine.yaw = preset == 2 ? -90 : preset == 0 ? -24 : 0;
          engine.pitch = preset == 3 ? 90 : preset == 0 ? 13 : 0;
          engine.zoom = 1;
          engine.panX = engine.panY = 0;
        });
    requestRender();
  }

  void saveCamera(Bundle b) {
    b.putFloatArray(
        "viewerCamera",
        new float[] {engine.yaw, engine.pitch, engine.zoom, engine.panX, engine.panY});
    b.putBoolean("viewerOrtho", engine.orthographic);
  }

  void restoreCamera(Bundle b) {
    if (b == null) return;
    float[] p = b.getFloatArray("viewerCamera");
    if (p == null || p.length != 5) return;
    queueEvent(
        () -> {
          engine.yaw = p[0];
          engine.pitch = p[1];
          engine.zoom = p[2];
          engine.panX = p[3];
          engine.panY = p[4];
          engine.orthographic = b.getBoolean("viewerOrtho");
        });
    requestRender();
  }

  static double radius(ViewerMesh m) {
    double r2 = 0;
    for (int i = 0; i < 3; i++) {
      double r = ((double) m.max[i] - m.min[i]) * .5;
      r2 += r * r;
    }
    return Math.max(1e-12, Math.sqrt(r2));
  }

  static double gridStep(double r) {
    double raw = .17 * r, p = Math.pow(10, Math.floor(Math.log10(raw))), s = raw / p;
    return p * (s < 1.5 ? 1 : s < 3.5 ? 2 : s < 7.5 ? 5 : 10);
  }

  void camera(float yaw, float pitch, float zoomFactor, float panX, float panY) {
    queueEvent(
        () -> {
          engine.yaw = (engine.yaw + yaw) % 360;
          engine.pitch = Math.max(-90f, Math.min(90f, engine.pitch + pitch));
          engine.zoom = Math.max(.11f, Math.min(12f, engine.zoom * zoomFactor));
          float visibleH = (float) Math.tan(Math.toRadians(20.0)) * 2 * engine.base() * engine.zoom;
          engine.panX += panX * visibleH / Math.max(1, engine.h);
          engine.panY -= panY * visibleH / Math.max(1, engine.h);
        });
    requestRender();
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    taps.onTouchEvent(e);
    if (!hasData) return true;
    int n = e.getPointerCount(), ac = e.getActionMasked();
    if (ac == MotionEvent.ACTION_DOWN) {
      downX = e.getX();
      downY = e.getY();
      moved = false;
    }
    if (n > 1
        || Math.hypot(e.getX() - downX, e.getY() - downY)
            > ViewConfiguration.get(getContext()).getScaledTouchSlop()) moved = true;
    if (ac == MotionEvent.ACTION_UP
        || ac == MotionEvent.ACTION_CANCEL
        || ac == MotionEvent.ACTION_POINTER_UP) {
      if (ac == MotionEvent.ACTION_UP && !moved) performClick();
      fingers = 0;
      return true;
    }
    float x = e.getX(), y = e.getY(), span = 0;
    if (n == 2) {
      float dx = e.getX(1) - x, dy = e.getY(1) - y;
      span = (float) Math.hypot(dx, dy);
      x += dx * .5f;
      y += dy * .5f;
    }
    if (ac == MotionEvent.ACTION_MOVE && n == fingers) {
      if (n == 1) {
        float fac = 185f / Math.max(200, Math.min(getWidth(), getHeight()));
        camera((x - prevX) * fac, (y - prevY) * fac, 1, 0, 0);
      } else if (n == 2 && span > 8 && prevSpan > 8)
        camera(0, 0, Math.max(.5f, Math.min(2f, prevSpan / span)), x - prevX, y - prevY);
    }
    fingers = n;
    prevX = x;
    prevY = y;
    prevSpan = span;
    return true;
  }

  @Override
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    for (int i = 0; i < ACTIONS.length; i++)
      info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTION_BASE + i, ACTIONS[i]));
  }

  @Override
  public boolean performAccessibilityAction(int a, Bundle args) {
    if (a >= ACTION_BASE && a < ACTION_BASE + ACTIONS.length && hasData) {
      step(a - ACTION_BASE);
      return true;
    }
    return super.performAccessibilityAction(a, args);
  }

  private void step(int i) {
    switch (i) {
      case 0:
        camera(-15, 0, 1, 0, 0);
        break;
      case 1:
        camera(15, 0, 1, 0, 0);
        break;
      case 2:
        camera(0, -12, 1, 0, 0);
        break;
      case 3:
        camera(0, 12, 1, 0, 0);
        break;
      case 4:
        camera(0, 0, .8f, 0, 0);
        break;
      case 5:
        camera(0, 0, 1.25f, 0, 0);
        break;
      case 6:
        camera(0, 0, 1, -getWidth() * .1f, 0);
        break;
      case 7:
        camera(0, 0, 1, getWidth() * .1f, 0);
        break;
      case 8:
        camera(0, 0, 1, 0, -getHeight() * .1f);
        break;
      case 9:
        camera(0, 0, 1, 0, getHeight() * .1f);
        break;
      case 10:
        fit();
        break;
    }
  }

  @Override
  public boolean onKeyDown(int key, KeyEvent e) {
    switch (key) {
      case KeyEvent.KEYCODE_DPAD_LEFT:
        step(e.isShiftPressed() ? 6 : 0);
        return true;
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        step(e.isShiftPressed() ? 7 : 1);
        return true;
      case KeyEvent.KEYCODE_DPAD_UP:
        step(e.isShiftPressed() ? 8 : 2);
        return true;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        step(e.isShiftPressed() ? 9 : 3);
        return true;
      case KeyEvent.KEYCODE_PLUS:
      case KeyEvent.KEYCODE_EQUALS:
        step(4);
        return true;
      case KeyEvent.KEYCODE_MINUS:
        step(5);
        return true;
      case KeyEvent.KEYCODE_MOVE_HOME:
        step(10);
        return true;
      default:
        return super.onKeyDown(key, e);
    }
  }

  static final class Engine implements Renderer {
    ViewerMesh data, framing;
    volatile ViewerMesh pendingData, pendingFrame;
    boolean needsUpload, edgesReady, failed;
    int program, pos, color, mvp, view, kind, pointSize, ink;
    final int[] buffers = new int[6];
    volatile int[] trimLimits;
    int w = 1, h = 1, mode, bg, gridCount;
    volatile float yaw, pitch, zoom, panX, panY;
    volatile boolean orthographic;
    final Error error;
    final float density;
    final float[] proj = new float[16], mv = new float[16], both = new float[16];

    Engine(Error e, float d) {
      error = e;
      density = d;
      reset();
    }

    void reset() {
      yaw = -24;
      pitch = 13;
      zoom = 1;
      panX = panY = 0;
    }

    float base() {
      double tan = Math.tan(Math.toRadians(20.0)) * Math.min(1, w / (double) Math.max(1, h));
      return (float) (1.08 / Math.sin(Math.atan(tan)));
    }

    private static final String VS =
        "#version 300 es\n"
            + "uniform mat4 mvp; uniform mat4 view; uniform float size; in vec3 position; in vec4"
            + " color; out vec3 rgb; out highp vec3 eye; void"
            + " main(){rgb=color.rgb;eye=(view*vec4(position,1.)).xyz;gl_Position=mvp*vec4(position,1.);gl_PointSize=size;}";
    private static final String FS =
        "#version 300 es\n"
            + "precision highp float; in vec3 rgb; in vec3 eye; uniform int kind; uniform vec3 ink;"
            + " out vec4 outputColor;void main(){if(kind==0){vec3"
            + " n=cross(dFdx(eye),dFdy(eye));float"
            + " l=.85+.19*abs(dot(n/max(length(n),1e-14),normalize(vec3(-.25,.65,.76))));outputColor=vec4(clamp(rgb*l,0.,1.),1.);}else"
            + " if(kind==1){vec2"
            + " p=gl_PointCoord*2.-1.;if(dot(p,p)>1.)discard;outputColor=vec4(rgb,1.);}else{outputColor=vec4(ink,1.);}}";

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
      failed = false;
      previousBasis = null;
      try {
        int vs = shader(GL_VERTEX_SHADER, VS), fs = shader(GL_FRAGMENT_SHADER, FS);
        program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        int[] status = {0};
        glGetProgramiv(program, GL_LINK_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(glGetProgramInfoLog(program));
        glDeleteShader(vs);
        glDeleteShader(fs);
        pos = glGetAttribLocation(program, "position");
        color = glGetAttribLocation(program, "color");
        mvp = glGetUniformLocation(program, "mvp");
        view = glGetUniformLocation(program, "view");
        kind = glGetUniformLocation(program, "kind");
        ink = glGetUniformLocation(program, "ink");
        pointSize = glGetUniformLocation(program, "size");
        glGenBuffers(6, buffers, 0);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glDisable(GL_CULL_FACE);
        needsUpload = true;
      } catch (RuntimeException e) {
        fail(e);
      }
    }

    private void fail(RuntimeException e) {
      failed = true;
      android.util.Log.e("PhotoRenderViewer", "3D display", e);
      error.show("The 3D display is unavailable. You can still export the scan.");
    }

    static int shader(int type, String src) {
      int sh = glCreateShader(type);
      glShaderSource(sh, src);
      glCompileShader(sh);
      int[] ok = {0};
      glGetShaderiv(sh, GL_COMPILE_STATUS, ok, 0);
      if (ok[0] == 0) throw new IllegalStateException(glGetShaderInfoLog(sh));
      return sh;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
      w = width;
      h = height;
      glViewport(0, 0, w, h);
    }

    private static ByteBuffer staging(int bytes) {
      return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    private void upload() {
      ViewerMesh m = data;
      if (m == null) return;
      ViewerMesh basis = framing;
      double[] ctr = new double[3];
      double d2 = 0;
      for (int j = 0; j < 3; j++) {
        ctr[j] = ((double) basis.min[j] + basis.max[j]) * .5;
        double r = (basis.max[j] - ctr[j]);
        d2 += r * r;
      }
      double radius = Math.max(1e-12, Math.sqrt(d2));
      float floor = (float) ((basis.min[1] - ctr[1]) / radius) - .003f;
      ByteBuffer bb = staging(65536);
      FloatBuffer fb = bb.asFloatBuffer();
      IntBuffer ib = bb.asIntBuffer();
      glBindBuffer(GL_ARRAY_BUFFER, buffers[0]);
      glBufferData(GL_ARRAY_BUFFER, m.xyz.length * 4, null, GL_STATIC_DRAW);
      for (int i = 0; i < m.xyz.length; ) {
        int take = Math.min(fb.capacity(), m.xyz.length - i);
        fb.clear();
        for (int j = 0; j < take; j++) {
          int k = i + j;
          fb.put((float) ((m.xyz[k] - ctr[k % 3]) / radius));
        }
        fb.flip();
        glBufferSubData(GL_ARRAY_BUFFER, i * 4, take * 4, fb);
        i += take;
      }
      glBindBuffer(GL_ARRAY_BUFFER, buffers[1]);
      glBufferData(GL_ARRAY_BUFFER, m.rgba.length, null, GL_STATIC_DRAW);
      for (int i = 0; i < m.rgba.length; ) {
        int take = Math.min(bb.capacity(), m.rgba.length - i);
        bb.clear();
        bb.put(m.rgba, i, take);
        bb.flip();
        glBufferSubData(GL_ARRAY_BUFFER, i, take, bb);
        i += take;
      }
      glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[2]);
      glBufferData(GL_ELEMENT_ARRAY_BUFFER, m.tri.length * 4, null, GL_STATIC_DRAW);
      for (int i = 0; i < m.tri.length; ) {
        int take = Math.min(ib.capacity(), m.tri.length - i);
        ib.clear();
        ib.put(m.tri, i, take);
        ib.flip();
        glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, i * 4, take * 4, ib);
        i += take;
      }
      edgesReady = false;
      fb.clear();
      final float step = (float) (gridStep(radius) / radius);
      final int steps = Math.max(2, Math.min(18, Math.round(1.5f / step)));
      final float edge = steps * step;
      for (int i = -steps; i <= steps; i++) {
        float v = i * step;
        fb.put(v).put(floor).put(-edge).put(v).put(floor).put(edge);
        fb.put(-edge).put(floor).put(v).put(edge).put(floor).put(v);
      }
      fb.flip();
      gridCount = fb.remaining() / 3;
      glBindBuffer(GL_ARRAY_BUFFER, buffers[4]);
      glBufferData(GL_ARRAY_BUFFER, fb.remaining() * 4, fb, GL_STATIC_DRAW);
      int err = glGetError();
      if (err != GL_NO_ERROR)
        throw new IllegalStateException("Buffer error 0x" + Integer.toHexString(err));
      needsUpload = false;
    }

    private void uploadEdges() {
      ViewerMesh m = data;
      IntBuffer ib = staging(65536).asIntBuffer();
      glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[3]);
      glBufferData(GL_ELEMENT_ARRAY_BUFFER, m.tri.length * 8, null, GL_STATIC_DRAW);
      for (int i = 0; i < m.faces(); ) {
        int take = Math.min(ib.capacity() / 6, m.faces() - i);
        ib.clear();
        for (int j = i; j < i + take; j++) {
          int a = m.tri[3 * j], b = m.tri[3 * j + 1], c = m.tri[3 * j + 2];
          ib.put(a).put(b).put(b).put(c).put(c).put(a);
        }
        ib.flip();
        glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, i * 24, take * 24, ib);
        i += take;
      }
      int err = glGetError();
      if (err != GL_NO_ERROR)
        throw new IllegalStateException("Edge buffer error 0x" + Integer.toHexString(err));
      edgesReady = true;
    }

    private final FloatBuffer cage = staging(24 * 3 * 4).asFloatBuffer();
    private int[] previousBox;
    private ViewerMesh previousBasis;

    private void trimCage() {
      int[] range = trimLimits;
      if (range == null || framing == null) return;
      if (previousBasis != framing || !java.util.Arrays.equals(previousBox, range)) {
        float[] lo = new float[3], hi = new float[3];
        double r = radius(framing);
        for (int axis = 0; axis < 3; axis++) {
          double center = ((double) framing.min[axis] + framing.max[axis]) * .5;
          lo[axis] = (float) ((ViewerCrop.coordinate(framing, axis, range[axis * 2]) - center) / r);
          hi[axis] =
              (float) ((ViewerCrop.coordinate(framing, axis, range[axis * 2 + 1]) - center) / r);
        }
        cage.clear();
        for (int corner = 0; corner < 8; corner++)
          for (int axis = 0; axis < 3; axis++)
            if ((corner & (1 << axis)) == 0) {
              for (int endpoint = 0; endpoint < 2; endpoint++) {
                int point = corner | (endpoint << axis);
                for (int k = 0; k < 3; k++) cage.put((point & (1 << k)) == 0 ? lo[k] : hi[k]);
              }
            }
        cage.flip();
        glBindBuffer(GL_ARRAY_BUFFER, buffers[5]);
        glBufferData(GL_ARRAY_BUFFER, 24 * 3 * 4, cage, GL_DYNAMIC_DRAW);
        previousBox = range;
        previousBasis = framing;
      }
      positions(5);
      glDisableVertexAttribArray(color);
      glVertexAttrib4f(color, 1, 1, 1, 1);
      glUniform1i(kind, 3);
      if (bg == 1) glUniform3f(ink, .3f, .4f, .12f);
      else glUniform3f(ink, .54f, .66f, .38f);
      glDepthMask(false);
      glDrawArrays(GL_LINES, 0, 24);
      glDepthMask(true);
    }

    private void positions(int buf) {
      glBindBuffer(GL_ARRAY_BUFFER, buffers[buf]);
      glEnableVertexAttribArray(pos);
      glVertexAttribPointer(pos, 3, GL_FLOAT, false, 0, 0);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
      if (bg == 0) glClearColor(.070f, .086f, .083f, 1);
      else if (bg == 1) glClearColor(.77f, .775f, .74f, 1);
      else glClearColor(.006f, .009f, .009f, 1);
      glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
      ViewerMesh next = pendingData;
      if (next != data) {
        data = next;
        framing = pendingFrame;
        needsUpload = true;
      }
      if (failed || data == null) return;
      try {
        if (needsUpload) upload();
        float dist = base() * zoom, aspect = Math.max(.001f, w / (float) Math.max(1, h));
        if (orthographic) {
          float halfH = (float) Math.tan(Math.toRadians(20)) * dist;
          Matrix.orthoM(proj, 0, -halfH * aspect, halfH * aspect, -halfH, halfH, -10, 20);
          dist = 4;
        } else Matrix.perspectiveM(proj, 0, 40f, aspect, Math.max(.004f, dist - 2.5f), dist + 8);
        Matrix.setIdentityM(mv, 0);
        Matrix.translateM(mv, 0, panX, panY, -dist);
        Matrix.rotateM(mv, 0, pitch, 1, 0, 0);
        Matrix.rotateM(mv, 0, yaw, 0, 1, 0);
        Matrix.multiplyMM(both, 0, proj, 0, mv, 0);
        glUseProgram(program);
        glUniformMatrix4fv(mvp, 1, false, both, 0);
        glUniformMatrix4fv(view, 1, false, mv, 0);
        glUniform1f(pointSize, Math.max(2.4f, Math.min(6f, density * 2f)));
        glDisableVertexAttribArray(color);
        glVertexAttrib4f(color, 1, 1, 1, 1);
        if (bg != 2) {
          positions(4);
          glUniform1i(kind, 3);
          if (bg == 0) glUniform3f(ink, .133f, .158f, .148f);
          else glUniform3f(ink, .67f, .68f, .64f);
          glDepthMask(false);
          glDrawArrays(GL_LINES, 0, gridCount);
          glDepthMask(true);
        }
        positions(0);
        glBindBuffer(GL_ARRAY_BUFFER, buffers[1]);
        glEnableVertexAttribArray(color);
        glVertexAttribPointer(color, 4, GL_UNSIGNED_BYTE, true, 0, 0);
        int active = data.faces() == 0 ? 1 : mode;
        glUniform1i(kind, active);
        if (active == 1) {
          glDrawArrays(GL_POINTS, 0, data.vertices());
        } else if (active == 2) {
          if (!edgesReady) uploadEdges();
          // Hidden-line removal: mesh depth first, then actual front-facing visible edges.
          glColorMask(false, false, false, false);
          glEnable(GL_POLYGON_OFFSET_FILL);
          glPolygonOffset(1f, 1f);
          glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[2]);
          glDrawElements(GL_TRIANGLES, data.tri.length, GL_UNSIGNED_INT, 0);
          glDisable(GL_POLYGON_OFFSET_FILL);
          glColorMask(true, true, true, true);
          glUniform3f(ink, bg == 1 ? .18f : .68f, bg == 1 ? .24f : .79f, bg == 1 ? .18f : .62f);
          glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[3]);
          glDrawElements(GL_LINES, data.tri.length * 2, GL_UNSIGNED_INT, 0);
        } else {
          glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[2]);
          glDrawElements(GL_TRIANGLES, data.tri.length, GL_UNSIGNED_INT, 0);
        }
        trimCage();
      } catch (RuntimeException e) {
        fail(e);
      }
    }
  }
}
