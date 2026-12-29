package io.candy.fableport;

import static io.candy.fableport.Brand.*;
import static io.candy.fableport.PlayerOptions.Option.*;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

/** In-process controls. Keep SDL in focus and commit changes only on Apply. */
final class FramePanel extends ViewGroup {
    interface Host {
        boolean change(int enabled, int rate, int pacing, int history, int lead, int flow, int quality);
        int status();
        int repair(int enabled);
        long originals();
        long midpoints();
        void dismiss();
    }

    private static final String[] LABELS = {
            "Game FPS", "LSFG 2×", PACE.label, LEAD.label, FLOW.label, QUALITY.label, HISTORY.label, GUARD.label
    };
    private static final String[][] OPTIONS = {
            {"30", "60"}, {"Off", "On"}, PACE.choices, LEAD.choices,
            FLOW.choices, QUALITY.choices, HISTORY.choices, GUARD.choices
    };
    private static final int[] DEFAULTS;
    static {
        // The launcher combines rate and generation. The live panel separates them.
        PlayerOptions defaults = new PlayerOptions();
        DEFAULTS = new int[] {defaults.rate() == 30 ? 0 : 1, defaults.wantsFrames() ? 1 : 0,
                PACE.initial, LEAD.initial, FLOW.initial, QUALITY.initial, HISTORY.initial, GUARD.initial};
    }
    private final int[] current = DEFAULTS.clone();
    private final int[] draft = DEFAULTS.clone();
    private final Host host;
    private final boolean available;
    private final Typeface heading, body;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path cut = new Path();
    private final RectF logo = new RectF();
    private final Control[][] choices = new Control[8][];
    private final Control[] tabs = new Control[2];
    private final Control reset, cancel, apply;
    private float unit = 1, width, fontScale;
    private int start, focus, status, guard;
    private int tabsTop, rowsTop, rowHeight, footerTop;
    private boolean compact;
    private boolean held, outside, showFps = true;
    private String notice = "", help = "", target = "", summary = "";
    private long last, original, midpoint;
    private int game = -1, extra = -1;

    FramePanel(Context context, Host host, boolean available, int source, boolean enabled) {
        super(context);
        this.host = host;
        this.available = available;
        current[0] = source == 30 ? 0 : 1;
        current[1] = available && enabled ? 1 : 0;
        setVisibility(GONE);
        setFocusable(false);
        setClickable(true);
        setMotionEventSplittingEnabled(false);
        setWillNotDraw(false);
        heading = Brand.display(context);
        body = Brand.body(context);
        tabs[0] = new Control("LB   Output", "Output settings", () -> move(0));
        tabs[1] = new Control("RB   Motion", "Motion settings", () -> move(4));
        for (int i = 0; i < choices.length; i++) {
            int row = i;
            choices[i] = new Control[OPTIONS[i].length];
            for (int j = 0; j < choices[i].length; j++) {
                int option = j;
                String name = OPTIONS[i][j];
                choices[i][j] = new Control(name, LABELS[i] + ", " + name, () -> select(row, option));
            }
        }
        cancel = new Control("Cancel", "Cancel changes", host::dismiss);
        reset = new Control("Defaults", "Restore frame defaults", this::defaults);
        apply = new Control("Apply", "Apply frame settings", this::commit);
    }

    void configure(int pacing, int history, int lead, int flow, int quality) {
        if (open()) return;
        current[2] = PACE.valid(pacing) ? pacing : PACE.initial;
        current[3] = LEAD.valid(lead - 1) ? lead - 1 : LEAD.initial;
        current[4] = flow == 50 ? 0 : flow == 75 ? 1 : flow == 100 ? 2 : FLOW.initial;
        current[5] = QUALITY.valid(quality) ? quality : QUALITY.initial;
        current[6] = HISTORY.valid(history) ? history : HISTORY.initial;
    }

    void setFps(boolean on) {
        if (showFps == on) return;
        showFps = on;
        if (open()) {
            baseline();
            removeCallbacks(readout);
            postDelayed(readout, 1000);
            invalidate();
        }
    }

    boolean open() { return getVisibility() == VISIBLE; }
    boolean generating() { return current[1] == 1; }

    void showPanel() {
        if (open()) return;
        held = outside = false;
        guard = available ? host.repair(-1) : 0;
        if ((guard & 1) != 0) current[7] = guard >> 1 & 1;
        System.arraycopy(current, 0, draft, 0, draft.length);
        status = available ? host.status() : 4;
        setVisibility(VISIBLE);
        bringToFront();
        baseline();
        move(0);
        removeCallbacks(readout);
        postDelayed(readout, 1000);
    }

