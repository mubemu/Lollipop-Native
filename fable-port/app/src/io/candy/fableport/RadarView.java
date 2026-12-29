package io.candy.fableport;

import static io.candy.fableport.Brand.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import java.util.Locale;

/** The field and print artwork use a static display list. Only the transparent
 * contact layer needs a redraw when the player's surroundings change. */
final class RadarView extends FrameLayout {
    static final int HIDDEN = -2;
    private static final float RANGE = 309, CENTER = -18;
    private static final int IDLE_DIM_MS = 90000;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final Typeface heading, body;
    private final LiveLayer liveLayer;
    private final Action health, counter, settings;
    private RadarModel model;
    private ThorScreen.Scene scene = ThorScreen.Scene.GAME;
    private String title = "", hint = "";
    private String gameRate = "–", extraRate = "–";
    private boolean showFps, showHealth, live, dimmed;
    private int revision = -1;
    private int fps = -1, extra = HIDDEN;
    private Bitmap strip, gauge;
    private float unit = 1, width, height, fontScale;
    private final Runnable dim = () -> {
        dimmed = true;
        invalidate();
    };

    RadarView(Context context) {
        super(context);
        setFocusable(false);
        setClickable(false);
        setMotionEventSplittingEnabled(false);
        setWillNotDraw(false);
        heading = Brand.display(context);
        body = Brand.body(context);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStrokeCap(Paint.Cap.ROUND);
        liveLayer = new LiveLayer(context);
        addView(liveLayer, new LayoutParams(-1, -1));
        health = new Action();
        counter = new Action();
        settings = new Action();
        onLabelsChanged();
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        setPadding(safe.left, safe.top, safe.right, safe.bottom);
        return insets;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (scene != ThorScreen.Scene.GAME) return;
        // Describe the current sample on demand without repeated announcements.
        StringBuilder state = new StringBuilder();
        if (generation >= 0) state.append(FramePanel.stateTitle(generation));
        if (showFps && fps >= 0) state.append(". Game FPS ").append(fps);
        if (showFps && extra >= 0) state.append(". Generated ").append(extra);
        if (state.length() != 0) info.setStateDescription(state.toString());
    }

    void actions(Runnable onHealth, Runnable onCounter, Runnable onSettings) {
        health.bind(onHealth);
        counter.bind(onCounter);
        settings.bind(onSettings);
        onLabelsChanged();
    }

    void scene(ThorScreen.Scene next, String name, String help) {
        if (scene == next && title.equals(name) && hint.equals(help)) return;
        scene = next;
        title = name;
        hint = help;
        live = scene == ThorScreen.Scene.GAME && model != null && model.visible;
        onLabelsChanged();
        refreshDimmer();
        invalidate();
        liveLayer.invalidate();
    }

    void setHealth(boolean on) {
        if (on == showHealth) return;
        showHealth = on;
        revision = -1;
        copyHud();
        onLabelsChanged();
        liveLayer.invalidate();
    }

    private void onLabelsChanged() {
        boolean playing = scene == ThorScreen.Scene.GAME;
        health.label(playing && health.action != null, showHealth ? "Health on" : "Health off",
                showHealth ? "Hide health strip" : "Show health strip", showHealth);
        counter.label(playing && counter.action != null, showFps ? "FPS on" : "FPS off",
                showFps ? "Hide FPS counters" : "Show FPS counters", showFps);
        boolean close = scene == ThorScreen.Scene.SETTINGS;
        settings.label(settings.action != null && (playing || close || scene == ThorScreen.Scene.PAUSED),
                close ? "Cancel changes" : "Frame settings",
                close ? "Close frame settings without applying changes" : "Open frame settings on the upper screen", false);
        setContentDescription(live ? "Nearby coins and zombies" : caption() + ". " + detail());
    }

    void update(RadarModel value, int game, boolean visible, int generated) {
        if (model != value) revision = -1;
        model = value;
        boolean active = scene == ThorScreen.Scene.GAME && value != null && value.visible;
        boolean changed = active != live;
        live = active;
        copyHud();
        if (!visible) {
            game = -1;
            generated = HIDDEN;
        }
        if (generated != extra) {
            extra = generated;
            extraRate = rateLabel(extra);
        }
        if (game != fps) {
            fps = game;
            gameRate = rateLabel(fps);
        }
        if (changed || showFps != visible) {
            showFps = visible;
            onLabelsChanged();
            refreshDimmer();
            invalidate();
        }
        liveLayer.invalidate();
    }

