package com.samilososami.photorender;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
  static final int CARBON = 0xff101415,
      SURFACE = 0xff1a201f,
      LINE = 0xff37413c,
      WHITE = 0xfff2efe9,
      MUTED = 0xffa4afa8,
      ACID = 0xffc9f96b,
      ALERT = 0xffffb29d;
  static final String DIR = "scan_dir";
  static final int PICK = 7201, CAPTURE = 7202, NOTIFY = 7203, RESCUE_PLY = 7204;
  static final int HOME = 0, NEW = 1, PROJECT = 2, GUIDE = 3, FRAMES = 4, DAMAGED = 5;
  private int page = HOME, guideReturn = HOME, frameIndex = 0;
  private boolean exampleOpening = false;
  private String pendingSource, pendingRenderDir, pendingDamagedPly, pendingCaptureDir, pendingPickDir;
  private String pendingInventoryKey = "", inventoryKey = "";
  private FrameSources inventory;
  private static final ExecutorService INVENTORY = Executors.newSingleThreadExecutor();
  private static final ExecutorService RESCUE_IO = Executors.newSingleThreadExecutor();
  private static volatile String localRescuePath = "";
  private File scan;
  private final ProjectModalScope modalScope = new ProjectModalScope();
  private AlertDialog projectModal;
  private String formName = "", formMode = "object", formQuality = "balanced";
  private boolean watching = false, resumed = false, prompting = false;
  private Typeface normal, heavy;
  private ScrollView scroll;
  private LinearLayout body;
  private FrameLayout shell;
  private EditText nameInput;
  private final Map<String, TextView> libraryStatus = new HashMap<>();
  private static final ExecutorService THUMBS = Executors.newSingleThreadExecutor();
  private static final android.util.LruCache<String, Bitmap> CACHE =
      new android.util.LruCache<String, Bitmap>(4 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
          return Math.max(1, b.getAllocationByteCount() / 1024);
        }
      };
  private final BroadcastReceiver receiver =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
          if (!resumed || (page != PROJECT && page != HOME && page != DAMAGED)) return;
          String path = i.getStringExtra(DIR);
          if ((page == PROJECT || page == DAMAGED)
              && scan != null
              && path != null
              && !scan.getPath().equals(path)) return;
          if (page == HOME && path != null && libraryStatus.containsKey(path)) {
            try {
              File d = ProjectStore.checked(MainActivity.this, path);
              JSONObject record = ProjectStore.read(d);
              libraryStatus.get(path).setText(rowStatus(d, record, ProjectStore.frames(d).length));
              return;
            } catch (Exception ignored) {
            }
          }
          if (!refreshLive()) draw(true);
        }
      };

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().setStatusBarColor(CARBON);
    getWindow().setNavigationBarColor(CARBON);
    normal = Typeface.createFromAsset(getAssets(), "type/Lato-Regular.ttf");
    heavy = Typeface.createFromAsset(getAssets(), "type/Lato-Heavy.ttf");
    if (b != null) {
      page = b.getInt("page", HOME);
      frameIndex = b.getInt("frameIndex", 0);
      guideReturn = b.getInt("guideReturn", HOME);
      formName = b.getString("formName", "");
      formMode = b.getString("formMode", "object");
      formQuality = b.getString("formQuality", "balanced");
      prompting = b.getBoolean("prompting");
      pendingSource = b.getString("pendingSource");
      pendingRenderDir = b.getString("pendingRenderDir");
      pendingDamagedPly = b.getString("pendingDamagedPly");
      pendingCaptureDir = b.getString("pendingCaptureDir");
      pendingPickDir = b.getString("pendingPickDir");
      String path = b.getString(DIR);
      if (path != null)
        try {
          scan =
              page == DAMAGED
                  ? ProjectStore.checkedDamaged(this, path)
                  : ProjectStore.checked(this, path);
        } catch (Exception e) {
          page = HOME;
        }
    } else applyIntent(getIntent());
  }

  private void applyIntent(Intent i) {
    if (i != null && "photorender.OPEN".equals(i.getAction()))
      try {
        scan = ProjectStore.checked(this, i.getStringExtra(DIR));
        page = PROJECT;
      } catch (Exception ignored) {
        page = HOME;
      }
  }

  @Override
  protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    setIntent(i);
    if (i != null && "photorender.OPEN".equals(i.getAction())) {
      dismissProjectModal();
      // A pending notification-permission continuation also belongs to its original screen.
      // External document/camera results keep their independently bound original targets.
      pendingSource = null;
      pendingRenderDir = null;
      prompting = false;
    }
    applyIntent(i);
    draw(false);
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    if (!watching) {
      IntentFilter f = new IntentFilter(ProjectStore.CHANGE);
      androidx.core.content.ContextCompat.registerReceiver(
          this, receiver, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
      watching = true;
    }
    draw(false);
  }

  @Override
  protected void onPause() {
    super.onPause();
    resumed = false;
    if (watching) {
      unregisterReceiver(receiver);
      watching = false;
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putInt("page", page);
    b.putInt("frameIndex", frameIndex);
    b.putInt("guideReturn", guideReturn);
    b.putString("formName", formName);
    b.putString("formMode", formMode);
    b.putString("formQuality", formQuality);
    b.putBoolean("prompting", prompting);
    b.putString("pendingSource", pendingSource);
    b.putString("pendingRenderDir", pendingRenderDir);
    b.putString("pendingDamagedPly", pendingDamagedPly);
    b.putString("pendingCaptureDir", pendingCaptureDir);
    b.putString("pendingPickDir", pendingPickDir);
    if (scan != null) b.putString(DIR, scan.getPath());
  }

  @Override
  public void onBackPressed() {
    if (page == GUIDE) {
      go(guideReturn);
      return;
    }
    if (page == FRAMES) {
      go(PROJECT);
      return;
    }
    if (page != HOME) {
      go(HOME);
      return;
    }
    super.onBackPressed();
  }

  private int dp(float i) {
    return (int) (getResources().getDisplayMetrics().density * i + .5f);
  }

  private LinearLayout col() {
    LinearLayout v = new LinearLayout(this);
    v.setOrientation(LinearLayout.VERTICAL);
    return v;
  }

  private LinearLayout row() {
    LinearLayout v = new LinearLayout(this);
    v.setOrientation(LinearLayout.HORIZONTAL);
    v.setGravity(Gravity.CENTER_VERTICAL);
    return v;
  }

  private LinearLayout.LayoutParams lp(int w, int h) {
    return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
  }

  private void pad(View v, int l, int t, int r, int b) {
    v.setPadding(dp(l), dp(t), dp(r), dp(b));
  }

  private TextView text(String s, float size, int color, Typeface font) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setTypeface(font);
    t.setIncludeFontPadding(false);
    return t;
  }

  private TextView mono(String s) {
    TextView t = text(s, 10, MUTED, Typeface.MONOSPACE);
    t.setLetterSpacing(.10f);
    return t;
  }

  private GradientDrawable bg(int color, int border, float radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radius));
    if (border != 0) g.setStroke(dp(1), border);
    return g;
  }

  private void action(View v, int fill, int border, int rad, Runnable fn) {
    v.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(fill == ACID ? 0x40000000 : 0x33ffffff),
            bg(fill, border, rad),
            null));
    v.setClickable(true);
    v.setFocusable(true);
    v.setOnClickListener(x -> fn.run());
  }

  private TextView call(String label, boolean primary, Runnable run) {
    Button t = new Button(this);
    t.setAllCaps(false);
    t.setStateListAnimator(null);
    t.setText(label);
    t.setTextColor(primary ? CARBON : WHITE);
    t.setTextSize(16);
    t.setTypeface(heavy);
    t.setMinHeight(dp(52));
    t.setMinimumHeight(dp(52));
    t.setMinWidth(0);
    t.setGravity(Gravity.CENTER);
    t.setIncludeFontPadding(false);
    pad(t, 14, 12, 14, 12);
    action(t, primary ? ACID : SURFACE, primary ? 0 : LINE, 5, run);
    return t;
  }

  private TextView plain(String label, Runnable run) {
    TextView t = text(label, 14, WHITE, heavy);
    t.setMinHeight(dp(48));
    t.setGravity(Gravity.CENTER);
    pad(t, 12, 8, 12, 8);
    action(t, CARBON, 0, 4, run);
    return t;
  }

  private void space(LinearLayout p, int size) {
    View v = new View(this);
    p.addView(v, lp(1, size));
  }

  private void gap(LinearLayout p, int size) {
    p.addView(new View(this), lp(size, 1));
  }

  private void line(LinearLayout p) {
    View v = new View(this);
    v.setBackgroundColor(LINE);
    p.addView(v, new LinearLayout.LayoutParams(-1, 1));
  }

  private void expand(LinearLayout p, View v) {
    p.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
  }

  private TextView label(String t) {
    TextView v = mono(t);
    v.setTextColor(ACID);
    return v;
  }

  private void go(int next) {
    if (page != next) dismissProjectModal();
    page = next;
    draw(false);
  }

  private void draw(boolean preserve) {
    if (isFinishing() || isDestroyed()) return;
    int pos = preserve && scroll != null ? scroll.getScrollY() : 0;
    nameInput = null;
    liveKind = "";
    shell = new FrameLayout(this);
    shell.setBackgroundColor(CARBON);
    setContentView(shell);
    scroll = new ScrollView(this);
    scroll.setClipToPadding(false);
    scroll.setFillViewport(false);
    scroll.setVerticalScrollBarEnabled(false);
    int width = Math.min(getResources().getDisplayMetrics().widthPixels, dp(720));
    shell.addView(
        scroll, new FrameLayout.LayoutParams(width, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    body = col();
    body.setFocusableInTouchMode(true);
    int side = width < dp(370) ? 16 : 22;
    pad(body, side, 8, side, 30);
    scroll.addView(body);
    try {
      switch (page) {
        case NEW:
          form();
          break;
        case GUIDE:
          guide();
          break;
        case FRAMES:
          sourceViewer();
          break;
        case DAMAGED:
          if (scan == null) {
            page = HOME;
            home();
          } else damagedProject();
          break;
        case PROJECT:
          if (scan == null) {
            page = HOME;
            home();
          } else detail();
          break;
        default:
          home();
      }
    } catch (Exception e) {
      body.removeAllViews();
      header("Library", () -> go(HOME));
      space(body, 24);
      body.addView(text("Couldn’t open this page", 29, WHITE, heavy));
      space(body, 12);
      body.addView(text(ProjectStore.message(e), 16, MUTED, normal));
      space(body, 20);
      body.addView(call("Back to library", true, () -> go(HOME)));
    }
    if (pos > 0) {
      ScrollView view = scroll;
      view.post(() -> view.scrollTo(0, pos));
    }
  }

  private void header(String back, Runnable nav) {
    LinearLayout h = row();
    if (back == null) {
      View mark = new Mark();
      h.addView(mark, lp(32, 32));
      gap(h, 9);
      TextView word = text("PhotoRender", 22, WHITE, heavy);
      word.setLetterSpacing(-.04f);
      expand(h, word);
      h.addView(plain("Field guide", () -> openGuide()));
    } else {
      TextView b = plain("‹   " + back, nav);
      b.setContentDescription("Back to " + back);
      h.addView(b);
      expand(h, new View(this));
      TextView tag = mono("PHOTORENDER");
      h.addView(tag);
    }
    body.addView(h, lp(-1, -2));
  }

  private class Mark extends View {
    Paint p = new Paint(1);

    Mark() {
      super(MainActivity.this);
    }

    protected void onDraw(Canvas c) {
      float k = getWidth() / 32f;
      c.save();
      c.scale(k, k);
      p.setColor(ACID);
      p.setStrokeWidth(1.7f);
      p.setStyle(Paint.Style.STROKE);
      Path path = new Path();
      path.moveTo(16, 3);
      path.lineTo(27, 9.5f);
      path.lineTo(27, 22.5f);
      path.lineTo(16, 29);
      path.lineTo(5, 22.5f);
      path.lineTo(5, 9.5f);
      path.close();
      path.moveTo(5, 9.5f);
      path.lineTo(16, 16);
      path.lineTo(27, 9.5f);
      path.moveTo(16, 16);
      path.lineTo(16, 29);
      path.moveTo(10.5f, 6.3f);
      path.lineTo(21.5f, 12.7f);
      c.drawPath(path, p);
      c.restore();
    }
  }

  private void section(String left, String right) {
    LinearLayout r = row();
    expand(r, label(left));
    r.addView(mono(right));
    body.addView(r, lp(-1, -2));
  }

  private void title(String s) {
    TextView t = text(s, 37, WHITE, heavy);
    t.setLetterSpacing(-.035f);
    t.setAccessibilityHeading(true);
    body.addView(t, lp(-1, -2));
  }

  private void desc(LinearLayout p, String s) {
    TextView t = text(s, 15, MUTED, normal);
    t.setLineSpacing(dp(2), 1);
    p.addView(t, lp(-1, -2));
  }

  private void startForm() {
    formName = "";
    formMode = "object";
    formQuality = "balanced";
    go(NEW);
  }

  private JSONObject recover(File dir) throws Exception {
    JSONObject j = ProjectStore.read(dir);
    if (!dir.equals(ReconstructionService.current)) {
      ReconstructionService.restorePublished(dir);
      ProjectStore.recover(dir, j);
      j = ProjectStore.read(dir);
      ProjectStore.cleanupRecoveredScratch(dir);
    }
    return j;
  }

  private static String stamp(long time) {
    return new SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH).format(new Date(time));
  }

  private String state(File d, JSONObject j, JSONObject result) {
    switch (j.optString("status")) {
      case "complete":
        return StoredModel.completeLabel(ProjectStore.activePublication(d, j),
            ProjectStore.hasStoredModel(d, j), metadataRecorded(result));
      case "queued":
        return "Queued";
      case "rendering":
        return "Reconstructing · " + j.optInt("percent") + "%";
      case "error":
        return "Needs attention";
      default:
        return "Draft";
    }
  }

  private static boolean metadataRecorded(JSONObject result) {
    return result != null && StoredModel.recordedMetadata(
        result.opt("vertices"), result.opt("faces"), result.opt("metric"));
  }

  private void home() throws Exception {
    libraryStatus.clear();
    ProjectStore.cleanupAbandonedRescues(this);
    List<File> dirs = ProjectStore.list(this);
    ArrayList<Record> rows = new ArrayList<>();
    ArrayList<File> broken = new ArrayList<>();
    for (File d : dirs) {
      try {
        JSONObject record = recover(d);
        if (!record.optBoolean("reference")) rows.add(new Record(d, record));
      } catch (Exception e) {
        if (!ExampleScan.ID.equals(d.getName())) broken.add(d);
      }
    }
    rows.sort((a, b) -> Long.compare(b.j.optLong("created"), a.j.optLong("created")));
    header(null, null);
    space(body, 17);
    section("FIELD SYSTEM   /   01", "ON DEVICE");
    space(body, 9);
    title("Scan library");
    space(body, 8);
    desc(body, "Turn overlapping photos into a 3D model.");
    space(body, 17);
    if (rows.isEmpty() && broken.isEmpty()) {
      OrbitPlate art = new OrbitPlate(this);
      body.addView(art, lp(-1, getResources().getConfiguration().orientation == 2 ? 155 : 178));
      space(body, 13);
    }
    body.addView(call("+   New scan", true, this::startForm), lp(-1, -2));
    if (ExampleScan.available(this)) exampleLink();
    space(body, 27);
    section("PROJECTS", String.format(Locale.ROOT, "%02d LOCAL", rows.size()));
    space(body, 12);
    line(body);
    if (rows.isEmpty()) {
      space(body, 19);
      body.addView(
          text(broken.isEmpty() ? "No scans yet" : "No readable projects", 20, WHITE, heavy));
      space(body, 6);
      desc(body, "Start a scan with your camera, or import photos you’ve already taken.");
    } else for (Record r : rows) projectRow(r);
    if (!broken.isEmpty()) {
      space(body, 24);
      section("WORKSPACES NEED ATTENTION", String.format(Locale.ROOT, "%02d LOCAL", broken.size()));
      space(body, 9);
      desc(
          body,
          "Unreadable records are still stored here. Review one to recover a copy or remove it.");
      space(body, 10);
      line(body);
      broken.sort(Comparator.comparing(File::getName));
      for (File d : broken) damagedRow(d);
    }
  }

  private String shortWorkspace(File d) {
    String id = d.getName();
    return id.substring(0, Math.min(8, id.length()));
  }

  private void damagedRow(File d) {
    LinearLayout item = row();
    pad(item, 0, 15, 0, 15);
    action(
        item,
        CARBON,
        0,
        3,
        () -> {
          scan = d;
          go(DAMAGED);
        });
    File[] frames = ProjectStore.frames(d);
    item.addView(thumb(frames.length > 0 ? frames[0] : null, "object"), lp(60, 60));
    gap(item, 13);
    LinearLayout words = col();
    words.addView(text("Damaged workspace · " + shortWorkspace(d), 17, WHITE, heavy));
    space(words, 5);
    words.addView(
        text(
            frames.length
                + " saved frame records"
                + (WorkspaceRescue.hasSavedPly(d) ? " · stored model" : ""),
            13,
            MUTED,
            normal));
    expand(item, words);
    gap(item, 8);
    item.addView(text("›", 25, ALERT, normal));
    body.addView(item, lp(-1, -2));
    line(body);
  }

  private void damagedProject() throws Exception {
    File d = ProjectStore.checkedDamaged(this, scan.getPath());
    header("Library", () -> go(HOME));
    space(body, 18);
    section("LOCAL RECOVERY", shortWorkspace(d).toUpperCase(Locale.ROOT));
    space(body, 10);
    title("Damaged workspace");
    space(body, 10);
    desc(
        body,
        "PhotoRender could not read or finish recovering this project record. Your saved files have"
            + " not been deleted.");
    space(body, 18);
    line(body);
    space(body, 14);
    File[] frames = ProjectStore.frames(d);
    body.addView(text(frames.length + " saved frame records", 20, WHITE, heavy));
    space(body, 5);
    desc(
        body,
        WorkspaceRescue.hasSavedPly(d)
            ? "A stored model file is present."
            : "No saved PLY model was found.");
    space(body, 8);
    desc(body, "Workspace ID: " + d.getName());
    space(body, 14);
    if (WorkspaceRescue.marker(d)) {
      desc(
          body,
          "An unfinished model publication is present. Recovery saves those model files separately"
              + " and does not present them as a completed result.");
      space(body, 12);
    }
    if (d.getPath().equals(localRescuePath) || ProjectStore.rescueBusy(d)) {
      body.addView(text("Local operation in progress", 18, ACID, heavy));
      space(body, 6);
      desc(
          body,
          "Wait until the current operation finishes. No original workspace is removed"
              + " automatically.");
      return;
    }
    body.addView(call("Recover as new draft", true, () -> rescueDialog(d)), lp(-1, -2));
    space(body, 8);
    desc(
        body,
        "Create a new project from saved files. Choose a name and subject. The original workspace"
            + " and its damaged record remain unchanged; a backup of the record is kept in the"
            + " copy.");
    if (WorkspaceRescue.hasSavedPly(d)) {
      space(body, 14);
      body.addView(call("Save stored PLY file", false, () -> chooseDamagedPly(d)), lp(-1, -2));
      space(body, 7);
      desc(
          body,
          "Save the stored geometry bytes using the Android document picker. The copy is not"
              + " repaired or verified for accuracy.");
    }
    space(body, 24);
    line(body);
    space(body, 14);
    body.addView(
        call("Delete damaged workspace", false, () -> confirmDamagedDelete(d)), lp(-1, -2));
    space(body, 8);
    desc(
        body,
        "Only this original workspace is removed, permanently. Recover a copy first if you need its"
            + " files.");
  }

  private ProjectModalScope.Token beginProjectModal(File target) {
    return modalScope.begin(target == null ? null : target.getPath(), page);
  }

  private boolean modalCurrent(ProjectModalScope.Token token) {
    return !isFinishing() && !isDestroyed()
        && modalScope.allows(token, scan == null ? null : scan.getPath(), page);
  }

  private void showProjectModal(AlertDialog dialog, ProjectModalScope.Token token) {
    AlertDialog previous = projectModal;
    projectModal = dialog;
    if (previous != null && previous != dialog) previous.dismiss();
    dialog.setOnDismissListener(ignored -> {
      modalScope.end(token);
      if (projectModal == dialog) projectModal = null;
    });
    dialog.show();
  }

  private void dismissProjectModal() {
    modalScope.clear();
    AlertDialog previous = projectModal;
    projectModal = null;
    if (previous != null) previous.dismiss();
  }

  private void rescueDialog(File d) {
    ProjectModalScope.Token scope = beginProjectModal(d);
    LinearLayout fields = col();
    pad(fields, 22, 6, 22, 10);
    EditText name = new EditText(this);
    name.setSingleLine(true);
    name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(80)});
    name.setText("Recovered scan · " + shortWorkspace(d));
    name.setContentDescription("Recovered project name");
    fields.addView(name, lp(-1, -2));
    space(fields, 12);
    desc(fields, "Choose the subject of these saved views:");
    space(fields, 6);
    RadioGroup modes = new RadioGroup(this);
    modes.setOrientation(RadioGroup.VERTICAL);
    RadioButton object = new RadioButton(this);
    object.setId(View.generateViewId());
    object.setText("Object");
    object.setMinHeight(dp(48));
    RadioButton room = new RadioButton(this);
    room.setId(View.generateViewId());
    room.setText("Room");
    room.setMinHeight(dp(48));
    modes.addView(object);
    modes.addView(room);
    fields.addView(modes, lp(-1, -2));
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Recover a copy")
            .setView(fields)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Recover copy", null)
            .create();
    dialog.setOnShowListener(
        x ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    v -> {
                      if (!modalCurrent(scope)) { dialog.dismiss(); return; }
                      String n = name.getText().toString().trim();
                      int checked = modes.getCheckedRadioButtonId();
                      if (n.isEmpty()) {
                        name.setError("Enter a name");
                        return;
                      }
                      if (checked != object.getId() && checked != room.getId()) {
                        Toast.makeText(this, "Choose Object or Room", Toast.LENGTH_SHORT).show();
                        return;
                      }
                      dialog.dismiss();
                      recoverDamaged(d, n, checked == object.getId() ? "object" : "room");
                    }));
    showProjectModal(dialog, scope);
  }

  private void recoverDamaged(File d, String name, String mode) {
    if (!localRescuePath.isEmpty() || ProjectStore.rescueBusy(d)) {
      alert("Workspace busy", "Wait for the current local operation to finish.");
      return;
    }
    localRescuePath = d.getPath();
    draw(true);
    Context app = getApplicationContext();
    RESCUE_IO.execute(
        () -> {
          try {
            File rescued = ProjectStore.rescueCopy(app, d.getPath(), name, mode);
            localRescuePath = "";
            ProjectStore.changed(app, d);
            ProjectStore.changed(app, rescued);
            runOnUiThread(
                () -> {
                  if (isDestroyed() || isFinishing()) return;
                  if (page == DAMAGED && d.equals(scan)) {
                    scan = rescued;
                    go(PROJECT);
                  } else
                    Toast.makeText(this, "Recovered copy saved in your library", Toast.LENGTH_LONG)
                        .show();
                });
          } catch (Exception e) {
            localRescuePath = "";
            ProjectStore.changed(app, d);
            runOnUiThread(
                () -> {
                  if (isDestroyed() || isFinishing()) return;
                  if (page == DAMAGED && d.equals(scan)) draw(true);
                  alert(
                      "Couldn’t recover a copy",
                      ProjectStore.message(e) + " The original workspace was not deleted.");
                });
          }
        });
  }

  private void chooseDamagedPly(File d) {
    if (ProjectStore.rescueBusy(d) || !localRescuePath.isEmpty()) {
      alert("Workspace busy", "Wait for the current local operation to finish.");
      return;
    }
    try {
      pendingDamagedPly = d.getPath();
      Intent intent =
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .setType("application/octet-stream")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_TITLE, "Recovered-" + shortWorkspace(d) + ".ply");
      startActivityForResult(intent, RESCUE_PLY);
    } catch (Exception e) {
      pendingDamagedPly = null;
      alert("Couldn’t open destination picker", ProjectStore.message(e));
    }
  }

  private void saveDamagedPly(String path, Uri destination) {
    try {
      File d = ProjectStore.checkedDamaged(this, path);
      if (ProjectStore.rescueBusy(d) || !localRescuePath.isEmpty()) {
        alert("Workspace busy", "Wait for the current local operation to finish.");
        return;
      }
      localRescuePath = d.getPath();
      draw(true);
      Context app = getApplicationContext();
      RESCUE_IO.execute(
          () -> {
            try {
              ProjectStore.exportDamagedPly(app, path, destination);
              localRescuePath = "";
              ProjectStore.changed(app, d);
              runOnUiThread(
                  () -> {
                    if (!isDestroyed() && !isFinishing()) {
                      if (page == DAMAGED && d.equals(scan)) draw(true);
                      alert(
                          "Stored PLY copied",
                          "The original workspace is unchanged. The saved file contains its"
                              + " existing geometry bytes.");
                    }
                  });
            } catch (Exception e) {
              localRescuePath = "";
              ProjectStore.changed(app, d);
              runOnUiThread(
                  () -> {
                    if (!isDestroyed() && !isFinishing()) {
                      if (page == DAMAGED && d.equals(scan)) draw(true);
                      alert(
                          "Couldn’t save PLY",
                          ProjectStore.message(e)
                              + " The selected destination may contain an incomplete copy; the"
                              + " original is unchanged.");
                    }
                  });
            }
          });
    } catch (Exception e) {
      alert("Couldn’t save PLY", ProjectStore.message(e));
    }
  }

  private void confirmDamagedDelete(File d) {
    ProjectModalScope.Token scope = beginProjectModal(d);
    AlertDialog confirmation = new AlertDialog.Builder(this)
        .setTitle("Delete damaged workspace " + shortWorkspace(d) + "?")
        .setMessage(
            "This permanently removes the selected original workspace, including its local source"
                + " photos and model files. A separate recovered copy, if any, stays in the"
                + " library.")
        .setNegativeButton("Keep workspace", null)
        .setPositiveButton(
            "Delete workspace",
            (dialog, which) -> {
              if (!modalCurrent(scope)) return;
              if (!localRescuePath.isEmpty() || ProjectStore.rescueBusy(d)) {
                alert("Workspace busy", "Wait for the current local operation to finish.");
                return;
              }
              localRescuePath = d.getPath();
              draw(true);
              Context app = getApplicationContext();
              RESCUE_IO.execute(
                  () -> {
                    try {
                      ProjectStore.deleteDamaged(app, d.getPath());
                      localRescuePath = "";
                      ProjectStore.changed(app, d);
                      runOnUiThread(
                          () -> {
                            if (!isDestroyed()
                                && !isFinishing()
                                && page == DAMAGED
                                && d.equals(scan)) {
                              scan = null;
                              go(HOME);
                            }
                          });
                    } catch (Exception e) {
                      localRescuePath = "";
                      ProjectStore.changed(app, d);
                      runOnUiThread(
                          () -> {
                            if (!isDestroyed() && !isFinishing()) {
                              if (page == DAMAGED && d.equals(scan)) draw(true);
                              alert("Couldn’t delete workspace", ProjectStore.message(e));
                            }
                          });
                    }
                  });
            })
        .create();
    showProjectModal(confirmation, scope);
  }

  private static class Record {
    File d;
    JSONObject j;

    Record(File d, JSONObject j) {
      this.d = d;
      this.j = j;
    }
  }

  private void projectRow(Record r) {
    LinearLayout item = row();
    pad(item, 0, 15, 0, 15);
    action(
        item,
        CARBON,
        0,
        2,
        () -> {
          scan = r.d;
          go(PROJECT);
        });
    File[] fs = ProjectStore.frames(r.d);
    item.addView(thumb(fs.length > 0 ? fs[0] : null, r.j.optString("mode")), lp(60, 60));
    gap(item, 13);
    LinearLayout words = col();
    TextView n = text(r.j.optString("name", "Untitled scan"), 19, WHITE, heavy);
    n.setMaxLines(2);
    n.setEllipsize(TextUtils.TruncateAt.END);
    words.addView(n);
    space(words, 5);
    TextView state = text(rowStatus(r.d, r.j, fs.length), 13, MUTED, normal);
    words.addView(state);
    libraryStatus.put(r.d.getPath(), state);
    expand(item, words);
    gap(item, 8);
    item.addView(text("›", 25, ACID, normal));
    body.addView(item, lp(-1, -2));
    line(body);
  }

  private String rowStatus(File d, JSONObject j, int count) {
    return (j.optString("mode").equals("room") ? "Room" : "Object")
        + "  ·  "
        + count
        + (count == 1 ? " frame  ·  " : " frames  ·  ")
        + (d.equals(PhotoImport.current) ? "Importing" : state(d, j,
            "complete".equals(j.optString("status")) && ProjectStore.hasStoredModel(d, j)
                ? ProjectStore.modelMetadata(d) : null));
  }

  private View thumb(File meta, String mode) {
    FrameLayout f = new FrameLayout(this);
    f.setBackground(bg(SURFACE, LINE, 3));
    f.setClipToOutline(true);
    TextView mark = text(mode.equals("room") ? "⌑" : "◇", 26, MUTED, normal);
    mark.setGravity(Gravity.CENTER);
    f.addView(mark, new FrameLayout.LayoutParams(-1, -1));
    if (meta == null) return f;
    File img = new File(meta.getParentFile(), meta.getName().replace(".json", ".jpg"));
    ImageView v = new ImageView(this);
    v.setScaleType(ImageView.ScaleType.CENTER_CROP);
    v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    f.addView(v, new FrameLayout.LayoutParams(-1, -1));
    String k = img.getPath() + ":" + img.lastModified();
    Bitmap hit = CACHE.get(k);
    if (hit != null) v.setImageBitmap(hit);
    else
      THUMBS.execute(
          () -> {
            try {
              BitmapFactory.Options o = new BitmapFactory.Options();
              o.inJustDecodeBounds = true;
              BitmapFactory.decodeFile(img.getPath(), o);
              int s = 1;
              while (Math.max(o.outWidth, o.outHeight) / s > 320) s *= 2;
              o.inSampleSize = s;
              o.inJustDecodeBounds = false;
              Bitmap b = orient(BitmapFactory.decodeFile(img.getPath(), o), angle(meta));
              if (b != null) {
                CACHE.put(k, b);
                v.post(
                    () -> {
                      if (v.isAttachedToWindow()) v.setImageBitmap(b);
                    });
              }
            } catch (Exception ignored) {
            }
          });
    return f;
  }

  private void exampleLink() {
    space(body, 10);
    LinearLayout card = row();
    pad(card, 12, 10, 12, 10);
    action(card, SURFACE, LINE, 4, this::openExample);
    ImageView preview = new ImageView(this);
    try (InputStream in = getAssets().open(ExampleScan.ASSETS + "/cover.jpg")) {
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inSampleSize = 2;
      preview.setImageBitmap(BitmapFactory.decodeStream(in, null, opts));
      preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
      card.addView(preview, lp(48, 48));
      gap(card, 12);
    } catch (IOException ignored) {
    }
    LinearLayout words = col();
    TextView tag = mono("SYNTHETIC REFERENCE");
    tag.setTextColor(MUTED);
    words.addView(tag);
    space(words, 4);
    words.addView(text("Explore example", 17, WHITE, heavy));
    expand(card, words);
    card.addView(text("↗", 20, ACID, normal));
    card.setContentDescription("Explore example: synthetic pottery reconstruction");
    body.addView(card, lp(-1, -2));
  }

  private void openExample() {
    if (exampleOpening) return;
    exampleOpening = true;
    Toast.makeText(this, "Opening synthetic reference model", Toast.LENGTH_SHORT).show();
    new Thread(
            () -> {
              try {
                File ref = ExampleScan.ensure(getApplicationContext());
                runOnUiThread(
                    () -> {
                      exampleOpening = false;
                      if (!isFinishing() && !isDestroyed() && resumed && page == HOME)
                        startActivity(
                            new Intent(this, ViewerActivity.class).putExtra(DIR, ref.getPath()));
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      exampleOpening = false;
                      alert("Couldn’t open example", ProjectStore.message(e));
                    });
              }
            },
            "reference-model")
        .start();
  }

  private int angle(File meta) {
    try {
      JSONObject j = Reconstruction.json(meta);
      int n = j.optInt("displayRotationDegrees", 0);
      return n == 90 || n == 180 || n == 270 ? n : 0;
    } catch (Exception e) {
      return 0;
    }
  }

  private static Bitmap orient(Bitmap b, int angle) {
    if (b == null || angle == 0) return b;
    Matrix m = new Matrix();
    m.postRotate(angle);
    Bitmap out = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    if (out != b) b.recycle();
    return out;
  }

  private void sourceViewer() throws Exception {
    File[] frames = ProjectStore.frames(ProjectStore.checked(this, scan.getPath()));
    if (frames.length == 0) {
      go(PROJECT);
      return;
    }
    frameIndex = Math.max(0, Math.min(frameIndex, frames.length - 1));
    File meta = frames[frameIndex],
        rgb = new File(meta.getParentFile(), meta.getName().replace(".json", ".jpg"));
    ProjectStore.FrameRecord record = ProjectStore.frameRecord(meta);
    JSONObject j = record.data, project = ProjectStore.read(scan);
    Set<String> exclusions = ProjectStore.exclusions(project);
    header("Project", () -> go(PROJECT));
    space(body, 19);
    section(
        "FRAME INSPECTOR",
        String.format(Locale.ROOT, "%03d / %03d", frameIndex + 1, frames.length));
    space(body, 8);
    title("Source frame");
    body.addView(plain("Go to frame…", () -> goToFrameDialog(frames.length)), lp(-1, -2));
    space(body, 7);
    ImageView image = new ImageView(this);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setBackgroundColor(0xff080b0b);
    image.setContentDescription("Source photo " + (frameIndex + 1) + " of " + frames.length);
    int hv =
        Math.min(
            390,
            Math.max(
                150,
                Math.round(
                    getResources().getDisplayMetrics().heightPixels
                        / getResources().getDisplayMetrics().density
                        * .40f)));
    body.addView(image, lp(-1, hv));
    THUMBS.execute(
        () -> {
          try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(rgb.getPath(), o);
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / s > 1640) s *= 2;
            o.inSampleSize = s;
            o.inJustDecodeBounds = false;
            Bitmap b = orient(BitmapFactory.decodeFile(rgb.getPath(), o), angle(meta));
            if (b != null)
              image.post(
                  () -> {
                    if (image.isAttachedToWindow()) image.setImageBitmap(b);
                  });
          } catch (Exception ignored) {
          }
        });
    space(body, 13);
    LinearLayout actions = row();
    TextView
        prev =
            call(
                "‹  Previous",
                false,
                () -> {
                  frameIndex--;
                  go(FRAMES);
                }),
        next =
            call(
                "Next  ›",
                false,
                () -> {
                  frameIndex++;
                  go(FRAMES);
                });
    prev.setEnabled(frameIndex > 0);
    prev.setAlpha(frameIndex > 0 ? 1f : .38f);
    next.setEnabled(frameIndex < frames.length - 1);
    next.setAlpha(frameIndex < frames.length - 1 ? 1f : .38f);
    expand(actions, prev);
    gap(actions, 8);
    expand(actions, next);
    body.addView(actions, lp(-1, -2));
    space(body, 20);
    section("FRAME RECORD", meta.getName().replace(".json", ""));
    space(body, 8);
    line(body);
    space(body, 12);
    String geometric =
        !record.readable
            ? "Unreadable frame metadata"
            : record.tracked
                ? (j.has("depthFile") ? "Tracked camera + depth" : "Tracked camera pose")
                : (record.unknownOrigin
                    ? "Photo only · tracking origin unknown"
                    : j.has("pose")
                        ? "Photo only · recorded tracking unusable"
                        : "Photo only · no measured pose");
    body.addView(text(geometric, 18, record.readable ? WHITE : ALERT, heavy));
    space(body, 6);
    if (record.readable) {
      if (record.tracked) {
        FrameSources sources = inventoryFor(frames, exclusions);
        FrameSources.Pass pass = sources == null ? null : sources.pass(record.session);
        desc(body, pass == null ? "Checking tracking pass…" : pass.identity());
        space(body, 4);
      }
      if (record.unknownOrigin) {
        desc(
            body,
            "Saved pose lacks a verified capture origin. Only RGB may be used; no measured scale.");
        space(body, 4);
      }
      desc(
          body,
          j.optInt("width")
              + " × "
              + j.optInt("height")
              + " source pixels"
              + (record.tracked && j.has("depthWidth")
                  ? "  ·  "
                      + j.optInt("depthWidth")
                      + " × "
                      + j.optInt("depthHeight")
                      + " depth samples"
                  : ""));
    } else
      desc(
          body,
          "The source JPEG is still saved. Its unreadable record is ignored for reconstruction;"
              + " view other frames or change this frame's selection below.");
    String id = SelectedFrames.stem(meta.getName());
    boolean included = !exclusions.contains(id);
    space(body, 19);
    line(body);
    space(body, 13);
    body.addView(
        label(
            !included
                ? "EXCLUDED FROM NEXT MODEL"
                : record.readable ? "INCLUDED IN NEXT MODEL" : "SELECTED · UNREADABLE RECORD"));
    space(body, 8);
    if (!isBusy(project)) {
      TextView toggle =
          call(
              included ? "Exclude this frame" : "Include this frame",
              false,
              () -> {
                try {
                  ProjectStore.select(scan, id, !included);
                  draw(true);
                } catch (Exception e) {
                  alert("Couldn’t change selection", ProjectStore.message(e));
                }
              });
      body.addView(toggle, lp(-1, -2));
      space(body, 8);
      desc(body, "Skip blurry or unrelated views without deleting the original photo.");
    } else desc(body, "Selection is locked while this project is processing.");
  }

  private void goToFrameDialog(int count) {
    File selectedProject = scan;
    ProjectModalScope.Token scope = beginProjectModal(selectedProject);
    LinearLayout layout = col();
    pad(layout, 22, 6, 22, 6);
    desc(layout, "Enter a frame number from 1 to " + count + ".");
    space(layout, 10);
    EditText number = new EditText(this);
    number.setSingleLine(true);
    number.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    number.setFilters(new InputFilter[] {new InputFilter.LengthFilter(12)});
    number.setHint("1–" + count);
    number.setContentDescription("Frame number");
    number.setText(Integer.toString(frameIndex + 1));
    number.setSelectAllOnFocus(true);
    layout.addView(number, lp(-1, -2));
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Go to frame")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Go", null)
            .create();
    dialog.setOnShowListener(
        x ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    v -> {
                      if (!modalCurrent(scope)) {
                        dialog.dismiss();
                        return;
                      }
                      int length = ProjectStore.frames(selectedProject).length;
                      int target = FrameNavigation.index(number.getText().toString(), length);
                      if (target < 0) {
                        number.setError("Enter a whole number from 1 to " + length + ".");
                        return;
                      }
                      dialog.dismiss();
                      frameIndex = target;
                      go(FRAMES);
                    }));
    showProjectModal(dialog, scope);
  }

  private void form() {
    header("Library", () -> go(HOME));
    space(body, 18);
    section("NEW PROJECT", "01 / SETUP");
    space(body, 10);
    title("Set up scan");
    space(body, 9);
    desc(body, "Choose a subject and how to collect your views.");
    space(body, 26);
    body.addView(mono("PROJECT NAME"));
    space(body, 9);
    nameInput = new EditText(this);
    nameInput.setSingleLine(true);
    nameInput.setSelectAllOnFocus(false);
    nameInput.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    nameInput.setFilters(new InputFilter[] {new InputFilter.LengthFilter(80)});
    nameInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    nameInput.setTypeface(normal);
    nameInput.setTextSize(17);
    nameInput.setTextColor(WHITE);
    nameInput.setHintTextColor(MUTED);
    nameInput.setHint("e.g. Studio chair");
    nameInput.setContentDescription("Project name");
    nameInput.setText(formName);
    nameInput.setSelection(formName.length());
    nameInput.setMinHeight(dp(54));
    pad(nameInput, 15, 12, 15, 12);
    nameInput.setBackground(bg(SURFACE, LINE, 5));
    nameInput.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int c, int f) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {
            formName = s.toString();
          }

          public void afterTextChanged(Editable s) {}
        });
    body.addView(nameInput, lp(-1, -2));
    space(body, 22);
    body.addView(mono("SUBJECT"));
    space(body, 9);
    LinearLayout modes = row();
    expand(
        modes,
        option(
            "Object",
            "object".equals(formMode),
            () -> {
              formMode = "object";
              draw(true);
            }));
    gap(modes, 8);
    expand(
        modes,
        option(
            "Room",
            "room".equals(formMode),
            () -> {
              formMode = "room";
              draw(true);
            }));
    body.addView(modes, lp(-1, -2));
    space(body, 10);
    desc(
        body,
        formMode.equals("object")
            ? "Walk around one still object. Keep it in the frame and move between views."
            : "Move through the space in short steps. Include textured furniture and corners, not"
                + " blank walls alone.");
    space(body, 21);
    body.addView(mono("RECONSTRUCTION QUALITY"));
    space(body, 9);
    LinearLayout q = row();
    expand(
        q,
        option(
            "Balanced",
            formQuality.equals("balanced"),
            () -> {
              formQuality = "balanced";
              draw(true);
            }));
    gap(q, 8);
    expand(
        q,
        option(
            "Detail",
            formQuality.equals("detail"),
            () -> {
              formQuality = "detail";
              draw(true);
            }));
    body.addView(q, lp(-1, -2));
    space(body, 9);
    desc(
        body,
        formQuality.equals("balanced")
            ? "Lower memory use. A good first pass."
            : "Uses more time and memory to preserve fine geometry.");
    space(body, 22);
    line(body);
    space(body, 16);
    body.addView(call("Open camera", true, () -> createAnd(true)), lp(-1, -2));
    space(body, 8);
    body.addView(call("Import photos", false, () -> createAnd(false)), lp(-1, -2));
    space(body, 11);
    desc(body, "No account. Photos and models stay in app storage until you export them.");
  }

  private View option(String s, boolean selected, Runnable run) {
    Button v = new Button(this);
    v.setAllCaps(false);
    v.setStateListAnimator(null);
    v.setText((selected ? "●   " : "○   ") + s);
    v.setSelected(selected);
    v.setMinWidth(0);
    v.setTextSize(15);
    v.setTypeface(heavy);
    v.setTextColor(selected ? ACID : WHITE);
    v.setMinimumHeight(dp(48));
    v.setMinHeight(dp(48));
    pad(v, 8, 10, 8, 10);
    v.setGravity(Gravity.CENTER);
    action(v, selected ? 0xff273224 : SURFACE, selected ? ACID : LINE, 4, run);
    return v;
  }

  private void createAnd(boolean camera) {
    try {
      String n = formName.trim();
      if (n.length() == 0)
        n =
            (formMode.equals("room") ? "Room" : "Object")
                + " scan · "
                + new SimpleDateFormat("MMM d, HH:mm", Locale.ENGLISH).format(new Date());
      scan = ProjectStore.create(this, n, formMode);
      ProjectStore.patch(scan, "quality", formQuality);
      go(PROJECT);
      if (camera) capture();
      else pick();
    } catch (Exception e) {
      alert("Couldn’t create project", ProjectStore.message(e));
    }
  }

  private void capture() {
    if (scan == null) return;
    try {
      JSONObject j = ProjectStore.read(scan);
      if (isBusy(j)) return;
      Intent i =
          new Intent(this, CaptureActivity.class)
              .putExtra(DIR, scan.getPath())
              .putExtra("mode", j.optString("mode", "object"));
      ProjectStore.beginCapture(scan);
      pendingCaptureDir = scan.getPath();
      try {
        startActivityForResult(i, CAPTURE);
      } catch (Exception failed) {
        pendingCaptureDir = null;
        ProjectStore.finishCapture(scan);
        throw failed;
      }
    } catch (Exception e) {
      alert("Couldn’t open camera", ProjectStore.message(e));
    }
  }

  private void pick() {
    if (scan == null) return;
    try {
      if (pendingPickDir != null) {
        alert("Photo selection in progress", "Finish or cancel the previous photo selection first.");
        return;
      }
      if (isBusy(ProjectStore.read(scan))) return;
      if (PhotoImport.current != null) {
        alert("Import in progress", "Finish importing in the other project first.");
        return;
      }
      Intent i =
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType("image/*")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      pendingPickDir = scan.getPath();
      try {
        startActivityForResult(i, PICK);
      } catch (Exception failed) {
        pendingPickDir = null;
        throw failed;
      }
    } catch (Exception e) {
      alert("Couldn’t open the photo picker", ProjectStore.message(e));
    }
  }

  private boolean isBusy(JSONObject j) {
    String s = j.optString("status");
    return s.equals("queued")
        || s.equals("rendering")
        || scan != null && (scan.equals(PhotoImport.current) || scan.equals(ReconstructionService.current));
  }

  @Override
  protected void onActivityResult(int request, int result, Intent i) {
    super.onActivityResult(request, result, i);
    if (request == RESCUE_PLY) {
      String path = pendingDamagedPly;
      pendingDamagedPly = null;
      if (path != null && result == RESULT_OK && i != null && i.getData() != null)
        saveDamagedPly(path, i.getData());
      return;
    }
    if (request == CAPTURE) {
      String path = pendingCaptureDir;
      pendingCaptureDir = null;
      if (path == null && i != null) path = i.getStringExtra(DIR);
      if (path != null)
        try {
          File captured = ProjectStore.checked(this, path);
          ProjectStore.finishCapture(captured);
          if (!captured.equals(scan) || page != PROJECT) dismissProjectModal();
          scan = captured;
          page = PROJECT;
        } catch (Exception e) {
          alert("Couldn’t update capture record", ProjectStore.message(e));
        }
      draw(false);
      return;
    }
    if (request == PICK) {
      String path = pendingPickDir;
      pendingPickDir = null;
      try {
        File target = PhotoPickTarget.resolve(path, result == RESULT_OK && i != null,
            original -> ProjectStore.checked(this, original));
        if (target != null) {
          LinkedHashSet<Uri> read = new LinkedHashSet<>();
          ClipData clip = i.getClipData();
          if (clip != null)
            for (int n = 0; n < clip.getItemCount(); n++) {
              Uri u = clip.getItemAt(n).getUri();
              if (u != null) read.add(u);
            }
          if (i.getData() != null) read.add(i.getData());
          if (!read.isEmpty()) {
            JSONObject j = recover(target);
            if (ProjectStore.activePublication(target, j) || j.has("captureBaseline")
                || j.optBoolean("reference") || PhotoImport.current != null)
              throw new IOException("The original project is busy or unavailable. Select photos again after the operation finishes.");
            if (!PhotoImport.start(getApplicationContext(), target, new ArrayList<>(read)))
              throw new IOException("Another project is importing photos. Select them again later.");
            // Return to the destination the user originally chose rather than silently importing
            // into a project opened by a notification while the system picker was outstanding.
            if (!target.equals(scan) || page != PROJECT) dismissProjectModal();
            scan = target;
            page = PROJECT;
          }
        }
      } catch (Exception e) {
        alert("Couldn’t import selected photos", ProjectStore.message(e));
      }
      draw(false);
    }
  }

  private void detail() throws Exception {
    scan = ProjectStore.checked(this, scan.getPath());
    JSONObject j = recover(scan);
    String mode = j.optString("mode").equals("room") ? "Room" : "Object",
        status = j.optString("status", "draft");
    boolean busy = isBusy(j),
        importing = scan.equals(PhotoImport.current),
        model = ProjectStore.hasStoredModel(scan, j);
    JSONObject metadata = model ? ProjectStore.modelMetadata(scan) : null;
    boolean metadataRecorded = metadataRecorded(metadata);
    header("Library", () -> go(HOME));
    space(body, 15);
    section(
        mode.toUpperCase(Locale.ROOT) + " STUDY",
        stamp(j.optLong("created")).toUpperCase(Locale.ENGLISH));
    space(body, 11);
    title(j.optString("name", "Untitled scan"));
    space(body, 13);
    LinearLayout identity = row();
    View dot = new View(this);
    dot.setBackground(bg(status.equals("error") ? ALERT : ACID, 0, 9));
    identity.addView(dot, lp(7, 7));
    gap(identity, 7);
    identity.addView(text(importing ? "Importing" : state(scan, j, metadata), 14, WHITE, heavy));
    gap(identity, 12);
    identity.addView(text("Stored on this device", 13, MUTED, normal));
    body.addView(identity, lp(-1, -2));
    space(body, 22);
    String importFeedback = j.optString("importFeedback", "");
    if (!busy && !importFeedback.isEmpty()) {
      section("LAST IMPORT", "");
      space(body, 7);
      desc(body, importFeedback);
      space(body, 15);
    }
    File[] frames = ProjectStore.frames(scan);
    File[] selected = SelectedFrames.active(frames, ProjectStore.exclusions(j));
    section(
        "SOURCE FRAMES",
        selected.length == frames.length
            ? String.format(Locale.ROOT, "%03d", frames.length)
            : selected.length + " / " + frames.length + " IN USE");
    space(body, 10);
    if (frames.length > 0) {
      LinearLayout film = row();
      int count = Math.min(5, frames.length);
      for (int a = 0; a < count; a++) {
        int index = count == 1 ? 0 : Math.round((frames.length - 1) * (float) a / (count - 1));
        if (a > 0) gap(film, 5);
        View image = thumb(frames[index], j.optString("mode"));
        image.setFocusable(true);
        image.setContentDescription("Review frame " + (index + 1) + " of " + frames.length);
        image.setOnClickListener(
            v -> {
              frameIndex = index;
              go(FRAMES);
            });
        film.addView(image, new LinearLayout.LayoutParams(0, dp(65), 1));
      }
      body.addView(film, lp(-1, -2));
      body.addView(
          plain(
              "Review source frames  ›",
              () -> {
                frameIndex = 0;
                go(FRAMES);
              }),
          lp(-1, -2));
    } else {
      LinearLayout frame = col();
      pad(frame, 14, 18, 14, 18);
      frame.setBackground(bg(SURFACE, LINE, 4));
      frame.addView(text("No frames yet", 18, WHITE, heavy));
      space(frame, 5);
      desc(frame, "Use the camera or import overlapping photos of the same subject.");
      body.addView(frame, lp(-1, -2));
    }
    space(body, 15);
    if (!busy && selected.length > 0) {
      FrameSources sources = inventoryFor(frames, ProjectStore.exclusions(j));
      if (sources == null) desc(body, "Checking source frame records…");
      else sourceSummary(sources);
      space(body, 12);
    }
    if (busy) {
      statusPanel(
          importing ? "IMPORTING PHOTOS" : "RECONSTRUCTING",
          importing ? PhotoImport.progress : j.optString("stage", "Preparing"),
          j.optInt("percent"),
          importing,
          false);
      liveCanCancel = importing || "active".equals(j.optString("jobPhase", "active"));
      if (liveCanCancel) {
        space(body, 10);
        body.addView(
            call(
                importing ? "Stop import" : "Cancel reconstruction",
                false,
                () -> cancelJob(importing)),
            lp(-1, -2));
      }
      space(body, 10);
      desc(
          body,
          importing
              ? "Keep PhotoRender open while copying. Completed photos are kept if you stop."
              : "You can leave PhotoRender while reconstruction runs. Source frames are kept if you"
                  + " cancel.");
    } else {
      String stage = j.optString("stage", "");
      if (status.equals("error")) {
        statusPanel(
            "RECONSTRUCTION STOPPED",
            stage.isEmpty() ? "No model was produced." : stage,
            -1,
            false,
            true);
        space(body, 12);
      } else if (stage.length() > 0 && !status.equals("complete")) {
        desc(body, stage);
        space(body, 12);
      }
      JSONArray modelNotes = null;
      if (model) {
        try {
          if (metadata == null) throw new IOException("Result metadata unavailable");
          JSONObject r = metadata;
          boolean countsRecorded = StoredModel.recordedCounts(r.opt("vertices"), r.opt("faces"));
          String unit = ModelFacts.scale(countsRecorded ? r.opt("metric") : null);
          Integer vertices = ModelFacts.count(r.opt("vertices")),
              faces = ModelFacts.count(r.opt("faces"));
          section("MODEL", unit.toUpperCase(Locale.ENGLISH));
          space(body, 7);
          if (countsRecorded) {
            String count =
                java.text.NumberFormat.getIntegerInstance(Locale.ENGLISH).format(vertices)
                    + " points";
            String faceCount =
                java.text.NumberFormat.getIntegerInstance(Locale.ENGLISH).format(faces) + " faces";
            body.addView(text(count + "  ·  " + faceCount, 18, WHITE, heavy));
          } else {
            body.addView(text("Geometry counts not recorded", 18, WHITE, heavy));
            space(body, 5);
            desc(body, "Open the stored model to inspect its actual geometry counts.");
          }
          space(body, 6);
          String method = r.optString("method", "");
          if (!method.isEmpty()) desc(body, method);
          String usage = resultUsage(r);
          if (!usage.isEmpty()) {
            space(body, 6);
            desc(body, usage);
          }
          modelNotes = r.optJSONArray("warnings");
        } catch (Exception ignored) {
          section("MODEL", "UNKNOWN SCALE");
          space(body, 7);
          body.addView(text("Geometry counts not recorded", 18, WHITE, heavy));
          space(body, 5);
          desc(body, "Open the stored model to inspect its actual geometry counts.");
        }
        if (!metadataRecorded) {
          space(body, 6);
          desc(body, "Stored geometry. Reconstruction details or scale are unverified.");
        }
        space(body, 12);
        body.addView(
            call(
                status.equals("complete")
                    ? (metadataRecorded ? "Open 3D model" : "Open stored model")
                    : "Open previous model",
                true,
                this::viewer),
            lp(-1, -2));
        space(body, 10);
      } else if (status.equals("complete")) {
        desc(body, "The saved model file is missing or unavailable. Your source frames are kept.");
        space(body, 12);
      }
      if (modelNotes != null && modelNotes.length() > 0) showModelNotes(modelNotes);
      FrameSources sources =
          selected.length > 0
              ? inventoryFor(frames, ProjectStore.exclusions(j))
              : new FrameSources();
      if (sources != null && sources.total > 0 && sources.trackedCount() == 0) {
        desc(
            body,
            "Experimental photo-only reconstruction. Aim for 12–30 distinct, sharp, overlapping"
                + " views; no absolute scale.");
        space(body, 8);
      }
      if (sources != null && sources.possible()) {
        body.addView(
            call(
                (model ? "Reconstruct again" : "Reconstruct") + "   →",
                !model,
                this::prepareRender),
            lp(-1, -2));
        space(body, 8);
      } else if (frames.length > 0 && sources != null) {
        desc(
            body,
            "Include or add enough overlapping views: at least two from one tracked pass, or three"
                + " photographs.");
        space(body, 12);
      }
      if (frames.length == 0) {
        body.addView(call("Open camera", true, this::capture), lp(-1, -2));
        space(body, 8);
        body.addView(call("Import photos", false, this::pick), lp(-1, -2));
      } else {
        LinearLayout source = row();
        expand(source, call("Add views", false, this::capture));
        gap(source, 8);
        expand(source, call("Import photos", false, this::pick));
        body.addView(source, lp(-1, -2));
      }
      space(body, 16);
      line(body);
      LinearLayout settings = row();
      TextView quality =
          plain(
              "Quality: " + (j.optString("quality").equals("detail") ? "Detail" : "Balanced"),
              this::qualityDialog);
      settings.addView(quality);
      expand(settings, new View(this));
      settings.addView(plain("Manage", this::manage));
      body.addView(settings, lp(-1, -2));
    }
    space(body, 15);
    line(body);
    body.addView(plain("Read the capture field guide", this::openGuide), lp(-1, -2));
  }

  private FrameSources inventoryFor(File[] files, Set<String> excluded) {
    if (files.length == 0) return new FrameSources();
    StringBuilder key = new StringBuilder(scan.getPath());
    for (File f : files)
      key.append('/')
          .append(f.getName())
          .append(':')
          .append(f.length())
          .append(':')
          .append(f.lastModified());
    for (String id : new TreeSet<>(excluded)) key.append("/excluded:").append(id);
    String k = key.toString();
    if (k.equals(inventoryKey)) return inventory;
    if (!k.equals(pendingInventoryKey)) {
      pendingInventoryKey = k;
      File d = scan;
      INVENTORY.execute(
          () -> {
            FrameSources result = ProjectStore.inventory(files, excluded);
            runOnUiThread(
                () -> {
                  if (!k.equals(pendingInventoryKey) || isDestroyed() || isFinishing()) return;
                  inventoryKey = k;
                  inventory = result;
                  pendingInventoryKey = "";
                  if (resumed && (page == PROJECT || page == FRAMES) && d.equals(scan)) draw(true);
                });
          });
    }
    return null;
  }

  private void sourceSummary(FrameSources sources) {
    if (sources.trackedCount() > 0) {
      String pass =
          sources.passes.size() == 1 ? "tracked pass" : sources.passes.size() + " tracked passes";
      desc(
          body,
          sources.trackedCount()
              + (sources.trackedCount() == 1 ? " tracked view · " : " tracked views · ")
              + pass
              + " · "
              + sources.untracked
              + (sources.untracked == 1 ? " photo-only view" : " photo-only views"));
    } else if (sources.total > 0)
      desc(body, sources.total + (sources.total == 1 ? " photo-only view" : " photo-only views") + " · relative scale");
    if (sources.unknownOrigin > 0) {
      desc(
          body,
          sources.unknownOrigin
              + " saved pose record"
              + (sources.unknownOrigin == 1 ? " lacks" : "s lack")
              + " a verified capture origin; treated as RGB photos, without saved poses or"
              + " depth.");
    }
    if (sources.unreadable > 0)
      desc(
          body,
          sources.unreadable
              + " unreadable frame record"
              + (sources.unreadable == 1 ? "" : "s")
              + "; ignored.");
    if (sources.mixed()) {
      space(body, 6);
      desc(
          body,
          "Choose a tracked capture pass or try all selected photos. Tracking origins are not"
              + " combined.");
    }
  }

  private String resultUsage(JSONObject r) {
    ArrayList<String> counts = new ArrayList<>();
    String[] keys = {
      "sourceFrames", "selectedFrames", "testedFrames", "registeredFrames", "frames"
    };
    String[] labels = {"supplied", "selected for this pass", "tested", "registered", "fused"};
    for (int i = 0; i < keys.length; i++)
      if (r.has(keys[i])) counts.add(r.optInt(keys[i]) + " " + labels[i]);
    return counts.isEmpty() ? "" : "Views: " + String.join("  ·  ", counts);
  }

  private void showModelNotes(JSONArray notes) {
    ArrayList<String> all = new ArrayList<>();
    for (int i = 0; i < notes.length(); i++) {
      String warning = notes.optString(i, "");
      if (!warning.trim().isEmpty()) all.add(warning);
    }
    if (all.isEmpty()) return;
    space(body, 4);
    body.addView(label("MODEL NOTES  /  " + all.size()));
    space(body, 7);
    if (all.size() <= 3) {
      for (String note : all) {
        desc(body, "•  " + note);
        space(body, 5);
      }
    } else {
      desc(body, "This reconstruction has " + all.size() + " notes about limits or skipped views.");
      body.addView(
          plain(
              "Review all " + all.size() + " model notes  ›",
              () -> {
                ProjectModalScope.Token scope = beginProjectModal(scan);
                showProjectModal(new AlertDialog.Builder(this)
                      .setTitle("Reconstruction notes")
                      .setMessage("•  " + String.join("\n\n•  ", all))
                      .setPositiveButton("Close", null)
                      .create(), scope);
              }),
          lp(-1, -2));
    }
    space(body, 8);
  }

  private TextView liveStage;
  private ProgressBar liveBar;
  private String liveKind = "";
  private boolean liveCanCancel;

  private void statusPanel(
      String title, String stage, int percent, boolean importing, boolean error) {
    LinearLayout panel = col();
    panel.setBackground(bg(SURFACE, error ? ALERT : LINE, 4));
    pad(panel, 14, 14, 14, 14);
    TextView cap = mono(title);
    cap.setTextColor(error ? ALERT : ACID);
    panel.addView(cap);
    space(panel, 9);
    TextView stageView = text(stage, 16, WHITE, normal);
    panel.addView(stageView);
    if (!error) {
      space(panel, 13);
      ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
      bar.setProgressTintList(ColorStateList.valueOf(ACID));
      bar.setIndeterminateTintList(ColorStateList.valueOf(ACID));
      bar.setMax(100);
      bar.setIndeterminate(importing || percent <= 0);
      bar.setProgress(percent);
      panel.addView(bar, lp(-1, 6));
      liveKind = importing ? "import" : "render";
      liveStage = stageView;
      liveBar = bar;
    }
    body.addView(panel, lp(-1, -2));
  }

  private boolean refreshLive() {
    if (page != PROJECT || scan == null || liveKind.isEmpty()) return false;
    try {
      JSONObject j = ProjectStore.read(scan);
      boolean imp = scan.equals(PhotoImport.current);
      String s = j.optString("status");
      if (liveKind.equals("import") && imp) {
        liveStage.setText(PhotoImport.progress);
        return true;
      }
      if (liveKind.equals("render") && (s.equals("rendering") || s.equals("queued"))) {
        boolean canCancel = "active".equals(j.optString("jobPhase", "active"));
        if (canCancel != liveCanCancel) return false;
        int p = j.optInt("percent");
        liveStage.setText(j.optString("stage", "Preparing") + "  ·  " + p + "%");
        liveBar.setIndeterminate(p == 0);
        liveBar.setProgress(p);
        return true;
      }
    } catch (Exception ignored) {
    }
    return false;
  }

  private void qualityDialog() {
    try {
      File target = ProjectStore.checked(this, scan.getPath());
      JSONObject j = ProjectStore.read(target);
      ProjectModalScope.Token scope = beginProjectModal(target);
      AlertDialog dialog = new AlertDialog.Builder(this)
          .setTitle("Reconstruction quality")
          .setSingleChoiceItems(
              new String[] {"Balanced · lower memory use", "Detail · higher memory use"},
              "detail".equals(j.optString("quality")) ? 1 : 0,
              (dlg, k) -> {
                if (!modalCurrent(scope)) { dlg.dismiss(); return; }
                try {
                  File original = ProjectStore.checked(this, target.getPath());
                  if (isBusy(ProjectStore.read(original))) throw new IOException("Wait for the current project operation to finish.");
                  ProjectStore.patch(original, "quality", k == 1 ? "detail" : "balanced");
                  dlg.dismiss();
                  draw(true);
                } catch (Exception e) {
                  alert("Couldn’t save quality", ProjectStore.message(e));
                }
              })
          .setNegativeButton("Cancel", null)
          .create();
      showProjectModal(dialog, scope);
    } catch (Exception e) {
      alert("Couldn’t open settings", ProjectStore.message(e));
    }
  }

  private void prepareRender() {
    if (scan == null) return;
    try {
      JSONObject j = ProjectStore.read(scan);
      if (isBusy(j)) return;
      if (ReconstructionService.current != null) {
        alert("One reconstruction at a time", "Finish or cancel the current reconstruction first.");
        return;
      }
      FrameSources sources = inventoryFor(ProjectStore.frames(scan), ProjectStore.exclusions(j));
      if (sources == null) {
        alert("Checking source views", "Wait a moment while the frame records are checked.");
        return;
      }
      if (!sources.possible()) {
        alert("More views needed", "Include more overlapping frames before reconstruction.");
        return;
      }
      if (sources.mixed()) chooseSource(sources);
      else if (sources.allowed(FrameSources.AUTO)) confirmSource(FrameSources.AUTO);
      else alert("More views needed", "Include overlapping photographs.");
    } catch (Exception e) {
      alert("Couldn’t start reconstruction", ProjectStore.message(e));
    }
  }

  private void chooseSource(FrameSources sources) {
    File project = scan;
    ProjectModalScope.Token scope = beginProjectModal(project);
    List<FrameSources.Choice> choices = sources.choices();
    ScrollView list = new ScrollView(this);
    LinearLayout content = col();
    pad(content, 22, 10, 22, 18);
    list.addView(content);
    desc(
        content,
        "These views come from different sources or tracking passes. Choose how to reconstruct"
            + " them; saved poses from different passes are never combined.");
    space(content, 12);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Reconstruction source")
            .setView(list)
            .setNegativeButton("Cancel", null)
            .create();
    for (FrameSources.Choice choice : choices) {
      boolean photo = FrameSources.PHOTOS.equals(choice.source);
      String title = photo ? "Try all selected photos" : "Use tracked pass " + choice.passNumber;
      LinearLayout option = col();
      pad(option, 13, 14, 13, 14);
      action(
          option,
          SURFACE,
          LINE,
          4,
          () -> {
            boolean current = modalCurrent(scope);
            dialog.dismiss();
            if (current) confirmSource(choice.source);
          });
      option.setContentDescription(
          title
              + ", "
              + choice.count
              + " views, "
              + (photo
                  ? "relative scale, experimental"
                  : "estimated metric scale, starts frame " + choice.firstFrame));
      option.addView(text(title, 18, WHITE, heavy));
      space(option, 5);
      if (!photo) {
        option.addView(mono("STARTS FRAME " + choice.firstFrame));
        space(option, 4);
      }
      desc(
          option,
          choice.count
              + " views · "
              + (photo ? "relative scale · experimental" : "estimated metric scale"));
      space(option, 5);
      desc(
          option,
          photo
              ? "Match images as photographs and ignore recorded poses and depth. May fail when"
                  + " overlap or texture is weak."
              : "Use only this session’s poses and depth where available; "
                  + (sources.total - choice.count)
                  + " other selected views stay saved and are not used in this pass.");
      content.addView(option, lp(-1, -2));
      space(content, 8);
    }
    showProjectModal(dialog, scope);
  }

  private void confirmSource(String source) {
    pendingSource = source;
    pendingRenderDir = scan.getPath();
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        && !getPreferences(0).getBoolean("asked_notifications", false)) {
      prompting = true;
      getPreferences(0).edit().putBoolean("asked_notifications", true).apply();
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
      return;
    }
    startJob();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
    super.onRequestPermissionsResult(code, perms, results);
    if (code == NOTIFY && prompting) {
      prompting = false;
      startJob();
    }
  }

  private void startJob() {
    String source = pendingSource, path = pendingRenderDir;
    pendingSource = null;
    pendingRenderDir = null;
    if (scan == null || source == null || !scan.getPath().equals(path)) return;
    try {
      JSONObject j = ProjectStore.read(scan);
      if (isBusy(j)) return;
      if (ReconstructionService.current != null) {
        alert("One reconstruction at a time", "Finish or cancel the current reconstruction first.");
        return;
      }
      File[] full = ProjectStore.frames(scan);
      Set<String> excluded = ProjectStore.exclusions(j);
      // Permission UI can recreate the Activity. Re-read the specific project before queuing.
      FrameSources sources = inventoryFor(full, excluded);
      if (sources == null) sources = ProjectStore.inventory(full, excluded);
      if (!sources.allowed(source)) {
        alert("Source selection changed", "Choose the reconstruction source again.");
        draw(true);
        return;
      }
      if (JobAdmission.hasActive(
          ProjectStore.list(this),
          d -> recover(d).optString("status"),
          (d, broken) ->
              android.util.Log.w(
                  "PhotoRender", "Ignoring unreadable unrelated project record", broken))) {
        alert("One reconstruction at a time", "Finish or cancel the current reconstruction first.");
        return;
      }
      ProjectStore.patch(
          scan,
          "status",
          "queued",
          "reconstructionSource",
          source,
          "jobToken",
          UUID.randomUUID().toString(),
          "jobPhase",
          "active",
          "queuedAt",
          System.currentTimeMillis(),
          "process",
          ProjectStore.PROCESS,
          "percent",
          0,
          "importFeedback",
          null,
          "stage",
          "Preparing source frames");
      try {
        startForegroundService(
            new Intent(this, ReconstructionService.class)
                .setAction(ReconstructionService.RUN)
                .putExtra(DIR, scan.getPath()));
      } catch (Exception e) {
        ProjectStore.patch(scan, "status", "error", "stage", ProjectStore.message(e));
        throw e;
      }
      draw(true);
      if (Build.VERSION.SDK_INT >= 33
          && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
              != PackageManager.PERMISSION_GRANTED)
        Toast.makeText(
                this,
                "Notifications are off. Progress is available in this project.",
                Toast.LENGTH_LONG)
            .show();
    } catch (Exception e) {
      alert("Couldn’t start reconstruction", ProjectStore.message(e));
    }
  }

  private void cancelJob(boolean imp) {
    final File target = scan;
    final String token;
    try {
      token = ProjectStore.read(target).optString("jobToken", "");
    } catch (Exception e) {
      alert("Couldn’t stop reconstruction", ProjectStore.message(e));
      return;
    }
    ProjectModalScope.Token scope = beginProjectModal(target);
    AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle(imp ? "Stop importing photos?" : "Cancel reconstruction?")
        .setMessage(
            imp
                ? "Photos already copied will stay in this project."
                : "All source frames and any earlier model will be kept.")
        .setNegativeButton("Keep going", null)
        .setPositiveButton(
            imp ? "Stop import" : "Cancel reconstruction",
            (d, k) -> {
              if (!modalCurrent(scope)) return;
              if (imp) {
                if (target.equals(PhotoImport.current)) PhotoImport.stop = true;
              } else
                try {
                  startService(
                      new Intent(this, ReconstructionService.class)
                          .setAction(ReconstructionService.CANCEL)
                          .putExtra(DIR, target.getPath())
                          .putExtra("jobToken", token));
                } catch (Exception e) {
                  alert("Couldn’t stop reconstruction", ProjectStore.message(e));
                }
            })
        .create();
    showProjectModal(dialog, scope);
  }

  private void viewer() {
    if (scan != null)
      try {
        JSONObject j = recover(scan);
        if (isBusy(j) || !ProjectStore.hasStoredModel(scan, j))
          throw new IOException("No settled stored model is available. Reopen this project after the operation finishes.");
        startActivity(new Intent(this, ViewerActivity.class).putExtra(DIR, scan.getPath()));
      } catch (Exception e) {
        alert("Couldn’t open model", ProjectStore.message(e));
      }
  }

  private void manage() {
    File target = scan;
    ProjectModalScope.Token scope = beginProjectModal(target);
    AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle("Manage project")
        .setItems(
            new String[] {"Rename", "Delete project"},
            (d, k) -> {
              if (!modalCurrent(scope)) return;
              if (k == 0) rename(target);
              else delete(target);
            })
        .setNegativeButton("Close", null)
        .create();
    showProjectModal(dialog, scope);
  }

  private void rename(File target) {
    try {
      File original = ProjectStore.checked(this, target.getPath());
      JSONObject j = ProjectStore.read(original);
      ProjectModalScope.Token scope = beginProjectModal(original);
      EditText field = new EditText(this);
      field.setSingleLine(true);
      field.setText(j.optString("name"));
      field.setSelectAllOnFocus(true);
      field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(80)});
      FrameLayout wrap = new FrameLayout(this);
      pad(wrap, 22, 10, 22, 0);
      wrap.addView(field);
      AlertDialog dialog =
          new AlertDialog.Builder(this)
              .setTitle("Rename project")
              .setView(wrap)
              .setNegativeButton("Cancel", null)
              .setPositiveButton("Save", null)
              .create();
      dialog.setOnShowListener(
          x ->
              dialog
                  .getButton(-1)
                  .setOnClickListener(
                      v -> {
                        if (!modalCurrent(scope)) { dialog.dismiss(); return; }
                        String n = field.getText().toString().trim();
                        if (n.isEmpty()) {
                          field.setError("Enter a name");
                          return;
                        }
                        try {
                          File checked = ProjectStore.checked(this, original.getPath());
                          if (isBusy(ProjectStore.read(checked))) throw new IOException("Wait for the current project operation to finish.");
                          ProjectStore.patch(checked, "name", n);
                          dialog.dismiss();
                          draw(true);
                        } catch (Exception e) {
                          alert("Couldn’t rename project", ProjectStore.message(e));
                        }
                      }));
      showProjectModal(dialog, scope);
    } catch (Exception e) {
      alert("Couldn’t rename project", ProjectStore.message(e));
    }
  }

  private void delete(File target) {
    try {
      File d = ProjectStore.checked(this, target.getPath());
      JSONObject j = ProjectStore.read(d);
      ProjectModalScope.Token scope = beginProjectModal(d);
      AlertDialog dialog = new AlertDialog.Builder(this)
          .setTitle("Delete “" + j.optString("name") + "”?")
          .setMessage(
              "This permanently removes its local frames and models. Files you imported from or"
                  + " exported to other apps are not affected.")
          .setNegativeButton("Keep project", null)
          .setPositiveButton(
              "Delete",
              (dlg, k) -> {
                if (!modalCurrent(scope)) return;
                try {
                  File original = ProjectStore.checked(this, d.getPath());
                  JSONObject current = ProjectStore.read(original);
                  if (isBusy(current) || current.has("captureBaseline"))
                    throw new IOException("Wait for the current project operation to finish.");
                  ProjectStore.erase(original);
                  scan = null;
                  go(HOME);
                } catch (Exception e) {
                  alert("Couldn’t delete project", ProjectStore.message(e));
                }
              })
          .create();
      showProjectModal(dialog, scope);
    } catch (Exception e) {
      alert("Couldn’t delete project", ProjectStore.message(e));
    }
  }

  private void openGuide() {
    guideReturn = page;
    go(GUIDE);
  }

  private void guide() {
    header(guideReturn == PROJECT ? "Project" : "Library", () -> go(guideReturn));
    space(body, 16);
    section("FIELD NOTES", "CAPTURE / 01");
    space(body, 10);
    title("Capture field guide");
    space(body, 12);
    desc(body, "Good geometry starts with the views you bring back.");
    space(body, 21);
    guideStep(
        "01",
        "Choose a still subject",
        "Pick a matte, textured object in steady light. Glass, mirrors, moving people and blank"
            + " walls are difficult to reconstruct.");
    guideStep(
        "02",
        "Move, don’t just rotate",
        "Walk around an object or step sideways through a room. Aim for 12–30 sharp photos with"
            + " about 70–80% overlap. Keep the same lens and zoom.");
    guideStep(
        "03",
        "Capture depth when available",
        "When tracking and depth are available, follow the camera’s tracking indicator. If not,"
            + " PhotoRender can try to match the photos; a photo-only model has no reliable"
            + " real-world scale.");
    guideStep(
        "04",
        "Reconstruct and inspect",
        "Start with Balanced. Local reconstruction can take time and may stop if it cannot verify"
            + " enough geometry. Inspect the result in 3D before exporting.");
    guideStep(
        "05",
        "Keep your source files",
        "Scans are private to the app. Imported views are working copies, up to 2,304 px on the"
            + " long side. Export important models before uninstalling or clearing app data.");
    guideStep(
        "06",
        "Inspect your reconstruction",
        "Try the surface, points and wire views. An open boundary means the surface was not"
            + " sufficiently observed. Export PLY or GLB for use in Blender. Estimated scale"
            + " is not a precision measurement.");
    line(body);
    space(body, 19);
    section("ABOUT PHOTORENDER", "OFFLINE / 0.1.0");
    space(body, 9);
    desc(body, "Free and local. No account, ads, analytics or app network access.");
    space(body, 9);
    desc(
        body,
        "Powered by ARCore (optional), OpenCV, LiteRT and Intel ISL MiDaS Mobile (MIT)."
            + " Source code and synthetic example content are MIT licensed.");
    space(body, 13);
    body.addView(
        plain(
            "Open documentation and source ↗",
            () -> {
              try {
                startActivity(
                    new Intent(
                        Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/samilososami/PhotoRender")));
              } catch (Exception e) {
                alert("No browser available", "github.com/samilososami/PhotoRender");
              }
            }),
        lp(-1, -2));
    space(body, 15);
    body.addView(
        call(
            "Back to " + (guideReturn == PROJECT ? "project" : "library"),
            false,
            () -> go(guideReturn)),
        lp(-1, -2));
  }

  private void guideStep(String id, String name, String description) {
    line(body);
    space(body, 15);
    LinearLayout r = row();
    TextView number = label(id + " /");
    r.addView(number);
    gap(r, 11);
    expand(r, text(name, 19, WHITE, heavy));
    body.addView(r, lp(-1, -2));
    space(body, 7);
    desc(body, description);
    space(body, 18);
  }

  private void alert(String title, String message) {
    if (!isFinishing() && !isDestroyed())
      new AlertDialog.Builder(this)
          .setTitle(title)
          .setMessage(message)
          .setPositiveButton("OK", null)
          .show();
  }
}