    void closePanel() {
        removeCallbacks(readout);
        cancelPendingInputEvents();
        setVisibility(GONE);
        held = outside = false;
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(readout);
        super.onDetachedFromWindow();
    }

    private void baseline() {
        last = SystemClock.elapsedRealtime();
        game = extra = -1;
        if (showFps) {
            original = host.originals();
            midpoint = generating() ? host.midpoints() : -1;
        }
        summarize();
    }

    static int rate(long count, long ms) {
        return ms >= 1000 && ms <= 2500 && count >= 0 && count <= ms / 3
                ? (int) ((count * 1000 + ms / 2) / ms) : -1;
    }

    static String stateTitle(int status) {
        switch (status) {
            case 0: return "LSFG off";
            case 1: return "LSFG starting";
            case 2: return "LSFG priming";
            case 3: return "LSFG active";
            case 4: return "LSFG missing";
            case 5: return "LSFG unsupported";
            case 6: return "LSFG needs 120 Hz";
            case 7: return "LSFG unavailable";
            default: return "LSFG waiting";
        }
    }

    private void summarize() {
        summary = stateTitle(status);
        if (!showFps) return;
        summary += "     Game  " + (game >= 0 ? Integer.toString(game) : "–");
        if (generating()) {
            summary += "     Generated  " + (extra >= 0 ? Integer.toString(extra) : "–")
                    + "     Submitted  " + (game >= 0 && extra >= 0 ? Integer.toString(game + extra) : "–");
        } else summary += " FPS";
    }

    private final Runnable readout = new Runnable() {
        @Override public void run() {
            if (!open()) return;
            int next = available ? host.status() : 4;
            int flags = available ? host.repair(-1) : 0;
            boolean stateChanged = status != next || guard != flags;
            status = next;
            if (guard != flags) {
                guard = flags;
                // A delayed readiness event must not overwrite a pending user choice.
                if ((flags & 1) != 0 && draft[7] == current[7]) {
                    draft[7] = current[7] = flags >> 1 & 1;
                }
            }
            boolean changed = stateChanged;
            long now = SystemClock.elapsedRealtime();
            if (showFps && now - last >= 1000) {
                long a = host.originals(), b = generating() ? host.midpoints() : -1;
                int g = rate(a - original, now - last);
                int e = midpoint >= 0 && b >= 0 ? rate(b - midpoint, now - last) : -1;
                changed |= g != game || e != extra;
                game = g;
                extra = e;
                last = now;
                original = a;
                midpoint = b;
            }
            if (changed) {
                summarize();
                if (stateChanged) describe();
                else invalidate();
            }
            postDelayed(this, 1000);
        }
    };

    private boolean enabled(int row) {
        if (row == 0) return true;
        if (!available) return false;
        if (row == 1) return true;
        if (draft[1] == 0) return false;
        if (row == 3) return draft[0] == 0 && draft[2] == 0;
        return row != 7 || (guard & 1) != 0;
    }

    private String hint() {
        if (!available && focus != 0) return "See About for the Lossless.dll setup instructions.";
        if (focus > 1 && draft[1] == 0) return "Turn on LSFG 2× in Output to change this.";
        switch (focus) {
            case 0:
                if (draft[0] == 1 && draft[1] == 1) return "120 Hz required. Turn off LSFG for native 60 FPS.";
                return draft[1] != 0 ? "The game renders these frames before generation."
                        : "Native frames only. 60 FPS needs more graphics power.";
            case 1: return "Adds one frame between originals. May increase input delay.";
            case 2: return "Low latency sends the original frame slightly earlier.";
            case 3: return enabled(3) ? "Lower for faster response. Raise for steadier timing."
                    : "Choose 30 game FPS and Synced pacing to set the lead.";
            case 4: return "Higher flow resolution uses more GPU time.";
            case 5: return "Performance uses less GPU time than Quality.";
            case 6: return "Clear motion history after gaps over "
                    + (draft[6] == 0 ? 90 : draft[0] == 0 ? 55 : 35) + " ms.";
            default:
                if ((guard & 4) != 0) return "Trail guard is unavailable in this session.";
                if ((guard & 1) == 0) return "Available when LSFG and trail guard are ready.";
                return "Reduce trails by holding the original during fast turns.";
        }
    }

