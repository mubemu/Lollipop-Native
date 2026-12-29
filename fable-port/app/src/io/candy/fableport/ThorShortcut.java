package io.candy.fableport;

import android.os.Build;
import android.view.InputDevice;
import android.view.KeyEvent;

/** One instance per focused game activity. No global listener or device changes. */
final class ThorShortcut {
    enum Route { RETURN, RETURN_R1, MODE_IF_DELIVERED }
    static final int PASS = 0, CONSUME = 1, TOGGLE = 2;
    private final Route route;
    private int primary = -1, secondary = -1;
    private long primaryStart, secondaryStart;
    private boolean armed, pair;

    ThorShortcut(Route route) {
        if (route == null) throw new IllegalArgumentException("Missing shortcut");
        this.route = route;
    }

    // Keep ownership of a consumed down until its matching up, even after
    // cancellation. A press interrupted by a focus loss may never toggle.
    void cancel() { armed = pair = false; }

    private static boolean controller(InputDevice device) {
        return device != null && !device.isVirtual()
            && device.getVendorId() == 0x2020 && device.getProductId() == 0x0112
            && (device.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || device.supportsSource(InputDevice.SOURCE_JOYSTICK))
            && "AYN Thor".equals(Build.MODEL) && "kalama".equals(Build.BOARD);
    }

    int dispatch(KeyEvent event, boolean ready) {
        final int key = event.getKeyCode();
        final boolean first = route == Route.MODE_IF_DELIVERED
            ? key == KeyEvent.KEYCODE_BUTTON_MODE && event.getScanCode() == 0x13c
            : key == KeyEvent.KEYCODE_BACK && event.getScanCode() == 0x9e;
        final boolean second = route == Route.RETURN_R1
            && key == KeyEvent.KEYCODE_BUTTON_R1 && event.getScanCode() == 0x137;
        if (!first && !second) return PASS;
        if ((event.getFlags() & (KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_VIRTUAL_HARD_KEY
                | KeyEvent.FLAG_FALLBACK)) != 0) return PASS;
        final int action = event.getAction(), id = event.getDeviceId();
        if ((action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) || id < 0)
            return PASS;
        // Android downTime can change when another key is pressed. Capture
        // by device and physical key and compare monotonic event time only.
        final long when = event.getEventTime();
        final boolean owned = first ? primary == id && primaryStart <= when
                                    : secondary == id && secondaryStart <= when;
        if (action == KeyEvent.ACTION_UP) {
            if (!owned) return PASS;
            final boolean valid = ready && !event.isCanceled() && controller(event.getDevice());
            final boolean toggle;
            if (first) {
                toggle = route != Route.RETURN_R1 && armed;
                if (!valid) pair = false;
                primary = -1;
                armed = false;
            } else {
                toggle = pair;
                secondary = -1;
                pair = false;
            }
            return valid && toggle ? TOGGLE : CONSUME;
        }
        if (owned && (event.getRepeatCount() != 0
                || when == (first ? primaryStart : secondaryStart))) {
            if (!ready || event.isCanceled()) cancel();
            return CONSUME;
        }
        if (!ready || event.isCanceled() || event.getRepeatCount() != 0
                || !controller(event.getDevice())) return PASS;
        if (first) {
            primary = id;
            primaryStart = when;
            armed = true;
            pair = false;
        } else {
            if (primary != id || !armed || when < primaryStart) return PASS;
            secondary = id;
            secondaryStart = when;
            pair = true;
            armed = false;
        }
        return CONSUME;
    }
}
