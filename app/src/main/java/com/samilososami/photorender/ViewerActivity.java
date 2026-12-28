package com.samilososami.photorender;

import static android.view.ViewGroup.LayoutParams.*;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Captured geometry inspection. The storage picker is the only egress path. */
public final class ViewerActivity extends Activity {
  private static final int CARBON = 0xff101415,
      SURFACE = 0xff191f1e,
      EDGE = 0xff35403c,
      IVORY = 0xfff2efe9,
      MUTED = 0xffa4b0a9,
      INK = 0xff152112,
      LIME = 0xffc9f96b;
  private static final int SAVE = 71;
  private Session state;
  private ViewerSurface viewport;
  private TextView projectTitle, stats, badge, gridLabel, hint, export;
  private LinearLayout selector;
  private FrameLayout scene;
  private LinearLayout cover;
  private TextView coverText;
  private ProgressBar wheel;
  private final TextView[] modes = new TextView[3];
  private final String[] names = {"Surface", "Points", "Wire"};
  private String pending = "", gpuError;
  private int mode, bg, preset;
  private ViewerMesh displayed;
  private Dialog panel;
  private LinearLayout standardControls, cropControls;
  private ScrollView controlScroll;
  private boolean landscape;
  private TextView trim, trimStatus, trimDone, loLabel, hiLabel, cropHelp;
  private SeekBar loBar, hiBar;
  private final TextView[] axisButtons = new TextView[3];
  private int axis;
  private boolean editing, binding;
  private int[] priorRange;
  private ProgressDialog saving;
  private Typeface book, heavy;

  private static final class Session {
    final Context app;
    final File dir;
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final Handler main = new Handler(Looper.getMainLooper());
    ViewerActivity ui;
    ViewerMesh mesh, active;
    volatile int cropGeneration;
    boolean trimming;
    int[] limits = ViewerCrop.full(), shownLimits = ViewerCrop.full();
    JSONObject result = new JSONObject();
    String title = "Scan", problem, notice;
    boolean loaded, saving, ended;
    int percent;
    String operation = "", deferredFormat = "";
    Uri deferredUri;
    long modelSize, modelModified;

    Session(Context c, File f) {
      app = c.getApplicationContext();
      dir = f;
    }

    void load() {
      worker.execute(
          () -> {
            try {
              JSONObject project = ProjectStore.read(dir);
              if (!ProjectStore.hasStoredModel(dir, project))
                throw new IOException("No settled stored model is available. Reopen the project.");
              String t = project.optString("name", "Scan").trim();
              JSONObject r = ProjectStore.modelMetadata(dir);
              if (r == null) r = new JSONObject().put("warnings", new JSONArray().put(
                  "Result metadata is unavailable. Scale is unverified."));
              else if (!StoredModel.recordedCounts(r.opt("vertices"), r.opt("faces"))) {
                r.remove("metric");
              }
              File src = child(dir, "model.ply");
              long length = src.length(), stamp = src.lastModified();
              ViewerMesh m = ViewerMesh.read(src);
              if (src.length() != length || src.lastModified() != stamp)
                throw new IOException("The scan changed while loading. Open it again.");
              if (r.has("vertices") && r.optInt("vertices") != m.vertices()
                  || r.has("faces") && r.optInt("faces") != m.faces())
                r =
                    new JSONObject()
                        .put(
                            "warnings",
                            new JSONArray()
                                .put(
                                    "Metadata counts do not match this file. Scale is"
                                        + " unverified."));
              JSONObject details = r;
              main.post(
                  () -> {
                    if (ended) return;
                    modelSize = length;
                    modelModified = stamp;
                    mesh = m;
                    active = m;
                    title = t.isEmpty() ? "Scan" : t;
                    result = details;
                    loaded = true;
                    if (!ViewerCrop.full(limits)) crop(limits);
                    else {
                      refresh();
                      drainExport();
                    }
                  });
            } catch (Exception | OutOfMemoryError e) {
              main.post(
                  () -> {
                    if (ended) return;
                    loaded = true;
                    problem =
                        e instanceof OutOfMemoryError
                            ? "Not enough memory to inspect this model."
                            : message(e);
                    refresh();
                  });
            }
          });
    }

    void crop(int[] wanted) {
      limits = wanted.clone();
      int[] bounds = limits.clone();
      int token = ++cropGeneration;
      if (mesh == null) return;
      trimming = true;
      refresh();
      main.postDelayed(
          () -> {
            if (ended || cropGeneration != token) return;
            worker.execute(
                () -> {
                  try {
                    ViewerMesh cropped =
                        ViewerCrop.select(mesh, bounds, () -> cropGeneration != token);
                    main.post(
                        () -> {
                          if (ended || token != cropGeneration) return;
                          active = cropped;
                          shownLimits = bounds;
                          trimming = false;
                          refresh();
                          if (cropped.vertices() == 0 && deferredUri != null) {
                            deferredUri = null;
                            deferredFormat = "";
                            if (ui != null)
                              Toast.makeText(
                                      ui,
                                      "The saved trim has no geometry. No export was written.",
                                      Toast.LENGTH_LONG)
                                  .show();
                          } else drainExport();
                        });
                  } catch (IOException | OutOfMemoryError e) {
                    main.post(
                        () -> {
                          if (ended || token != cropGeneration) return;
                          limits = shownLimits.clone();
                          trimming = false;
                          refresh();
                          if (ui != null) {
                            ui.rebindCrop();
                            new AlertDialog.Builder(ui)
                                .setTitle("Cannot trim mesh")
                                .setMessage(
                                    e instanceof OutOfMemoryError
                                        ? "Not enough memory to trim this model."
                                        : message(e))
                                .setPositiveButton("Close", null)
                                .show();
                          }
                          // Never export a different selection if a saved selection could not be
                          // restored.
                          deferredUri = null;
                          deferredFormat = "";
                        });
                  }
                });
          },
          150);
    }