    private void describe() {
        int tab = focus / 4;
        for (int i = 0; i < tabs.length; i++) tabs[i].setSelected(i == tab);
        for (int i = 0; i < choices.length; i++) {
            for (int j = 0; j < choices[i].length; j++) {
                Control item = choices[i][j];
                item.setVisibility(i / 4 == tab ? VISIBLE : GONE);
                item.setEnabled(enabled(i));
                item.setSelected(j == draft[i] && (i != 7 || (guard & 1) != 0));
                item.setActivated(focus == i);
            }
        }
        help = notice.isEmpty() ? hint() : notice;
        int output = (draft[0] == 0 ? 30 : 60) * (draft[1] == 1 ? 2 : 1);
        target = output + " FPS target";
        String value = focus == 7 && (guard & 1) == 0 ? "Unavailable" : OPTIONS[focus][draft[focus]];
        setContentDescription("Frame settings. " + LABELS[focus] + ", " + value
                + ". " + help + " Start applies. B cancels.");
        invalidate();
    }

    private void move(int row) {
        notice = "";
        focus = (row + draft.length) % draft.length;
        describe();
    }

    private void select(int row, int value) {
        if (enabled(row)) {
            draft[row] = value;
            if (row == 1 && value == 0) draft[7] = current[7];
        }
        move(row);
    }

    private void defaults() {
        System.arraycopy(DEFAULTS, 0, draft, 0, draft.length);
        if (!available) draft[1] = 0;
        if (!enabled(7)) draft[7] = current[7];
        focus = 0;
        notice = !available ? "LSFG unavailable. Apply to use 30 game FPS."
                : !enabled(7) ? "Defaults ready. Trail guard is unavailable here."
                : "Defaults selected. Apply to save.";
        describe();
    }

    private void commit() {
        boolean changed = false;
        for (int i = 0; i < 7; i++) changed |= draft[i] != current[i];
        boolean switching = draft[7] != current[7];
        if (switching && (!enabled(7) || (host.repair(-1) & 1) == 0 || host.repair(draft[7]) != 1)) {
            notice = "Trail guard is unavailable. No changes saved.";
            describe();
            return;
        }
        if (changed && !host.change(draft[1], draft[0] == 0 ? 30 : 60, draft[2], draft[6],
                draft[3] + 1, 50 + 25 * draft[4], draft[5])) {
            notice = "Couldn’t apply changes. Your previous settings are still active.";
            if (switching && host.repair(current[7]) != 1) {
                current[7] = draft[7];
                notice = "Only trail guard changed. Check settings before continuing.";
            }
            describe();
            return;
        }
        System.arraycopy(draft, 0, current, 0, current.length);
        host.dismiss();
    }

    private void navigate(int vertical, int horizontal) {
        if (vertical != 0) move(focus + vertical);
        else if (horizontal != 0) select(focus, Math.max(0,
                Math.min(choices[focus].length - 1, draft[focus] + horizontal)));
    }

    void key(int key) {
        if (!open()) return;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: navigate(-1, 0); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: navigate(1, 0); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: navigate(0, -1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: navigate(0, 1); break;
            case KeyEvent.KEYCODE_BUTTON_L1: move(0); break;
            case KeyEvent.KEYCODE_BUTTON_R1: move(4); break;
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_A:
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_SPACE:
                select(focus, (draft[focus] + 1) % choices[focus].length);
                break;
            case KeyEvent.KEYCODE_BUTTON_X: case KeyEvent.KEYCODE_X: defaults(); break;
            case KeyEvent.KEYCODE_BUTTON_START: commit(); break;
            case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_B:
            case KeyEvent.KEYCODE_ESCAPE: case KeyEvent.KEYCODE_BACK: host.dismiss(); break;
        }
    }

