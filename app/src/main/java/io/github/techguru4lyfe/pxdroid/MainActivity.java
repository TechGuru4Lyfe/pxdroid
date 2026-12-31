package io.github.techguru4lyfe.pxdroid;


import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import java.io.File;
import java.util.HashSet;
import java.util.Set;

public final class MainActivity extends Activity implements Link.Listener {
    private static final int BG = 0xff101418, CARD = 0xff1b2228, INK = 0xffeef1f4, DIM = 0xffa3adb6, ACCENT = 0xff9fd0b4;

    private FrameLayout root;
    private Engine engine;
    private ScreenView screen;
    private boolean resumed, busy;
    private final Set<String> asked = new HashSet<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> { pad(in); return in; });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        showList();
    }

    @SuppressWarnings("deprecation") private void pad(WindowInsets in) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            root.setPadding(i.left, i.top, i.right, i.bottom);
        } else root.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @SuppressWarnings("deprecation") @Override public void onBackPressed() { back(); }

    private void back() {
        if (engine != null) tap(Engine.KEY_BACK);
        else if (!busy) finish();
    }

    private TextView text(CharSequence s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private RippleDrawable card(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff), g, g);
    }

    private File imageDir(Model m) { return new File(getFilesDir(), m.image.dir); }

    /* ---- list of phones ---- */
    private void showList() {
        busy = false;
        bars(true);
        root.setBackgroundColor(BG);
        root.removeAllViews();
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(28), dp(20), dp(24));
        l.addView(text(getString(R.string.app_name), 28, INK));
        TextView intro = text(getString(R.string.intro), 15, DIM);
        intro.setPadding(0, dp(8), 0, dp(20));
        l.addView(intro);
        for (Model m : Model.values()) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(18), dp(14), dp(18), dp(14));
            c.addView(text(m.title, 18, INK));
            c.addView(text(getString(R.string.sub, m.year, m.chip, m.android), 14, DIM));
            String st = Installer.ready(imageDir(m)) ? getString(R.string.ready) : getString(R.string.needs_download, m.image.size >> 20);
            TextView s = text(st, 14, ACCENT);
            s.setPadding(0, dp(4), 0, 0);
            c.addView(s);
            c.setBackground(card(CARD, 16));
            c.setOnClickListener(v -> open(m));
            c.setOnLongClickListener(v -> { wipe(m); return true; });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.bottomMargin = dp(10);
            l.addView(c, p);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        root.addView(sv);
    }

    private void wipe(Model m) {
        File d = Engine.dataOf(this, m);
        if (!d.exists()) return;
        new AlertDialog.Builder(this).setMessage(getString(R.string.wipe_ask, m.title)).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wipe, (x, y) -> { File[] f = d.listFiles(); if (f != null) for (File k : f) k.delete(); d.delete(); }).show();
    }

    private void open(Model m) {
        if (busy) return;
        if (Installer.ready(imageDir(m))) { boot(m); return; }
        if (getFilesDir().getUsableSpace() < Installer.NEEDED) {
            new AlertDialog.Builder(this).setMessage(getString(R.string.no_space, Installer.NEEDED >> 30)).setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(m.title).setMessage(getString(R.string.download_ask, m.image.size >> 20))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.download, (d, i) -> download(m)).show();
    }

    private TextView waiting(Model m, ProgressBar bar) {
        root.removeAllViews();
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(32), 0, dp(32), 0);
        l.addView(text(m.title, 26, INK));
        TextView s = text("", 15, DIM);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(10), 0, dp(18));
        l.addView(s);
        l.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));
        root.addView(l);
        return s;
    }

    private void download(Model m) {
        busy = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        TextView s = waiting(m, bar);
        int[] names = {R.string.downloading, R.string.checking, R.string.unpacking};
        new Thread(() -> {
            try {
                int[] last = {-1};
                Installer.install(m.image, imageDir(m), (stage, p) -> {
                    if (last[0] == stage * 1000 + p) return;
                    last[0] = stage * 1000 + p;
                    runOnUiThread(() -> { bar.setProgress(p); s.setText(getString(names[stage], p)); });
                });
                runOnUiThread(() -> { if (!isDestroyed()) boot(m); });
            } catch (Exception e) { runOnUiThread(() -> fail(String.valueOf(e.getMessage()))); }
        }, "install").start();
    }

    private void fail(String why) {
        if (isDestroyed()) return;
        close();
        new AlertDialog.Builder(this).setTitle(R.string.failed).setMessage(why).setPositiveButton(android.R.string.ok, null).show();
    }

    /* ---- running phone ---- */
    private void boot(Model m) {
        busy = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        waiting(m, bar).setText(R.string.starting);
        asked.clear();
        Engine e = new Engine(this, m, this);
        engine = e;
        new Thread(() -> {
            try {
                e.start(this);
                runOnUiThread(() -> { if (engine == e) show(e); });
            } catch (Exception x) { runOnUiThread(() -> { if (engine == e) fail(String.valueOf(x.getMessage())); }); }
        }, "boot").start();
    }

    private void show(Engine e) {
        View wait = root.getChildAt(0);
        screen = new ScreenView(this, e);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        FrameLayout place = new FrameLayout(this);
        place.addView(screen, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        l.addView(place, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER);
        keys.addView(hold(R.string.k_power, Engine.KEY_POWER), cell());
        keys.addView(hold(R.string.k_down, Engine.KEY_VOLUME_DOWN), cell());
        keys.addView(hold(R.string.k_up, Engine.KEY_VOLUME_UP), cell());
        TextView more = button(R.string.k_more);
        more.setOnClickListener(v -> more());
        keys.addView(more, cell());
        l.addView(keys, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        root.addView(l, 0);
        screen.onFirstFrame = () -> { root.removeView(wait); root.setBackgroundColor(Color.BLACK); bars(false); };
        screen.onDead = () -> fail(e.log());
        l.setAlpha(1);
        wait.setBackgroundColor(BG);
        screen.setRunning(resumed);
        e.pause(!resumed);
    }

    private void more() {
        String[] items = {getString(R.string.m_call), getString(R.string.m_sms), getString(R.string.m_close)};
        new AlertDialog.Builder(this).setItems(items, (d, i) -> {
            if (i == 0) ask(false); else if (i == 1) ask(true);
            else new AlertDialog.Builder(this).setMessage(R.string.close_ask).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.m_close, (x, y) -> close()).show();
        }).show();
    }

    /** A pretend call or message from outside. */
    private void ask(boolean sms) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        EditText number = new EditText(this), text = new EditText(this);
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        number.setHint(R.string.from);
        number.setText("+14155550123");
        l.addView(number);
        text.setHint(R.string.text);
        if (sms) l.addView(text);
        new AlertDialog.Builder(this).setTitle(sms ? R.string.m_sms : R.string.m_call).setMessage(R.string.pretend).setView(l).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.send, (d, i) -> {
                    Link k = engine == null ? null : engine.link;
                    String n = number.getText().toString().replaceAll("[^0-9+*#]", ""), t = text.getText().toString().trim();
                    if (n.length() > 20) n = n.substring(0, 20);
                    if (t.length() > 70) t = t.substring(0, 70);
                    if (k == null || n.isEmpty()) return;
                    if (!sms) k.call(n); else if (!t.isEmpty()) k.sms(n, t);
                }).show();
    }

    /* what the guest does towards the outside: only pretended inside, so offer the real thing */
    @Override public void dialed(String number) {
        offer(getString(R.string.dialed, number), new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), R.string.real_call);
    }

    @Override public void message(String number, String text) {
        offer(getString(R.string.texted, number), new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", text), R.string.real_sms);
    }

    private void offer(String what, Intent real, int button) {
        runOnUiThread(() -> {
            if (engine == null || isFinishing()) return;
            new AlertDialog.Builder(this).setMessage(what).setNegativeButton(R.string.stay, null).setPositiveButton(button, (d, i) -> {
                if (engine != null && engine.link != null) engine.link.hangUp();
                try { startActivity(real); } catch (ActivityNotFoundException ignored) { }
            }).show();
        });
    }

    /** Asked for only when something in the guest really uses it, once per start. */
    @Override public void needs(String permission) {
        runOnUiThread(() -> { if (engine != null && asked.add(permission)) requestPermissions(new String[]{permission}, 1); });
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (engine != null && engine.link != null) engine.link.permissionsChanged();
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private TextView button(int name) {
        TextView t = text(getString(name), 14, INK);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setBackground(card(CARD, 22));
        return t;
    }

    /** Held as long as the finger stays: a long press on power opens the guest's power menu. */
    private TextView hold(int name, int key) {
        TextView t = button(name);
        t.setOnTouchListener((v, ev) -> {
            Engine e = engine;
            if (e == null) return false;
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) { v.setPressed(true); e.key(key, true); }
            else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) { v.setPressed(false); e.key(key, false); }
            return true;
        });
        return t;
    }

    private void tap(int key) { engine.key(key, true); Engine e = engine; root.postDelayed(() -> e.key(key, false), 60); }

    private void close() {
        if (screen != null) screen.setRunning(false);
        screen = null;
        if (engine != null) engine.stop();
        engine = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showList();
    }

    @SuppressWarnings("deprecation") private void bars(boolean visible) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (visible) c.show(WindowInsets.Type.systemBars()); else c.hide(WindowInsets.Type.systemBars());
        } else getWindow().getDecorView().setSystemUiVisibility(visible ? 0 : View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    @Override protected void onResume() { super.onResume(); resumed = true; if (engine != null) engine.pause(false); if (screen != null) screen.setRunning(true); }
    @Override protected void onPause() { super.onPause(); resumed = false; if (screen != null) screen.setRunning(false); if (engine != null) engine.pause(true); }
    @Override protected void onDestroy() { super.onDestroy(); if (engine != null) engine.stop(); engine = null; }
}
