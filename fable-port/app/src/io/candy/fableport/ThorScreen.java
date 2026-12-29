package io.candy.fableport;

import android.app.Activity;
import android.app.Presentation;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import java.util.function.Consumer;

/** An optional, non-focusable presentation. Only a live game owns a HUD feed. */
final class ThorScreen implements DisplayManager.DisplayListener {
    enum Scene { STARTUP, MENU, PREPARING, GAME, PAUSED, SETTINGS, EXIT }

    interface Feed {
        void enable(boolean on);
        long read(int[] destination);
        long originals();
        // -1 means generation was not requested. Zero is a valid measurement.
        long generated();
        default int status() { return -1; }
    }

    private static final int ACTIVE_MS = 100;
    private static final int IDLE_MS = 250;
    private static final int EXPIRY_MS = 400;
    private final Activity host;
    private final DisplayManager displays;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Feed feed;
    private boolean resumed, listening, requested = true, enabled;
    private boolean showFps, showHealth;
    private Scene scene;
    private String title = "", hint = "";
    private Runnable shortcut;
    private Consumer<Boolean> fpsListener;
    private Presentation lower;
    private RadarView view;

    // Allocate the mailbox only after attaching a real secondary display.
    private int[] sample;
    private RadarModel model;
    private long lastSerial, arrival, baseTime, baseCount, baseGenerated, nextStatus;
    private int fps = -1, generatedFps = RadarView.HIDDEN;

    ThorScreen(Activity host) {
        this(host, null, false);
    }

    ThorScreen(Activity host, Feed feed, boolean showFps) {
        this.host = host;
        this.feed = feed;
        this.showFps = showFps;
        scene = feed == null ? Scene.STARTUP : Scene.GAME;
        displays = host.getSystemService(DisplayManager.class);
    }

    void setEnabled(boolean on) {
        if (requested == on) return;
        requested = on;
        if (!on) stop();
        else if (resumed) resume();
    }

    void setShortcut(Runnable callback) {
        shortcut = callback;
        if (view != null) bindActions(view);
    }

    void setFpsListener(Consumer<Boolean> listener) {
        fpsListener = listener;
    }

    void setFps(boolean on) {
        if (showFps == on) return;
        showFps = on;
        if (enabled) resetCounters();
        if (view != null) refresh();
    }

    void scene(Scene next, String title, String hint) {
        if (next == null) return;
        String name = title == null ? "" : title;
        String help = hint == null ? "" : hint;
        if (scene == next && this.title.equals(name) && this.hint.equals(help)) return;
        scene = next;
        this.title = name;
        this.hint = help;
        if (view != null) applyScene();
    }

    static boolean candidate(String model, int hostId, int target, int flags,
                             int state, int width, int height) {
        // Never project private gameplay onto an unrelated monitor or cast target.
        return "AYN Thor".equalsIgnoreCase(model) && hostId >= 0 && target > 0 &&
                hostId != target && (flags & Display.FLAG_PRESENTATION) != 0 &&
                (flags & Display.FLAG_PRIVATE) == 0 && state == Display.STATE_ON &&
                Math.max(width, height) == 1240 && Math.min(width, height) == 1080;
    }

    static int rate(long count, long ms) {
        return count >= 0 && ms >= 900 && ms <= 2500 && count <= ms / 3
                ? (int) ((count * 1000 + ms / 2) / ms) : -1;
    }

    private Display panel() {
        Display primary = host.getDisplay();
        if (primary == null || !primary.isValid()) return null;
        Display selected = null;
        for (Display d : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (!d.isValid()) continue;
            Display.Mode mode = d.getMode();
            if (!candidate(Build.MODEL, primary.getDisplayId(), d.getDisplayId(), d.getFlags(),
                    d.getState(), mode.getPhysicalWidth(), mode.getPhysicalHeight())) continue;
            if (selected != null) return null;
            selected = d;
        }
        return selected;
    }

    void resume() {
        resumed = true;
        if (!requested || listening || displays == null || host.isFinishing() || host.isDestroyed()
                || !"AYN Thor".equalsIgnoreCase(Build.MODEL)) return;
        try {
            displays.registerDisplayListener(this, main);
            listening = true;
            select();
        } catch (RuntimeException unavailable) {
            stop();
        }
    }

    void pause() {
        resumed = false;
        stop();
    }

    private void stop() {
        if (listening) {
            listening = false;
            displays.unregisterDisplayListener(this);
        }
        main.removeCallbacksAndMessages(null);
        dismiss();
    }

    private void releaseFeed() {
        main.removeCallbacks(poll);
        if (enabled) {
            enabled = false;
            try { feed.enable(false); }
            catch (RuntimeException | UnsatisfiedLinkError unavailable) { /* Already detached. */ }
        }
        if (model != null) model.clear();
        lastSerial = arrival = 0;
        fps = -1;
        generatedFps = RadarView.HIDDEN;
    }

