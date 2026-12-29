package io.candy.fableport;

import static org.junit.Assert.*;
import static android.view.KeyEvent.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

/** Exercise actual controls, their bounds and their painting in a UI-only activity. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class FramePanelHarness {
    private ActivityController<Activity> owner;
    @Before public void setup() {
        owner = Robolectric.buildActivity(Activity.class).setup();
        RadarHarness.assets(owner.get());
    }

    @After public void finish() {
        if (owner != null) owner.pause().stop().destroy();
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }
    private static void tick(int ms) { shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS); }

    final class Session implements FramePanel.Host {
        final FramePanel panel;
        int[] accepted;
        int edits, repairs, guard = 3, state, counters;
        int w = 1280, h = 720;
        boolean failChange, failRepair;

        Session(boolean supported, int source, boolean on) {
            state = supported && on ? 3 : 0;
            panel = new FramePanel(owner.get(), this, supported, source, on);
            assertFalse(panel.open());
            owner.get().setContentView(panel);
            panel.showPanel();
            idle();
            assertTrue(panel.open());
        }

        public boolean change(int on, int fps, int pace, int history, int lead, int flow, int quality) {
            edits++;
            if (failChange) return false;
            accepted = new int[] {on, fps, pace, history, lead, flow, quality};
            state = on == 1 ? 3 : 0;
            return true;
        }
        public int status() { return state; }
        public long originals() { counters++; return 0; }
        public long midpoints() { counters++; return 0; }
        public int repair(int request) {
            if (request < 0) return guard;
            repairs++;
            if (failRepair || (guard & 1) == 0) return 0;
            guard = 1 | (request << 1);
            return 1;
        }
        public void dismiss() { panel.closePanel(); }
        void expect(int... values) { assertArrayEquals(Arrays.toString(accepted), values, accepted); }

        void layout() {
            panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, w, h);
        }

        void shot(String name, int width, int height) throws IOException {
            w = width;
            h = height;
            layout();
            Bitmap pixels = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            try {
                Canvas c = new Canvas(pixels);
                c.drawColor(0xff504653);
                panel.draw(c);
                int n = 0;
                for (int i = 0; i < panel.getChildCount(); i++) {
                    View child = panel.getChildAt(i);
                    if (child.getVisibility() != View.VISIBLE) continue;
                    n++;
                    assertNotNull(child.getContentDescription());
                    assertTrue(child.getLeft() >= 0 && child.getRight() <= w);
                    assertTrue(child.getTop() >= 0 && child.getBottom() <= h);
                    int minimum = Math.round(48 * panel.getResources().getDisplayMetrics().density);
                    assertTrue("Small touch target " + child.getContentDescription(),
                            child.getHeight() >= minimum && child.getWidth() >= minimum);
                    boolean painted = false;
                    int color = pixels.getPixel(child.getLeft(), child.getTop());
                    for (int y = child.getTop(); y < child.getBottom() && !painted; y += 2) {
                        for (int x = child.getLeft(); x < child.getRight(); x += 2) {
                            if (pixels.getPixel(x, y) != color) {
                                painted = true;
                                break;
                            }
                        }
                    }
                    assertTrue("Empty control " + child.getContentDescription(), painted);
                }
                assertEquals("Two tabs, nine choices, three actions", 14, n);
                File image = new File(System.getProperty("fixture.out"), name + "-" + w + "x" + h + ".png");
                try (FileOutputStream out = new FileOutputStream(image)) {
                    assertTrue(pixels.compress(Bitmap.CompressFormat.PNG, 100, out));
                }
            } finally {
                pixels.recycle();
            }
        }

        View control(String description) {
            layout();
            for (int i = 0; i < panel.getChildCount(); i++) {
                View v = panel.getChildAt(i);
                if (v.getVisibility() == View.VISIBLE && description.contentEquals(v.getContentDescription())) return v;
            }
            throw new AssertionError("Missing " + description);
        }
        void event(int type, float x, float y) {
            MotionEvent e = MotionEvent.obtain(1, 2, type, x, y, 0);
            try { assertTrue(panel.dispatchTouchEvent(e)); }
            finally { e.recycle(); }
        }
        void tap(String description) {
            View item = control(description);
            assertTrue("Disabled " + description, item.isEnabled());
            float x = (item.getLeft() + item.getRight()) * .5f;
            float y = (item.getTop() + item.getBottom()) * .5f;
            event(MotionEvent.ACTION_DOWN, x, y);
            event(MotionEvent.ACTION_UP, x, y);
            tick(105);
        }
        void description(String part) {
            assertTrue(panel.getContentDescription().toString(), panel.getContentDescription().toString().contains(part));
        }
    }

    @Test public void controlsMatchPixelsAndPassIndependentOptions() throws Exception {
        for (int width : new int[]{960, 1280, 1920}) {
            int height = width * 9 / 16;
            Session s = new Session(true, 30, true);
            s.shot("panel", width, height);
            for (String name : new String[]{"Game FPS, 30","LSFG 2×, On","Pacing, Synced","Present lead, 25 ms"}) {
                assertTrue(name, s.control(name).isSelected());
            }
            s.tap("Motion settings");
            s.shot("panel-motion", width, height);
            for (String name : new String[]{"Flow scale, 100%","Motion, Quality","History, Normal","Trail guard, On"}) {
                assertTrue(name, s.control(name).isSelected());
            }
            s.tap("Trail guard, Off");
            s.description("Trail guard, Off");
            s.tap("Flow scale, 75%");
            s.tap("Motion, Performance");
            s.tap("History, Strict");
            s.tap("Output settings");
            s.tap("Present lead, 16.7 ms");
            s.tap("Pacing, Low latency");
            assertFalse(s.control("Present lead, 8.3 ms").isEnabled());
            assertEquals(0, s.edits);
            assertEquals(0, s.repairs);
            s.tap("Apply frame settings");
            assertFalse(s.panel.open());
            s.expect(1, 30, 1, 1, 2, 75, 0);
            assertEquals(1, s.edits);
            assertEquals(1, s.repairs);
            assertEquals(1, s.guard);
            s.panel.showPanel();
            s.tap("Game FPS, 60");
            s.tap("LSFG 2×, Off");
            assertFalse(s.control("Pacing, Synced").isEnabled());
            s.tap("Apply frame settings");
            s.expect(0, 60, 1, 1, 2, 75, 0);
            s.panel.showPanel();
            s.shot("panel-native", width, height);
            s.tap("Cancel changes");
            assertFalse(s.panel.open());
        }
    }

    @Test public void padAndDefaultsPreserveDraftUntilApply() {
        Session s = new Session(true, 60, false);
        s.panel.closePanel();
        s.panel.configure(1, 1, 1, 50, 0);
        s.guard = 1;
        s.panel.showPanel();
        s.panel.key(KEYCODE_DPAD_UP);
        s.description("Trail guard, Off");
        s.panel.key(KEYCODE_BUTTON_A);
        s.description("Trail guard, Off");
        s.panel.key(KEYCODE_DPAD_DOWN);
        s.description("Game FPS, 60");
        s.panel.key(KEYCODE_BUTTON_X);
        s.description("Game FPS, 30");
        s.panel.key(KEYCODE_BUTTON_B);
        assertFalse(s.panel.open());
        assertEquals(0, s.edits);
        assertEquals(0, s.repairs);
        s.panel.showPanel();
        s.description("Game FPS, 60");
        assertTrue(s.control("Pacing, Low latency").isSelected());
        s.panel.key(KEYCODE_BUTTON_R1);
        s.description("Flow scale, 50%");
        assertTrue(s.control("History, Strict").isSelected());
        s.panel.key(KEYCODE_BUTTON_L1);
        s.panel.key(KEYCODE_BUTTON_X);
        s.panel.key(KEYCODE_BUTTON_START);
        assertFalse(s.panel.open());
        s.expect(1, 30, 0, 0, 3, 100, 1);
        assertEquals(3, s.guard);
        s.panel.showPanel();
        s.panel.key(KEYCODE_DPAD_UP);
        s.description("Trail guard, On");
        s.panel.key(KEYCODE_BACK);
        assertFalse(s.panel.open());
    }

    @Test public void failedApplyRevertsGuardAndDoesNotChangeSource() {
        Session s = new Session(true, 30, true);
        s.panel.key(KEYCODE_DPAD_UP);
        s.panel.key(KEYCODE_DPAD_LEFT);
        s.panel.key(KEYCODE_DPAD_DOWN);
        s.panel.key(KEYCODE_DPAD_RIGHT);
        s.failRepair = true;
        s.panel.key(KEYCODE_BUTTON_START);
        assertTrue(s.panel.open());
        assertEquals(0, s.edits);
        assertEquals(1, s.repairs);
        s.failRepair = false;
        s.failChange = true;
        s.panel.key(KEYCODE_BUTTON_START);
        assertTrue(s.panel.open());
        assertEquals(1, s.edits);
        assertEquals(3, s.repairs);
        assertEquals(3, s.guard);
        s.panel.key(KEYCODE_BUTTON_B);
        s.panel.showPanel();
        s.description("Game FPS, 30");
        s.panel.key(KEYCODE_DPAD_UP);
        s.description("Trail guard, On");
    }

    @Test public void unsupportedAndCancelledTouchesNeverActivateTheEffect() throws Exception {
        Session s = new Session(false, 60, true);
        assertFalse(s.panel.generating());
        s.panel.key(KEYCODE_DPAD_DOWN);
        s.shot("panel-missing", 1280, 720);
        assertFalse(s.control("LSFG 2×, On").isEnabled());
        s.panel.key(KEYCODE_BUTTON_A);
        s.description("LSFG 2×, Off");
        s.panel.key(KEYCODE_BUTTON_START);
        assertEquals(0, s.edits);
        assertEquals(0, s.repairs);
        Session t = new Session(true, 30, true);
        t.panel.closePanel();
        t.guard = 4;
        t.state = 7;
        t.panel.showPanel();
        t.panel.key(KEYCODE_DPAD_UP);
        t.shot("panel-fallback", 1280, 720);
        assertFalse(t.control("Trail guard, On").isEnabled());
        t.panel.key(KEYCODE_BUTTON_L1);
        View item = t.control("Game FPS, 60");
        float x = item.getLeft() + 15, y = item.getTop() + 15;
        t.event(MotionEvent.ACTION_DOWN, x, y);
        t.event(MotionEvent.ACTION_CANCEL, x, y);
        t.event(MotionEvent.ACTION_DOWN, x, y);
        t.event(MotionEvent.ACTION_MOVE, x, item.getBottom() + 12);
        t.event(MotionEvent.ACTION_UP, x, y);
        idle();
        t.description("Game FPS, 30");
        assertEquals(0, t.edits);
        t.event(MotionEvent.ACTION_DOWN, 1, y);
        t.event(MotionEvent.ACTION_UP, 1, y);
        assertFalse(t.panel.open());
    }

    @Test public void countersStopWhenHiddenAndClosed() throws Exception {
        Session s = new Session(true, 30, true);
        String enabled = s.panel.createAccessibilityNodeInfo().getStateDescription().toString();
        assertTrue(enabled.contains("60 FPS target") && enabled.contains("Submitted"));
        s.panel.setFps(false);
        assertFalse(s.panel.createAccessibilityNodeInfo().getStateDescription().toString().contains("Submitted"));
        s.shot("panel-no-fps", 1280, 720);
        int reads = s.counters;
        tick(3300);
        assertEquals(reads, s.counters);
        s.panel.setFps(true);
        assertEquals(reads + 2, s.counters);
        tick(1100);
        assertTrue(s.counters >= reads + 4);
        s.panel.closePanel();
        reads = s.counters;
        tick(2200);
        assertEquals(reads, s.counters);
    }

    @Test public void heldStickRequiresNeutralBeforeRepeating() {
        Session s = new Session(true, 30, true);
        for (float y : new float[] { .83f, .86f, .87f, .56f, .79f }) {
            MotionEvent move = MotionEvent.obtain(1, 2, MotionEvent.ACTION_MOVE, 0, y, 0);
            s.panel.motion(move);
            move.recycle();
        }
        s.description("LSFG 2×, On");
        for (float y : new float[] { 0, .95f }) {
            MotionEvent move = MotionEvent.obtain(1, 2, MotionEvent.ACTION_MOVE, 0, y, 0);
            s.panel.motion(move);
            move.recycle();
        }
        s.description("Pacing, Synced");
        s.panel.key(KEYCODE_ESCAPE);
        assertFalse(s.panel.open());
        assertEquals(0, s.edits);
        assertEquals(0, s.repairs);
    }

    @Test @Config(qualifiers="w640dp-h360dp-land-xhdpi")
    public void compactDensityAndReadyTransition() throws Exception {
        Session s = new Session(true, 30, true);
        s.panel.closePanel();
        s.guard = 0;
        s.panel.showPanel();
        s.panel.key(KEYCODE_DPAD_UP);
        s.description("Trail guard, Unavailable");
        s.panel.key(KEYCODE_BUTTON_A);
        assertEquals(0, s.repairs);
        s.guard = 1;
        tick(1100);
        s.description("Trail guard, Off");
        s.panel.key(KEYCODE_BUTTON_A);
        s.description("Trail guard, On");
        s.guard = 0;
        s.panel.key(KEYCODE_BUTTON_START);
        assertEquals(0, s.repairs);
        assertTrue(s.panel.open());
        s.panel.closePanel();
        s.guard = 3;
        s.panel.showPanel();
        s.shot("panel-compact", 1280, 720);
        s.tap("Cancel changes");
    }

    @Test public void meterRejectsPartialStaleOrResetWindows() {
        assertEquals(30, FramePanel.rate(30, 1000));
        assertEquals(29, FramePanel.rate(36, 1250));
        assertEquals(-1, FramePanel.rate(30, 500));
        assertEquals(-1, FramePanel.rate(60, 2501));
        assertEquals(-1, FramePanel.rate(-1, 1200));
        assertEquals(-1, FramePanel.rate(Long.MAX_VALUE, 1200));
    }
}