    private static String rateLabel(int n) {
        return n < 0 ? "–" : Integer.toString(n);
    }

    private void copyHud() {
        if (!live || model == null || model.revision == revision) return;
        if (showHealth && model.showStrip) {
            if (strip == null) strip = Bitmap.createBitmap(RadarModel.STRIP_W,
                    RadarModel.STRIP_H, Bitmap.Config.ARGB_8888);
            strip.setPixels(model.strip, 0, strip.getWidth(), 0, 0, strip.getWidth(), strip.getHeight());
        }
        if (model.showDial) {
            if (gauge == null) gauge = Bitmap.createBitmap(RadarModel.DIAL_W,
                    RadarModel.DIAL_H, Bitmap.Config.ARGB_8888);
            gauge.setPixels(model.dial, 0, gauge.getWidth(), 0, 0, gauge.getWidth(), gauge.getHeight());
        }
        revision = model.revision;
    }

    private void refreshDimmer() {
        removeCallbacks(dim);
        if (dimmed) {
            dimmed = false;
            invalidate();
        }
        if (isAttachedToWindow() && !live) postDelayed(dim, IDLE_DIM_MS);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshDimmer();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(dim);
        super.onDetachedFromWindow();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) refreshDimmer();
        return super.dispatchTouchEvent(event);
    }

    @Override public void onDrawForeground(Canvas canvas) {
        super.onDrawForeground(canvas);
        if (dimmed) canvas.drawColor(0x70000000);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (Math.min(w, h) < 1) return;
        unit = Math.min(w, h) / 1080f;
        width = w / unit;
        height = h / unit;
        fontScale = getResources().getConfiguration().fontScale;
        int left = getPaddingLeft(), top = getPaddingTop();
        liveLayer.layout(left, top, left + w, top + h);
        int bottom = top + h - Math.round(30 * unit);
        int bh = Math.max(Math.round(100 * unit),
                Math.round(48 * getResources().getDisplayMetrics().density));
        int inset = Math.round(42 * unit), gap = Math.round(20 * unit);
        int available = w - 2 * inset;
        int primary = Math.round(available * .39f);
        if (health.getVisibility() == GONE && counter.getVisibility() == GONE) {
            int lone = Math.round(available * .46f);
            settings.place(left + (w - lone) / 2, bottom, lone, bh);
            return;
        }
        if (settings.getVisibility() == GONE) {
            int side = (available - gap) / 2;
            health.place(left + inset, bottom, side, bh);
            counter.place(left + inset + side + gap, bottom, side, bh);
            return;
        }
        int secondary = (available - primary - 2 * gap) / 2;
        health.place(left + inset, bottom, secondary, bh);
        counter.place(left + inset + secondary + gap, bottom, secondary, bh);
        settings.place(left + w - inset - primary, bottom, primary, bh);
    }

    private final class Action extends Button {
        Runnable action;
        private String caption = "";
        private boolean aborted;

        Action() {
            super(RadarView.this.getContext(), null, 0);
            setBackground(null);
            setAllCaps(false);
            setSingleLine(true);
            setFocusable(false);
            setMinWidth(0);
            setMinHeight(0);
            setOnClickListener(v -> {
                setPressed(false);
                if (isShown() && action != null) action.run();
            });
            addView(this, new LayoutParams(-2, -2));
        }

        void bind(Runnable callback) {
            action = callback;
        }

        void label(boolean shown, String title, String description, boolean selected) {
            setVisibility(shown ? VISIBLE : GONE);
            if (!shown) return;
            caption = title;
            setText(title);
            setSelected(selected);
            setContentDescription(description);
            if (this != settings) setStateDescription(selected ? "On" : "Off");
        }

        void place(int x, int bottom, int w, int h) {
            if (getVisibility() == GONE) return;
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            layout(x, bottom - h, x + w, bottom);
        }

        @Override protected void onDraw(Canvas c) {
            int bg = this == settings ? PINK : isSelected() ? PAPER : PLUM;
            if (isPressed()) bg = YELLOW;
            float cut = 17 * unit;
            path.rewind();
            path.moveTo(cut, 0);
            path.lineTo(getWidth(), 0);
            path.lineTo(getWidth(), getHeight() - cut);
            path.lineTo(getWidth() - cut, getHeight());
            path.lineTo(0, getHeight());
            path.lineTo(0, cut);
            path.close();
            fill(bg);
            c.drawPath(path, ink);
            float size = Math.min(getHeight() * .54f, 40 * unit * fontScale);
            text(c, caption, getWidth() * .5f, getHeight() * .5f + size * .34f,
                    size, getWidth() - 40 * unit, bg == PLUM ? PAPER : INK, body, Paint.Align.CENTER);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) aborted = false;
            if (a == MotionEvent.ACTION_CANCEL || e.getPointerCount() > 1 ||
                    !pointInViewLocal(e.getX(), e.getY())) {
                cancelPendingInputEvents();
                setPressed(false);
                aborted = true;
            }
            return aborted || super.onTouchEvent(e);
        }

        private boolean pointInViewLocal(float x, float y) {
            return x >= 0 && y >= 0 && x < getWidth() && y < getHeight();
        }
    }

    private void fill(int color) {
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
    }

    private void line(int color, float weight) {
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(weight);
        ink.setColor(color);
    }

    private void circle(Canvas canvas, float x, float y, float radius, int color) {
        fill(color);
        canvas.drawCircle(x, y, radius, ink);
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

    private void star(Canvas c, float x, float y, float r, int color) {
        path.rewind();
        path.moveTo(x, y - r);
        path.quadTo(x + r * .1f, y - r * .13f, x + r * .8f, y);
        path.quadTo(x + r * .1f, y + r * .13f, x, y + r);
        path.quadTo(x - r * .1f, y + r * .13f, x - r * .8f, y);
        path.quadTo(x - r * .1f, y - r * .13f, x, y - r);
        fill(color);
        c.drawPath(path, ink);
    }

    private void mark(Canvas c, int kind, float x, float y, float radius, boolean group) {
        if (kind != RadarModel.ZOMBIE && kind != RadarModel.COIN) return;
        c.save();
        c.translate(x, y);
        c.scale(radius / 26, radius / 26);
        if (kind == RadarModel.ZOMBIE) {
            if (group) {
                circle(c, 11, -9, 26, Color.BLACK);
                circle(c, 11, -9, 22, CHERRY);
            }
            c.rotate(-8);
            box.set(-24, -23, 24, 17);
            fill(Color.BLACK);
            c.drawRoundRect(box, 11, 11, ink);
            c.drawRect(-14, 5, 14, 24, ink);
            box.set(-20, -19, 20, 13);
            fill(PINK);
            c.drawRoundRect(box, 9, 9, ink);
            c.drawRect(-11, 9, 11, 20, ink);
            circle(c, -9, 1, 5.5f, INK);
            circle(c, 9, -1, 6, INK);
            circle(c, 9, -1, 2.8f, PAPER);
            line(INK, 2.4f);
            c.drawLine(-11, -12, 2, -8, ink);
            c.drawLine(-6, -13, -8, -9, ink);
            c.drawLine(-1, -12, -3, -8, ink);
            line(INK, 3);
            c.drawLine(-8, 11, 8, 11, ink);
            c.drawLine(-4, 11, -4, 17, ink);
            c.drawLine(4, 11, 4, 19, ink);
        } else {
            circle(c, 0, 0, 25, Color.BLACK);
            circle(c, 0, 0, 21, YELLOW);
            line(INK, 2);
            c.drawCircle(0, 0, 16, ink);
            star(c, 0, 0, 13, INK);
            line(PAPER, 3);
            box.set(-18, -18, 18, 18);
            c.drawArc(box, 203, 64, false, ink);
        }
        c.restore();
    }

    private void field(Canvas c) {
        c.save();
        c.translate(0, CENTER);
        circle(c, 0, 0, 364, INK);
        box.set(-326, -326, 326, 326);
        fill(PLUM);
        c.drawArc(box, -120, 60, true, ink);
        line(0x4de7cddd, 2);
        for (int i = 1; i <= 3; i++) c.drawCircle(0, 0, i * RANGE / 3, ink);
        c.drawLine(0, -324, 0, 324, ink);
        c.drawLine(-324, 0, 324, 0, ink);
        for (int i = 0; i < 72; i++) {
            line(i % 18 == 0 ? PAPER : i % 3 == 0 ? SOFT : 0x70e7cddd, i % 18 == 0 ? 6 : 3);
            c.drawLine(0, -351, 0, i % 18 == 0 ? -321 : i % 3 == 0 ? -337 : -345, ink);
            c.rotate(5);
        }
        box.set(-367, -367, 367, 367);
        line(PINK, 9);
        c.drawArc(box, -122, 64, false, ink);
        star(c, 0, -366, 20, PAPER);
        c.restore();
        float x = width / 2 - 213;
        mark(c, RadarModel.COIN, x, 261, 32, false);
        mark(c, RadarModel.ZOMBIE, x, 331, 32, false);
        float size = Math.min(46, 36 * fontScale);
        text(c, "Coins", x + 43, 273, size, 146, PAPER, body, Paint.Align.LEFT);
        text(c, "Zombies", x + 43, 343, size, 146, PAPER, body, Paint.Align.LEFT);
    }

    private String caption() {
        if (!title.isEmpty()) return title;
        switch (scene) {
            case STARTUP: return "Starting up";
            case MENU: return "Main menu";
            case PREPARING: return "Preparing game";
            case PAUSED: return "Paused";
            case SETTINGS: return "Frame settings";
            case EXIT: return "Leaving game";
            default: return "On standby";
        }
    }

    private String detail() {
        if (!hint.isEmpty()) return hint;
        switch (scene) {
            case STARTUP: return "Checking your installation";
            case MENU: return "Choose an option on the upper screen";
            case PREPARING: return "Keep the game storage connected";
            case PAUSED: return "Resume on the upper screen";
            case SETTINGS: return "Make your changes on the upper screen";
            case EXIT: return "Returning to the previous screen";
            default: return "Nearby contacts appear during play";
        }
    }

    private void gamepad(Canvas c) {
        path.rewind();
        path.moveTo(-106, -91);
        path.cubicTo(-170, -91, -171, 5, -187, 81);
        path.cubicTo(-194, 129, -141, 152, -110, 116);
        path.lineTo(-63, 60);
        path.lineTo(63, 60);
        path.lineTo(110, 116);
        path.cubicTo(141, 152, 194, 129, 187, 81);
        path.cubicTo(171, 5, 170, -91, 106, -91);
        path.close();
        line(INK, 30);
        c.drawPath(path, ink);
        fill(PAPER);
        c.drawPath(path, ink);
        line(INK, 27);
        c.drawLine(-116, -14, -54, -14, ink);
        c.drawLine(-85, -45, -85, 17, ink);
        circle(c, 66, 2, 24, INK);
        circle(c, 66, 2, 15, PINK);
        circle(c, 106, -34, 24, INK);
        circle(c, 106, -34, 15, YELLOW);
        line(CHERRY, 9);
        c.drawLine(-9, 29, 9, 29, ink);
    }

    private void arrow(Canvas c, float at, float size) {
        c.save();
        c.translate(0, at);
        c.scale(size, size);
        path.rewind();
        path.moveTo(0, -36);
        path.lineTo(27, 26);
        path.lineTo(0, 13);
        path.lineTo(-27, 26);
        path.close();
        line(INK, 15);
        c.drawPath(path, ink);
        line(PAPER, 5);
        c.drawPath(path, ink);
        fill(PAPER);
        c.drawPath(path, ink);
        c.restore();
    }

    private void illustration(Canvas c) {
        c.save();
        c.translate(0, -106);
        c.rotate(-8);
        float end = width * .6f;
        fill(CHERRY);
        c.drawRect(-end, -152, end, 142, ink);
        fill(PINK);
        c.drawRect(-end, -188, end, -164, ink);
        c.drawRect(-end, 154, end, 162, ink);
        for (int i = -7; i <= 6; i++) {
            float x = end;
            for (int j = 0; j < 17; j++) {
                x -= 23;
                float offset = (i & 1) * 11;
                float r = 2 + j * .38f;
                circle(c, x + offset, i * 21 + 5, r, 0x5b201620);
                circle(c, -x + offset, i * 21 + 5, r, 0x5b201620);
            }
        }
        circle(c, 0, 0, 222, INK);
        circle(c, 0, 0, 208, PINK);
        circle(c, 0, 0, 197, INK);
        star(c, 292, -118, 76, PAPER);
        star(c, 363, -70, 29, YELLOW);
        star(c, -292, 66, 63, YELLOW);
        switch (scene) {
            case MENU:
                c.scale(1.27f, 1.27f);
                c.translate(0, -19);
                gamepad(c);
                break;
            case PREPARING:
                circle(c, 0, 0, 153, PAPER);
                line(SOFT, 6);
                for (int r = 72; r < 142; r += 18) c.drawCircle(0, 0, r, ink);
                circle(c, 0, 0, 74, PINK);
                circle(c, 0, 0, 35, INK);
                star(c, -104, -55, 60, YELLOW);
                break;
            case PAUSED:
                fill(PAPER);
                c.drawRect(-88, -101, -25, 101, ink);
                c.drawRect(25, -101, 88, 101, ink);
                break;
            case SETTINGS:
                line(PAPER, 14);
                for (int i = -1; i <= 1; i++) {
                    c.drawLine(-103, i * 73, 103, i * 73, ink);
                    float cx = i == 0 ? 49 : -47 + i * 19;
                    circle(c, cx, i * 73, 31, INK);
                    circle(c, cx, i * 73, 24, i == 0 ? YELLOW : PINK);
                    line(PAPER, 14);
                }
                break;
            case EXIT:
                line(PAPER, 31);
                path.rewind();
                path.moveTo(-93, -40);
                path.lineTo(34, -40);
                path.cubicTo(143, -40, 143, 90, 34, 90);
                path.lineTo(-24, 90);
                c.drawPath(path, ink);
                c.drawLine(-95, -40, -30, -105, ink);
                c.drawLine(-95, -40, -30, 25, ink);
                break;
            case GAME:
                line(PLUM, 12);
                c.drawCircle(0, 0, 127, ink);
                c.drawCircle(0, 0, 91, ink);
                arrow(c, 0, 1.6f);
                break;
            default:
                box.set(-160, -177, 160, 188);
                symbol(c, box);
        }
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Color.BLACK);
        if (width == 0) return;
        c.save();
        c.translate(getPaddingLeft(), getPaddingTop());
        c.scale(unit, unit);
        c.translate(width / 2, height / 2);
        c.clipRect(-width / 2, -height / 2, width / 2, height / 2);
        float x = -width / 2 + 42, y = -height / 2 + 40;
        box.set(x, y, x + 347, y + 57);
        wordmark(c, box);
        if (live) {
            field(c);
        } else {
            illustration(c);
            text(c, caption().toUpperCase(Locale.ROOT), 0, 258, Math.min(119, 104 * fontScale),
                    width - 122, PAPER, heading, Paint.Align.CENTER);
            text(c, detail(), 0, 330, Math.min(55, 43 * fontScale), width - 122, SOFT, body,
                    Paint.Align.CENTER);
        }
        c.restore();
    }

    private int generation = -1;
    void generation(int value) {
        if (generation == value) return;
        generation = value;
        liveLayer.invalidate();
    }

    private void rates(Canvas c) {
        float x = width / 2 - 44, y = -height / 2 + 74;
        float size = Math.min(44, 36 * fontScale);
        if (generation >= 0) {
            text(c, FramePanel.stateTitle(generation), -x, y + 67, size, 316,
                    generation == 3 ? PINK : SOFT, body, Paint.Align.LEFT);
        }
        if (!showFps) return;
        text(c, "Game FPS", x - 112, y, size, 197, SOFT, body, Paint.Align.RIGHT);
        text(c, gameRate, x, y + 3, 57, 97, PAPER, heading, Paint.Align.RIGHT);
        if (extra == HIDDEN) return;
        text(c, "Generated", x - 112, y + 65, size, 197, SOFT, body, Paint.Align.RIGHT);
        text(c, extraRate, x, y + 68, 57, 97, YELLOW, heading, Paint.Align.RIGHT);
    }

    private final class LiveLayer extends View {
        LiveLayer(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            if (scene != ThorScreen.Scene.GAME || width == 0) return;
            c.save();
            c.scale(unit, unit);
            c.translate(width / 2, height / 2);
            rates(c);
            if (live && model != null) {
                float x = -width / 2 + 42;
                if (showHealth && model.showStrip && strip != null) {
                    float y = -height / 2 + 165;
                    box.set(x, y, x + 285, y + 57);
                    c.drawBitmap(strip, null, box, image);
                }
                if (model.showDial && gauge != null) {
                    box.set(x, 220, x + 207, 339.6f);
                    c.drawBitmap(gauge, null, box, image);
                }
                boolean close = false;
                for (int i = 0; i < model.n; i++) {
                    if (model.kind[i] == RadarModel.CANDY) continue;
                    if (model.x[i] * model.x[i] + model.y[i] * model.y[i] < .04f) close = true;
                }
                // A contact at zero distance should not erase the facing indicator.
                arrow(c, CENTER, close ? 1.73f : 1);
                for (int i = 0; i < model.n; i++) {
                    boolean group = model.area[i] > 56;
                    mark(c, model.kind[i], model.x[i] * RANGE, CENTER + model.y[i] * RANGE,
                            group ? 35 : 29, group);
                }
            }
            c.restore();
        }
    }
}