    private void dismiss() {
        releaseFeed();
        Presentation old = lower;
        lower = null;
        view = null;
        if (old != null && old.isShowing()) {
            try { old.dismiss(); }
            catch (IllegalArgumentException removed) { /* Display was disconnected. */ }
        }
    }

    private void bindActions(RadarView content) {
        content.actions(feed == null ? null : () -> {
            if (view != content || !enabled) return;
            showHealth = !showHealth;
            if (lastSerial > 0 && model.visible) model.scan(sample, showHealth);
            content.setHealth(showHealth);
            refresh();
        }, feed == null ? null : () -> {
            if (view != content || !listening) return;
            setFps(!showFps);
            if (fpsListener != null) fpsListener.accept(showFps);
        }, shortcut == null ? null : () -> {
            if (view == content && listening && shortcut != null) shortcut.run();
        });
    }

    private void select() {
        if (!listening || host.isFinishing() || host.isDestroyed()) return;
        try {
            Display target = panel();
            if (target != null && lower != null && lower.isShowing()
                    && lower.getDisplay().getDisplayId() == target.getDisplayId()) return;
            dismiss();
            if (target == null) return;
            Presentation dialog = new Presentation(host, target,
                    android.R.style.Theme_Material_NoActionBar_Fullscreen);
            Window window = dialog.getWindow();
            if (window == null) return;
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            window.setDecorFitsSystemWindows(false);
            RadarView content = new RadarView(dialog.getContext());
            bindActions(content);
            content.setHealth(showHealth);
            dialog.setContentView(content);
            dialog.setOnDismissListener(d -> {
                if (lower != dialog) return;
                dismiss();
                if (listening) main.post(this::select);
            });
            lower = dialog;
            view = content;
            dialog.show();
            if (!dialog.isShowing()) {
                dismiss();
                return;
            }
            if (window.getInsetsController() != null) {
                window.getInsetsController().hide(WindowInsets.Type.systemBars());
            }
            applyScene();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            dismiss();
        }
    }

    private void applyScene() {
        view.scene(scene, title, hint);
        if (scene != Scene.GAME || feed == null) {
            releaseFeed();
        } else if (!enabled) {
            if (model == null) {
                model = new RadarModel();
                sample = new int[RadarModel.PACKED_COUNT];
            }
            try {
                feed.enable(true);
                enabled = true;
                view.generation(feed.status());
                nextStatus = SystemClock.elapsedRealtime() + 1000;
                resetCounters();
                main.post(poll);
            } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
                dismiss();
                return;
            }
        }
        refresh();
    }

    private void resetCounters() {
        fps = -1;
        generatedFps = RadarView.HIDDEN;
        if (!showFps) return;
        try {
            baseTime = SystemClock.elapsedRealtime();
            baseCount = feed.originals();
            baseGenerated = feed.generated();
            if (baseGenerated >= 0) generatedFps = -1;
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            showFps = false;
        }
    }

    private void refresh() {
        view.update(model, fps, showFps, generatedFps);
    }

    private boolean sampleCounters(long now) {
        long elapsed = now - baseTime;
        if (!showFps || elapsed < 1000) return false;
        long count = feed.originals(), generated = feed.generated();
        int game = rate(count - baseCount, elapsed);
        int extra = generated < 0 ? RadarView.HIDDEN : baseGenerated < 0 ? -1
                : rate(generated - baseGenerated, elapsed);
        boolean changed = game != fps || extra != generatedFps;
        fps = game;
        generatedFps = extra;
        baseTime = now;
        baseCount = count;
        baseGenerated = generated;
        return changed;
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!enabled || !listening || lower == null || !lower.isShowing()) return;
            long now = SystemClock.elapsedRealtime();
            try {
                if (now >= nextStatus) {
                    view.generation(feed.status());
                    nextStatus = now + 1000;
                }
                long serial = feed.read(sample);
                boolean changed = false;
                if (serial > 0 && serial != lastSerial) {
                    lastSerial = serial;
                    arrival = now;
                    changed = model.scan(sample, showHealth);
                } else if (model.visible && now - arrival >= EXPIRY_MS) {
                    model.clear();
                    changed = true;
                }
                if (sampleCounters(now) || changed) refresh();
                // A transition to the slower idle cadence must not defer the
                // expiry or the next complete one-second measurement window.
                long due = Math.min(nextStatus, now + (model.visible ? ACTIVE_MS : IDLE_MS));
                if (model.visible) due = Math.min(due, arrival + EXPIRY_MS);
                if (showFps) due = Math.min(due, baseTime + 1000);
                main.postDelayed(this, Math.max(1, due - SystemClock.elapsedRealtime()));
            } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
                dismiss();
            }
        }
    };

    @Override public void onDisplayAdded(int id) { select(); }
    @Override public void onDisplayChanged(int id) { select(); }
    @Override public void onDisplayRemoved(int id) {
        if (lower != null && lower.getDisplay().getDisplayId() == id) dismiss();
        select();
    }
}