    void motion(MotionEvent event) {
        if (!open()) return;
        float x = event.getAxisValue(MotionEvent.AXIS_HAT_X), y = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (x == 0 && y == 0) { x = event.getX(); y = event.getY(); }
        if (Math.abs(x) < .38f && Math.abs(y) < .38f) held = false;
        if (held || Math.max(Math.abs(x), Math.abs(y)) < .64f) return;
        held = true;
        if (Math.abs(y) >= Math.abs(x)) navigate(y < 0 ? -1 : 1, 0);
        else navigate(0, x < 0 ? -1 : 1);
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        setPadding(safe.left, safe.top, safe.right, safe.bottom);
        return insets;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setStateDescription(target + ". " + summary);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) outside = e.getX() < start;
        if (e.getPointerCount() != 1 || e.getX() >= start ||
                e.getActionMasked() == MotionEvent.ACTION_CANCEL) outside = false;
        if (outside && e.getActionMasked() == MotionEvent.ACTION_UP && open()) host.dismiss();
        return true;
    }

    @Override protected void onMeasure(int w, int h) {
        int px = MeasureSpec.getSize(w), py = MeasureSpec.getSize(h);
        setMeasuredDimension(px, py);
        int availableWidth = Math.max(1, px - getPaddingLeft() - getPaddingRight());
        int availableHeight = Math.max(1, py - getPaddingTop() - getPaddingBottom());
        unit = availableHeight / 540f;
        fontScale = getResources().getConfiguration().fontScale;
        // On 360–440 dp displays the title and notes give room to the six
        // touch rows. Each row remains at least 48 dp at 360 dp high.
        compact = availableHeight < getResources().getDisplayMetrics().density * 446;
        tabsTop = compact ? 78 : 106;
        rowsTop = compact ? 150 : 165;
        rowHeight = compact ? 72 : 61;
        footerTop = compact ? 468 : 471;
        int size = Math.min(availableWidth, Math.round(Math.max(548 * unit,
                getResources().getDisplayMetrics().density * 430)));
        width = size / unit;
        start = px - getPaddingRight() - size;
        float edge = 21;
        float opts = width * .37f;
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].size(i * width / 2, tabsTop, (i + 1) * width / 2, rowsTop);
        }
        for (int i = 0; i < choices.length; i++) {
            float top = rowsTop + rowHeight * (i % 4);
            float span = (width - edge - opts) / choices[i].length;
            for (int j = 0; j < choices[i].length; j++) {
                choices[i][j].size(opts + j * span, top, opts + (j + 1) * span, top + rowHeight);
            }
        }
        int bottom = compact ? 540 : 535;
        cancel.size(edge, footerTop, width * .31f, bottom);
        reset.size(width * .31f, footerTop, width * .62f, bottom);
        apply.size(width * .62f, footerTop, width - edge, bottom);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            Control c = (Control) getChildAt(i);
            if (c.getVisibility() != GONE) {
                c.layout(c.left, c.top, c.left + c.getMeasuredWidth(), c.top + c.getMeasuredHeight());
            }
        }
    }

    private void fill(int color) {
        ink.setColor(color);
        ink.setStyle(Paint.Style.FILL);
    }

    private void text(Canvas c, String s, float x, float y, float size, float max,
                      int color, Typeface face, Paint.Align align) {
        fill(color);
        ink.setTypeface(face);
        ink.setTextAlign(align);
        ink.setTextSize(size);
        float measured = ink.measureText(s);
        if (measured > max) ink.setTextSize(size * max / measured);
        c.drawText(s, x, y, ink);
    }

    private final class Control extends Button {
        private final String title;
        private final Runnable action;
        private boolean aborted;
        int left, top;

        Control(String label, String description, Runnable action) {
            super(FramePanel.this.getContext(), null, 0);
            title = label;
            this.action = action;
            setContentDescription(description);
            setMinWidth(0);
            setMinHeight(0);
            setFocusable(false);
            setBackground(null);
            setOnClickListener(v -> {
                setPressed(false);
                if (open() && isEnabled() && getVisibility() == VISIBLE) this.action.run();
            });
            addView(this, new ViewGroup.LayoutParams(-2, -2));
        }

        void size(float x, float y, float right, float bottom) {
            left = start + Math.round(x * unit);
            top = FramePanel.this.getPaddingTop() + Math.round(y * unit);
            int w = Math.max(1, start + Math.round(right * unit) - left);
            int h = Math.max(1, FramePanel.this.getPaddingTop() + Math.round(bottom * unit) - top);
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) aborted = false;
            if (action == MotionEvent.ACTION_CANCEL || e.getPointerCount() != 1 ||
                    e.getX() < 0 || e.getY() < 0 || e.getX() >= getWidth() || e.getY() >= getHeight()) {
                cancelPendingInputEvents();
                setPressed(false);
                aborted = true;
            }
            return aborted || super.onTouchEvent(e);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth() / unit, h = getHeight() / unit;
            boolean tab = this == tabs[0] || this == tabs[1];
            boolean footer = this == reset || this == cancel || this == apply;
            boolean pressed = isEnabled() && isPressed();
            c.save();
            c.scale(unit, unit);
            int fg;
            if (tab) {
                fill(pressed ? YELLOW : isSelected() ? INK : PLUM);
                c.drawRect(0, 0, w, h, ink);
                if (isSelected() && !pressed) {
                    fill(PINK);
                    c.drawRect(0, 0, w, 5, ink);
                }
                fg = pressed ? INK : isSelected() ? PAPER : SOFT;
            } else if (footer || isSelected() || pressed) {
                int bg = pressed ? YELLOW : this == apply ? PINK : footer ? INK :
                        !isEnabled() ? PLUM : isActivated() ? YELLOW : PAPER;
                fg = bg == INK ? PAPER : bg == PLUM ? SOFT : INK;
                cut.rewind();
                cut.moveTo(12, 9);
                cut.lineTo(w - 3, 9);
                cut.lineTo(w - 3, h - 17);
                cut.lineTo(w - 11, h - 9);
                cut.lineTo(3, h - 9);
                cut.lineTo(3, 17);
                cut.close();
                fill(bg);
                c.drawPath(cut, ink);
                if (!isEnabled()) {
                    ink.setStyle(Paint.Style.STROKE);
                    ink.setStrokeWidth(1.4f);
                    ink.setColor(0xffa691a4);
                    c.drawPath(cut, ink);
                }
            } else fg = isEnabled() ? SOFT : 0xffb09baa;
            float size = Math.min(tab ? 28 : 25, (tab ? 22 : 20) * fontScale);
            if (footer) {
                boolean startKey = this == apply;
                float badge = Math.min(startKey ? 56 : 28, w * .33f);
                float room = Math.max(1, w - 34 - badge);
                ink.setTypeface(body);
                ink.setTextSize(size);
                float words = Math.min(room, ink.measureText(title));
                float x = (w - words - badge - 9) / 2;
                fill(startKey ? INK : PAPER);
                if (startKey) c.drawRoundRect(x, h / 2 - 13, x + badge, h / 2 + 13, 5, 5, ink);
                else c.drawCircle(x + badge / 2, h / 2, badge / 2, ink);
                text(c, startKey ? "START" : this == reset ? "X" : "B", x + badge / 2,
                        h / 2 + (startKey ? 6 : 7), startKey ? 17 : 20, badge - 6,
                        startKey ? YELLOW : INK, heading, Paint.Align.CENTER);
                text(c, title, x + badge + 9, h / 2 + size * .34f, size, room, fg, body, Paint.Align.LEFT);
            } else {
                text(c, title, w / 2, h / 2 + size * .34f, size, w - 18, fg, body, Paint.Align.CENTER);
            }
            c.restore();
        }
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(0x81000000);
        c.save();
        c.translate(start, getPaddingTop());
        c.scale(unit, unit);
        fill(INK);
        c.drawRect(0, -getPaddingTop() / unit, width + getPaddingRight() / unit,
                540 + getPaddingBottom() / unit, ink);
        fill(CHERRY);
        c.drawRect(-6, 0, 0, 540, ink);
        fill(PAPER);
        float headerHeight = compact ? 46 : 63;
        c.drawRect(0, 0, width, headerHeight, ink);
        logo.set(13, 3, 61, headerHeight - 3);
        symbol(c, logo);
        text(c, "FRAME SETTINGS", 70, compact ? 35 : 45, compact ? 32 : 38,
                width * .61f - 70, INK, heading, Paint.Align.LEFT);
        text(c, target, width - 24, compact ? 31 : 40, Math.min(27, 22 * fontScale), width * .36f,
                CHERRY, body, Paint.Align.RIGHT);
        text(c, summary, 24, compact ? 68 : 91, Math.min(23, 18 * fontScale), width - 48,
                status >= 4 && status < 8 ? YELLOW : PAPER, body, Paint.Align.LEFT);
        for (int i = 0; i < 4; i++) {
            int row = i + (focus / 4) * 4;
            float top = rowsTop + i * rowHeight;
            if (row == focus) {
                fill(PLUM);
                c.drawRect(0, top, width, top + rowHeight, ink);
                fill(YELLOW);
                c.drawRect(0, top, 6, top + rowHeight, ink);
            }
            float size = Math.min(29, 22 * fontScale);
            text(c, LABELS[row], 24, top + rowHeight / 2f + size * .34f, size, width * .37f - 38,
                    row == focus ? YELLOW : enabled(row) ? PAPER : 0xffb09baa, body, Paint.Align.LEFT);
        }
        fill(PLUM);
        float notesTop = rowsTop + 4 * rowHeight;
        c.drawRect(0, notesTop, width, notesTop + 1, ink);
        text(c, help, 24, compact ? 459 : 445, Math.min(23, 18 * fontScale), width - 48,
                notice.isEmpty() ? SOFT : YELLOW,
                body, Paint.Align.LEFT);
        fill(PLUM);
        c.drawRect(0, compact ? footerTop : 466, width, 540, ink);
        c.restore();
    }
}