    void drainExport() {
      if (deferredUri != null
          && loaded
          && active != null
          && active.vertices() > 0
          && !saving
          && !trimming) {
        Uri uri = deferredUri;
        String fmt = deferredFormat;
        deferredUri = null;
        deferredFormat = "";
        export(uri, fmt);
      }
    }

    void export(Uri uri, String format) {
      if (saving || active == null || active.vertices() == 0 || trimming) return;
      ViewerMesh selected = active;
      boolean trimmed = !ViewerCrop.full(shownLimits);
      saving = true;
      operation = "Saving " + format.toUpperCase(Locale.ROOT);
      percent = 0;
      refresh();
      worker.execute(
          () -> {
            boolean accessed = false;
            String msg;
            try {
              if (!ProjectStore.hasStoredModel(dir, ProjectStore.read(dir)))
                throw new IOException("The stored model is unavailable while publication is active or unresolved.");
              File original = "ply".equals(format) && !trimmed ? child(dir, "model.ply") : null;
              if (original != null
                  && (original.length() != modelSize || original.lastModified() != modelModified))
                throw new IOException("The source changed. Reopen this scan before saving.");
              // wt truncates a user-confirmed replacement. Never delete a selected document on
              // failure.
              try (OutputStream raw = app.getContentResolver().openOutputStream(uri, "wt")) {
                if (raw == null) throw new IOException("The chosen folder is not writable.");
                accessed = true;
                ViewerExport.Progress progress =
                    p -> {
                      int q = p / 2 * 2;
                      if (q != percent)
                        main.post(
                            () -> {
                              if (!saving || ended) return;
                              percent = q;
                              if (ui != null) ui.saveProgress();
                            });
                    };
                if ("glb".equals(format))
                  ViewerExport.glb(
                      selected, raw, progress, ModelFacts.metric(result.opt("metric")));
                else if ("ply".equals(format) && trimmed)
                  ViewerExport.ply(
                      selected, raw, progress, ModelFacts.metric(result.opt("metric")));
                else if (original != null) {
                  try (InputStream in = new BufferedInputStream(new FileInputStream(original))) {
                    ViewerExport.copy(in, raw, modelSize, progress);
                  }
                  if (original.length() != modelSize || original.lastModified() != modelModified)
                    throw new IOException("The source changed while saving.");
                } else throw new IOException("Unrecognized export format.");
              }
              msg =
                  "Saved "
                      + (trimmed ? "trimmed " : "")
                      + format.toUpperCase(Locale.ROOT)
                      + " to the selected location.";
            } catch (Exception e) {
              msg =
                  "Export failed: "
                      + message(e)
                      + (accessed ? " The selected copy may be incomplete." : "")
                      + " Your original scan is unchanged.";
            }
            String outcome = msg;
            main.post(
                () -> {
                  if (ended) return;
                  saving = false;
                  notice = outcome;
                  refresh();
                });
          });
    }

    void refresh() {
      if (ui != null) ui.refresh();
    }

    void close() {
      ended = true;
      ui = null;
      worker.shutdownNow();
    }
  }

  private static File child(File dir, String name) throws IOException {
    File f = new File(dir, name).getCanonicalFile();
    if (!dir.equals(f.getParentFile())) throw new IOException("Invalid scan file.");
    return f;
  }

  private static String message(Throwable t) {
    String s = t.getMessage();
    return s == null || s.trim().isEmpty() ? "The file could not be read or written." : s;
  }

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    try {
      book = Typeface.createFromAsset(getAssets(), "type/Lato-Regular.ttf");
      heavy = Typeface.createFromAsset(getAssets(), "type/Lato-Heavy.ttf");
    } catch (RuntimeException unavailable) {
      book = Typeface.create("sans-serif", Typeface.NORMAL);
      heavy = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }
    getWindow().setStatusBarColor(CARBON);
    getWindow().setNavigationBarColor(CARBON);
    if (b != null) {
      mode = b.getInt("mode");
      bg = b.getInt("bg");
      preset = b.getInt("preset");
      pending = b.getString("format", "");
    }
    try {
      Session old = (Session) getLastNonConfigurationInstance();
      state =
          old != null
              ? old
              : new Session(
                  this, ProjectStore.checked(this, getIntent().getStringExtra("scan_dir")));
      state.ui = this;
      if (old == null && b != null) {
        int[] stored = b.getIntArray("trimBounds");
        if (stored != null && stored.length == 6) state.limits = stored;
        state.deferredUri = b.getParcelable("deferredSave");
        state.deferredFormat = b.getString("deferredFormat", "");
        if (b.getBoolean("savingCopy"))
          state.notice =
              "Export failed: the app was interrupted. Check the selected copy and export again if"
                  + " needed. Your original scan is unchanged.";
      }
      if (b != null && b.getBoolean("editingTrim")) {
        editing = true;
        axis = b.getInt("trimAxis");
        priorRange = b.getIntArray("priorTrimBounds");
        if (priorRange == null) priorRange = ViewerCrop.full();
      }
      layout();
      viewport.restoreCamera(b);
      rebindCrop();
      refresh();
      if (old == null) state.load();
    } catch (Exception e) {
      new AlertDialog.Builder(this)
          .setTitle("Cannot open scan")
          .setMessage(message(e))
          .setPositiveButton("Back", (d, w) -> finish())
          .setOnCancelListener(d -> finish())
          .show();
    }
  }

  @Override
  public Object onRetainNonConfigurationInstance() {
    return state;
  }

  @Override
  public void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putInt("mode", mode);
    b.putInt("bg", bg);
    b.putString("format", pending);
    b.putInt("preset", preset);
    if (viewport != null) viewport.saveCamera(b);
    if (state != null) {
      b.putIntArray("trimBounds", state.limits);
      b.putBoolean("editingTrim", editing);
      b.putInt("trimAxis", axis);
      b.putIntArray("priorTrimBounds", priorRange);
      b.putParcelable("deferredSave", state.deferredUri);
      b.putString("deferredFormat", state.deferredFormat);
      b.putBoolean("savingCopy", state.saving);
    }
  }

  @Override
  public void onResume() {
    super.onResume();
    if (viewport != null) viewport.onResume();
  }

  @Override
  public void onPause() {
    if (viewport != null) viewport.onPause();
    super.onPause();
  }

  @Override
  public void onDestroy() {
    if (panel != null) panel.dismiss();
    if (saving != null) saving.dismiss();
    if (state != null) {
      if (state.ui == this) state.ui = null;
      if (!isChangingConfigurations()) state.close();
    }
    super.onDestroy();
  }

  @Override
  public void onBackPressed() {
    if (state != null && state.saving) {
      Toast.makeText(this, "Finishing export", Toast.LENGTH_SHORT).show();
      return;
    }
    if (editing) {
      finishCrop(false);
      return;
    }
    super.onBackPressed();
  }

  private int dp(float d) {
    return Math.round(getResources().getDisplayMetrics().density * d);
  }

  private LinearLayout col() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private TextView label(String t, float size, int color, boolean bold) {
    TextView x = new TextView(this);
    x.setText(t);
    x.setTextColor(color);
    x.setTextSize(size);
    x.setTypeface(bold ? heavy : book);
    x.setIncludeFontPadding(false);
    return x;
  }

  private TextView mono(String t, int size, int c) {
    TextView v = label(t, size, c, false);
    v.setTypeface(Typeface.MONOSPACE);
    v.setLetterSpacing(.035f);
    return v;
  }

  private GradientDrawable box(int color, int border, int rad) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(rad));
    if (border != 0) d.setStroke(dp(1), border);
    return d;
  }

  private RippleDrawable tap(int color, int border, int rad) {
    return new RippleDrawable(ColorStateList.valueOf(0x407f977e), box(color, border, rad), null);
  }

  private void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  private void space(LinearLayout l, int n) {
    View v = new View(this);
    l.addView(
        v,
        l.getOrientation() == LinearLayout.HORIZONTAL
            ? new LinearLayout.LayoutParams(dp(n), 1)
            : new LinearLayout.LayoutParams(1, dp(n)));
  }

  private LinearLayout.LayoutParams flex() {
    return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
  }

  private void click(View v, String a, Runnable run) {
    v.setContentDescription(a);
    v.setFocusable(true);
    v.setOnClickListener(w -> run.run());
  }

  private FrameLayout.LayoutParams overlay(int w, int h, int g, int x, int y) {
    FrameLayout.LayoutParams p =
        new FrameLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h), g);
    p.setMargins(dp(x), dp(y), dp(x), dp(y));
    return p;
  }

  private Icon icon(int kind, String desc, Runnable run) {
    Icon a = new Icon(kind);
    a.setBackground(tap(SURFACE, EDGE, 12));
    click(a, desc, run);
    a.setTooltipText(desc);
    return a;
  }

  private void layout() {
    boolean wide =
        getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
            && getResources().getConfiguration().screenWidthDp >= 600;
    landscape = wide;
    LinearLayout root = col();
    root.setBackgroundColor(CARBON);
    setContentView(root);
    LinearLayout header = row();
    pad(header, 16, 8);
    Icon back = icon(0, "Back to project", this::onBackPressed);
    header.addView(back, dp(48), dp(48));
    space(header, 12);
    LinearLayout heads = col();
    TextView section = mono("MODEL INSPECTOR", 10, MUTED);
    heads.addView(section);
    space(heads, 3);
    projectTitle = label("Opening scan", 21, IVORY, true);
    projectTitle.setEllipsize(TextUtils.TruncateAt.END);
    projectTitle.setSingleLine(true);
    heads.addView(projectTitle);
    header.addView(heads, flex());
    space(header, 8);
    header.addView(icon(1, "Scan information", this::details), dp(48), dp(48));
    root.addView(header, MATCH_PARENT, WRAP_CONTENT);
    LinearLayout body = wide ? row() : col();
    root.addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
    scene = new FrameLayout(this);
    scene.setBackgroundColor(0xff121615);
    viewport =
        new ViewerSurface(
            this,
            m -> {
              gpuError = m;
              refresh();
            });
    scene.addView(viewport, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    viewport.backdrop(bg);
    badge = mono(preset == 0 ? "PERSPECTIVE  ▾" : "ORTHOGRAPHIC  ▾", 11, IVORY);
    badge.setBackground(tap(0xe01b211f, EDGE, 8));
    pad(badge, 10, 5);
    badge.setMinHeight(dp(48));
    badge.setGravity(Gravity.CENTER);
    click(badge, "Change view orientation", this::orientations);
    scene.addView(badge, overlay(WRAP_CONTENT, WRAP_CONTENT, Gravity.START | Gravity.TOP, 12, 12));
    gridLabel = mono("", 10, IVORY);
    gridLabel.setBackground(box(0xe01b211f, 0, 4));
    pad(gridLabel, 7, 5);
    scene.addView(
        gridLabel, overlay(WRAP_CONTENT, WRAP_CONTENT, Gravity.START | Gravity.BOTTOM, 12, 14));
    LinearLayout tools = row();
    Icon backg = icon(2, "Change viewport background", this::background);
    Icon fit =
        icon(
            3,
            "Fit model in view",
            () -> {
              viewport.fit();
              viewport.announceForAccessibility("Model framed");
            });
    tools.addView(backg, dp(48), dp(48));
    space(tools, 6);
    tools.addView(fit, dp(48), dp(48));
    scene.addView(tools, overlay(WRAP_CONTENT, WRAP_CONTENT, Gravity.END | Gravity.BOTTOM, 12, 12));
    cover = col();
    cover.setGravity(Gravity.CENTER);
    pad(cover, 28, 12);
    cover.setBackgroundColor(0xfa121615);
    wheel = new ProgressBar(this);
    wheel.setIndeterminateTintList(ColorStateList.valueOf(LIME));
    cover.addView(wheel, dp(32), dp(32));
    space(cover, 12);
    coverText = label("Reading geometry…", 16, IVORY, false);
    coverText.setGravity(Gravity.CENTER);
    cover.addView(coverText);
    scene.addView(cover, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    body.addView(
        scene,
        wide
            ? new LinearLayout.LayoutParams(0, MATCH_PARENT, 1)
            : new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
    LinearLayout controls = col();
    pad(controls, 16, 13);
    standardControls = controls;
    stats = mono("", 12, IVORY);
    stats.setMaxLines(2);
    controls.addView(stats);
    space(controls, 5);
    hint = label("Drag to orbit · pinch to zoom", 12, MUTED, false);
    controls.addView(hint);
    space(controls, 12);
    selector = row();
    selector.setBackground(box(CARBON, EDGE, 10));
    pad(selector, 3, 3);
    for (int i = 0; i < 3; i++) {
      final int index = i;
      TextView v = label(names[i], 14, IVORY, true);
      v.setGravity(Gravity.CENTER);
      v.setSingleLine();
      v.setMinHeight(dp(48));
      click(v, names[i] + " view", () -> select(index, true));
      modes[i] = v;
      selector.addView(v, new LinearLayout.LayoutParams(0, dp(48), 1));
    }
    controls.addView(selector, MATCH_PARENT, WRAP_CONTENT);
    space(controls, 10);
    LinearLayout actions = row();
    trim = label("Trim", 15, IVORY, true);
    trim.setGravity(Gravity.CENTER);
    trim.setBackground(tap(SURFACE, EDGE, 10));
    trim.setMinHeight(dp(50));
    click(trim, "Trim mesh", this::beginCrop);
    actions.addView(trim, dp(88), WRAP_CONTENT);
    space(actions, 8);
    export = label("Export model", 16, INK, true);
    export.setGravity(Gravity.CENTER);
    export.setBackground(tap(LIME, 0, 10));
    export.setMinHeight(dp(50));
    click(export, "Export model", this::formats);
    actions.addView(export, flex());
    controls.addView(actions, MATCH_PARENT, WRAP_CONTENT);
    ScrollView scroll = new ScrollView(this);
    controlScroll = scroll;
    scroll.setFillViewport(false);
    LinearLayout container = col();
    container.addView(controls);
    buildCrop();
    container.addView(cropControls);
    scroll.addView(container);
    scroll.setBackgroundColor(CARBON);
    body.addView(
        scroll,
        wide
            ? new LinearLayout.LayoutParams(dp(262), MATCH_PARENT)
            : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    if (!wide)
      body.addOnLayoutChangeListener(
          (v, l, t, r, b, ol, ot, orr, ob) -> {
            if (editing) sizeControls();
          });
  }

  private void refresh() {
    if (state == null || export == null || isFinishing() || isDestroyed()) return;
    projectTitle.setText(state.loaded ? state.title : "Opening scan");
    boolean ok = state.mesh != null;
    if (ok && state.active != null && displayed != state.active) {
      displayed = state.active;
      viewport.mesh(displayed, state.mesh);
      if (state.mesh.faces() == 0) mode = 1;
    }
    select(mode, false);
    updateGrid();
    if (ok && state.active != null) {
      ViewerMesh shown = state.active;
      stats.setText(
          numbers(shown.vertices()) + " vertices  /  " + numbers(shown.faces()) + " faces");
      hint.setText(
          ViewerCrop.full(state.shownLimits)
              ? "Drag to orbit · pinch to zoom"
              : "Trimmed preview · original unchanged");
    } else {
      stats.setText(state.loaded ? "Geometry unavailable" : "Loading scan");
      hint.setText("Source photographs stay on this device.");
    }
    String issue = state.problem != null ? state.problem : gpuError;
    cover.setVisibility(!ok || issue != null ? View.VISIBLE : View.GONE);
    wheel.setVisibility(issue != null ? View.GONE : View.VISIBLE);
    coverText.setText(issue != null ? issue : "Reading geometry…");
    if (editing && state.loaded) rebindCrop();
    viewport.trimBox(editing ? state.limits : null);
    sizeControls();
    standardControls.setVisibility(editing ? View.GONE : View.VISIBLE);
    cropControls.setVisibility(editing ? View.VISIBLE : View.GONE);
    boolean nonempty = ok && state.active != null && state.active.vertices() > 0;
    trim.setEnabled(ok && !state.saving && !state.trimming && gpuError == null);
    trim.setAlpha(trim.isEnabled() ? 1f : .46f);
    trim.setText(ViewerCrop.full(state.shownLimits) ? "Trim" : "Edit trim");
    export.setText(ViewerCrop.full(state.shownLimits) ? "Export model" : "Export trim");
    if (ok && state.mesh.faces() == 0) cropHelp.setText("Keep points inside the selected bounds.");
    trimStatus.setText(
        state.trimming
            ? "Updating mesh…"
            : !nonempty
                ? "No geometry inside bounds"
                : numbers(state.active.faces() > 0 ? state.active.faces() : state.active.vertices())
                    + (state.active.faces() > 0 ? " triangles kept" : " points kept"));
    trimDone.setEnabled(nonempty && !state.trimming);
    trimDone.setAlpha(trimDone.isEnabled() ? 1f : .45f);
    export.setEnabled(nonempty && !state.saving && !state.trimming);
    export.setAlpha(export.isEnabled() ? 1f : .46f);
    saveProgress();
    if (state.notice != null) {
      String notice = state.notice;
      state.notice = null;
      if (notice.startsWith("Export failed"))
        new AlertDialog.Builder(this)
            .setTitle("Could not save model")
            .setMessage(notice)
            .setPositiveButton("Close", null)
            .show();
      else Toast.makeText(this, notice, Toast.LENGTH_LONG).show();
    }
  }

  private void saveProgress() {
    if (isDestroyed() || isFinishing()) return;
    if (state.saving) {
      if (saving == null) {
        saving = new ProgressDialog(this);
        saving.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        saving.setMax(100);
        saving.setTitle(state.operation);
        saving.setMessage("Writing your selected copy…");
        saving.setCancelable(false);
        saving.show();
      }
      saving.setProgress(state.percent);
    } else if (saving != null) {
      saving.dismiss();
      saving = null;
    }
  }

  private void select(int selected, boolean announce) {
    if (selected < 0 || selected > 2) selected = 0;
    mode = selected;
    for (int i = 0; i < modes.length; i++) {
      TextView v = modes[i];
      boolean on = mode == i;
      v.setSelected(on);
      v.setTextColor(on ? INK : IVORY);
      v.setBackground(tap(on ? LIME : CARBON, 0, 7));
      v.setEnabled(state.mesh != null && (i == 1 || state.mesh.faces() > 0));
      v.setAlpha(v.isEnabled() ? 1 : .40f);
    }
    viewport.mode(mode);
    if (announce) viewport.announceForAccessibility(names[mode] + " view");
  }

  private void sizeControls() {
    if (controlScroll == null || landscape) return;
    View parent = (View) controlScroll.getParent();
    if (parent == null) return;
    int available = parent.getHeight();
    if (available <= 0) return;
    int wanted = editing ? Math.min(dp(326), (int) (available * .58f)) : WRAP_CONTENT;
    ViewGroup.LayoutParams lp = controlScroll.getLayoutParams();
    if (lp.height != wanted) {
      lp.height = wanted;
      controlScroll.setLayoutParams(lp);
    }
  }

  private TextView control(String title, boolean accent, Runnable action) {
    TextView v = label(title, 14, accent ? INK : IVORY, true);
    v.setGravity(Gravity.CENTER);
    v.setMinHeight(dp(48));
    v.setBackground(tap(accent ? LIME : SURFACE, accent ? 0 : EDGE, 9));
    click(v, title, action);
    return v;
  }

  private void beginCrop() {
    if (state.mesh == null || state.trimming || gpuError != null) return;
    priorRange = state.limits.clone();
    editing = true;
    axis = 1;
    rebindCrop();
    refresh();
  }

  private void finishCrop(boolean keep) {
    if (!editing) return;
    if (keep && (state.trimming || state.active == null || state.active.vertices() == 0)) return;
    editing = false;
    if (!keep) state.crop(priorRange == null ? ViewerCrop.full() : priorRange);
    priorRange = null;
    refresh();
  }

  private void buildCrop() {
    cropControls = col();
    pad(cropControls, 16, 10);
    TextView title = label("Trim geometry", 18, IVORY, true);
    cropControls.addView(title);
    space(cropControls, 4);
    cropHelp = label("Keep whole triangles inside the box. Edges remain open.", 12, MUTED, false);
    cropControls.addView(cropHelp);
    space(cropControls, 8);
    LinearLayout axes = row();
    String[] name = {"X · width", "Y · height", "Z · depth"};
    for (int i = 0; i < 3; i++) {
      final int index = i;
      TextView v =
          control(
              name[i],
              false,
              () -> {
                axis = index;
                rebindCrop();
              });
      axisButtons[i] = v;
      if (i > 0) space(axes, 5);
      axes.addView(v, flex());
    }
    cropControls.addView(axes, MATCH_PARENT, WRAP_CONTENT);
    loLabel = mono("START", 11, IVORY);
    hiLabel = mono("END", 11, IVORY);
    loBar = rangeBar("Lower trim limit", false);
    hiBar = rangeBar("Upper trim limit", true);
    cropControls.addView(loLabel);
    cropControls.addView(loBar, MATCH_PARENT, dp(48));
    cropControls.addView(hiLabel);
    cropControls.addView(hiBar, MATCH_PARENT, dp(48));
    trimStatus = mono("", 11, LIME);
    cropControls.addView(trimStatus);
    space(cropControls, 8);
    LinearLayout row = row();
    row.addView(
        control(
            "Reset",
            false,
            () -> {
              state.crop(ViewerCrop.full());
              rebindCrop();
            }),
        flex());
    space(row, 6);
    row.addView(control("Cancel", false, () -> finishCrop(false)), flex());
    space(row, 6);
    trimDone = control("Done", true, () -> finishCrop(true));
    row.addView(trimDone, flex());
    cropControls.addView(row, MATCH_PARENT, WRAP_CONTENT);
    cropControls.setVisibility(View.GONE);
  }

  private SeekBar rangeBar(String desc, boolean upper) {
    SeekBar bar = new SeekBar(this);
    bar.setMax(100);
    bar.setThumbTintList(ColorStateList.valueOf(LIME));
    bar.setProgressTintList(ColorStateList.valueOf(LIME));
    bar.setContentDescription(desc);
    bar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int value, boolean user) {
            if (binding || !user || state.mesh == null || !editing) return;
            int[] next = state.limits.clone();
            int min = 2 * axis, max = min + 1;
            if (upper) next[max] = Math.max(next[min], value);
            else next[min] = Math.min(next[max], value);
            if (!Arrays.equals(next, state.limits)) state.crop(next);
            rebindCrop();
          }
        });
    return bar;
  }

  private void rebindCrop() {
    if (loBar == null || state == null) return;
    binding = true;
    int lo = state.limits[2 * axis], hi = state.limits[2 * axis + 1];
    loBar.setProgress(lo);
    hiBar.setProgress(hi);
    for (int i = 0; i < 3; i++) {
      axisButtons[i].setSelected(i == axis);
      axisButtons[i].setTextColor(i == axis ? INK : IVORY);
      axisButtons[i].setBackground(tap(i == axis ? LIME : SURFACE, i == axis ? 0 : EDGE, 9));
    }
    String letter = "XYZ".substring(axis, axis + 1);
    loLabel.setText(letter + " START  " + limitLabel(lo));
    hiLabel.setText(letter + " END    " + limitLabel(hi));
    loBar.setContentDescription(letter + " lower trim limit, " + limitLabel(lo));
    hiBar.setContentDescription(letter + " upper trim limit, " + limitLabel(hi));
    binding = false;
  }

  private String limitLabel(int fraction) {
    if (state.mesh == null) return fraction + "%";
    double v = ViewerCrop.coordinate(state.mesh, axis, fraction);
    return String.format(Locale.US, "%.4g", v)
        + (Boolean.TRUE.equals(ModelFacts.metric(state.result.opt("metric"))) ? " m" : " u")
        + "  ·  "
        + fraction
        + "%";
  }

  private static String numbers(int n) {
    return NumberFormat.getIntegerInstance(Locale.US).format(n);
  }

  private void orientations() {
    String[] items = {
      "Perspective · three-quarter",
      "Orthographic · front",
      "Orthographic · right",
      "Orthographic · top"
    };
    new AlertDialog.Builder(this)
        .setTitle("View orientation")
        .setItems(
            items,
            (d, i) -> {
              preset = i;
              viewport.orientation(i);
              badge.setText(i == 0 ? "PERSPECTIVE  ▾" : "ORTHOGRAPHIC  ▾");
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void updateGrid() {
    if (gridLabel == null) return;
    if (state.mesh == null || bg == 2) {
      gridLabel.setVisibility(View.GONE);
      return;
    }
    double step = ViewerSurface.gridStep(ViewerSurface.radius(state.mesh));
    boolean metric = Boolean.TRUE.equals(ModelFacts.metric(state.result.opt("metric")));
    String unit = metric ? " m" : " units";
    if (metric && step < .01) {
      step *= 1000;
      unit = " mm";
    } else if (metric && step < 1) {
      step *= 100;
      unit = " cm";
    }
    java.text.DecimalFormat fmt =
        new java.text.DecimalFormat(
            (step < .001 || step >= 100000) ? "0.##E0" : "0.###",
            new java.text.DecimalFormatSymbols(Locale.US));
    gridLabel.setText("GRID  " + fmt.format(step) + unit);
    gridLabel.setVisibility(View.VISIBLE);
  }

  private void background() {
    String[] items = {"Carbon with grid", "Chalk with grid", "Black, no grid"};
    new AlertDialog.Builder(this)
        .setTitle("Viewport background")
        .setSingleChoiceItems(
            items,
            bg,
            (d, i) -> {
              bg = i;
              viewport.backdrop(i);
              updateGrid();
              d.dismiss();
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void details() {
    if (state.mesh == null) {
      Toast.makeText(
              this, state.loaded ? "No geometry information" : "Opening scan", Toast.LENGTH_SHORT)
          .show();
      return;
    }
    JSONObject r = state.result;
    ViewerMesh m = state.active != null && state.active.vertices() > 0 ? state.active : state.mesh;
    Boolean recordedScale = ModelFacts.metric(r.opt("metric"));
    boolean metric = Boolean.TRUE.equals(recordedScale);
    String scale =
        recordedScale != null
            ? (metric
                ? "Metric estimate (metres). Not survey-grade."
                : "Relative units. Set a known reference length in Blender before measuring.")
            : "Scale was not recorded. Do not use for measurement.";
    StringBuilder text = new StringBuilder();
    text.append(numbers(m.vertices()))
        .append(" vertices · ")
        .append(numbers(m.faces()))
        .append(" triangles\n");
    int supplied = r.optInt("sourceFrames", -1);
    int selected = r.optInt("selectedFrames", -1);
    int tested = r.optInt("testedFrames", -1);
    int registered = r.optInt("registeredFrames", -1);
    int used = r.optInt("frames", -1);
    if (supplied >= 0) text.append("Supplied views: ").append(supplied).append('\n');
    if (selected >= 0) text.append("Selected for this pass: ").append(selected).append('\n');
    if (tested >= 0) text.append("Tested views: ").append(tested).append('\n');
    if (registered >= 0) text.append("Registered views: ").append(registered).append('\n');
    if (used >= 0) text.append("Fused views: ").append(used).append('\n');
    String method = r.optString("method", "");
    if (!method.isEmpty()) text.append(method).append('\n');
    if (r.optInt("refinedColorVertices", 0) > 0) {
      text.append("Source-verified Detail colour: ")
          .append(numbers(r.optInt("refinedColorVertices")))
          .append(" vertices\n");
    }
    if (!ViewerCrop.full(state.shownLimits))
      text.append(
          "\nTrimmed preview (whole triangles only; open boundaries). Original unchanged.\n");
    text.append("\nScale\n").append(scale).append("\n\nBounds (X × Y × Z)\n");
    for (int i = 0; i < 3; i++) {
      if (i > 0) text.append(" × ");
      text.append(String.format(Locale.US, "%.3g", m.max[i] - m.min[i]));
    }
    text.append(metric ? " m" : " units");
    JSONArray warnings = r.optJSONArray("warnings");
    if (warnings != null && warnings.length() > 0) {
      text.append("\n\nReconstruction notes");
      for (int i = 0; i < warnings.length(); i++) text.append("\n• ").append(warnings.optString(i));
    }
    text.append("\n\nDrag to orbit, pinch to zoom, drag two fingers to pan. Double tap to fit.");
    new AlertDialog.Builder(this)
        .setTitle("Scan information")
        .setMessage(text)
        .setPositiveButton("Close", null)
        .show();
  }

  private void formats() {
    if (state.active == null || state.active.vertices() == 0 || state.saving || state.trimming)
      return;
    panel = new Dialog(this);
    LinearLayout l = col();
    pad(l, 20, 20);
    l.setBackground(box(SURFACE, EDGE, 18));
    TextView head = label("Export model", 24, IVORY, true);
    l.addView(head);
    space(l, 6);
    l.addView(
        label(
            ViewerCrop.full(state.shownLimits)
                ? "Save a copy. The original scan stays here."
                : "Save the trim as a new copy. Open boundaries; no caps. The original stays here.",
            14,
            MUTED,
            false));
    space(l, 16);
    option(l, "GLB", "Blender-ready scene · geometry and vertex colour", "glb");
    space(l, 8);
    option(
        l,
        "PLY",
        ViewerCrop.full(state.shownLimits)
            ? "Original coloured geometry · ASCII format"
            : "Trimmed coloured geometry · ASCII format",
        "ply");
    space(l, 12);
    Boolean recorded = ModelFacts.metric(state.result.opt("metric"));
    String scale =
        recorded == null
            ? "Scale was not recorded. Do not use for measurement."
            : recorded
                ? "Estimated metric scale. Not for precision measurement."
                : "Scale is not absolute. Set a reference length before measuring.";
    l.addView(label(scale, 13, MUTED, false));
    space(l, 8);
    TextView cancel = label("Cancel", 14, IVORY, true);
    cancel.setGravity(Gravity.CENTER);
    cancel.setBackground(tap(SURFACE, EDGE, 10));
    cancel.setMinHeight(dp(48));
    click(cancel, "Cancel export", () -> panel.dismiss());
    l.addView(cancel, MATCH_PARENT, WRAP_CONTENT);
    ScrollView sc = new ScrollView(this);
    sc.addView(l);
    panel.setContentView(sc);
    Window w = panel.getWindow();
    if (w != null) {
      w.setBackgroundDrawableResource(android.R.color.transparent);
      w.setGravity(Gravity.BOTTOM);
      w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels, dp(540)), WRAP_CONTENT);
    }
    panel.show();
  }

  private void option(LinearLayout l, String tag, String desc, String format) {
    LinearLayout b = col();
    pad(b, 14, 12);
    b.setBackground(tap(CARBON, EDGE, 10));
    b.addView(mono(tag, 17, LIME));
    space(b, 3);
    b.addView(label(desc, 14, IVORY, false));
    click(
        b,
        "Save " + tag + ". " + desc,
        () -> {
          panel.dismiss();
          pick(format);
        });
    l.addView(b, MATCH_PARENT, WRAP_CONTENT);
  }

  private void pick(String format) {
    pending = format;
    String safe = state.title.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", "_").trim();
    if (safe.length() > 64) safe = safe.substring(0, 64);
    if (safe.isEmpty()) safe = "PhotoRender-scan";
    Intent i =
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(format.equals("glb") ? "model/gltf-binary" : "application/octet-stream")
            .putExtra(
                Intent.EXTRA_TITLE,
                safe + (ViewerCrop.full(state.shownLimits) ? "" : "-trimmed") + "." + format);
    try {
      startActivityForResult(i, SAVE);
    } catch (ActivityNotFoundException e) {
      pending = "";
      Toast.makeText(this, "No system document picker available.", Toast.LENGTH_LONG).show();
    }
  }

  @Override
  public void onActivityResult(int request, int result, Intent i) {
    super.onActivityResult(request, result, i);
    if (request != SAVE || state == null) return;
    String fmt = pending;
    pending = "";
    if (result != RESULT_OK || i == null || i.getData() == null) return;
    if (!"content".equals(i.getData().getScheme()) || (!fmt.equals("glb") && !fmt.equals("ply"))) {
      Toast.makeText(this, "Invalid save destination. No file was written.", Toast.LENGTH_LONG)
          .show();
      return;
    }
    if (state.loaded && state.mesh == null) {
      Toast.makeText(this, "Cannot export an unreadable model.", Toast.LENGTH_LONG).show();
      return;
    }
    state.deferredUri = i.getData();
    state.deferredFormat = fmt;
    state.drainExport();
  }

  /** Small optical instrument glyphs drawn at device density, not emoji/font-dependent. */
  private final class Icon extends View {
    final int kind;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    Icon(int type) {
      super(ViewerActivity.this);
      kind = type;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(
        android.view.accessibility.AccessibilityNodeInfo a) {
      super.onInitializeAccessibilityNodeInfo(a);
      a.setClassName("android.widget.Button");
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      c.save();
      float unit = Math.min(getWidth(), getHeight()) / 48f;
      c.translate(getWidth() * .5f, getHeight() * .5f);
      c.scale(unit, unit);
      p.setColor(IVORY);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(1.7f);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeJoin(Paint.Join.ROUND);
      if (kind == 0) {
        Path t = new Path();
        t.moveTo(2, -7);
        t.lineTo(-5, 0);
        t.lineTo(2, 7);
        c.drawPath(t, p);
        c.drawLine(-4, 0, 8, 0, p);
      } else if (kind == 1) {
        c.drawCircle(0, 0, 8, p);
        c.drawLine(0, 0, 0, 4, p);
        c.drawPoint(0, -4, p);
      } else if (kind == 2) {
        c.drawCircle(0, 0, 8, p);
        p.setStyle(Paint.Style.FILL);
        c.drawArc(-8, -8, 8, 8, -90, 180, true, p);
      } else {
        for (int k = 0; k < 4; k++) {
          c.drawLine(-8, -8, -3, -8, p);
          c.drawLine(-8, -8, -8, -3, p);
          c.rotate(90);
        }
        c.drawCircle(0, 0, 2, p);
      }
      c.restore();
    }
  }
}
