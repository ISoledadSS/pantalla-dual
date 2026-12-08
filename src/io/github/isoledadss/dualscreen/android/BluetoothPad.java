// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.isoledadss.dualscreen.pad.HidGamepad;

/**
 * This phone as a Bluetooth gamepad: Android's HID Device profile (Android 9) with the same
 * report as the virtual gamepad of the controller mode. No debugging and no scrcpy server: the
 * main phone pairs with it like with any Bluetooth gamepad, so each phone that does this is one
 * more player.
 *
 * Android lets one app at a time act as a HID device, and only while it is on screen: when this
 * app leaves the screen the system unregisters it and the host sees the gamepad go away; {@link
 * #resume()} registers again and reconnects. The host is the one the stack remembers (its
 * "virtual cable"), so this class keeps no address of its own.
 *
 * Every call into the profile runs on one thread of its own; the state comes back through
 * {@link Listener} on the UI thread. Never created below {@link #MIN_SDK}.
 */
final class BluetoothPad {

    static final int MIN_SDK = 28;
    /** BluetoothProfile.HID_DEVICE, from Android 9 on. */
    private static final int HID_DEVICE = 19;

    static final int STARTING = 0;
    /** Registered, with no host yet: pair from the main phone. */
    static final int WAITING = 1;
    static final int CONNECTING = 2;
    static final int CONNECTED = 3;
    /** The host is known but gone: a press tries again, like a real gamepad. */
    static final int LOST = 4;
    /** The system unregistered this app because it left the screen; {@link #resume()} undoes it. */
    static final int PAUSED = 5;
    /** No HID Device profile on this phone. */
    static final int UNSUPPORTED = 6;
    /** Another app holds the profile. */
    static final int BUSY = 7;
    /** Registered, but the stack never confirmed it. */
    static final int FAILED = 8;
    static final int BLUETOOTH_OFF = 9;

    interface Listener {
        /** On the UI thread. {@code host}: the main phone's Bluetooth name, or null when there is none. */
        void onState(int state, String host);
    }

    private static final long PROXY_TIMEOUT_MS = 5000;
    private static final long REGISTER_TIMEOUT_MS = 5000;
    private static final long REGISTER_RETRY_MS = 600;
    private static final long CONNECT_TIMEOUT_MS = 12000;
    /**
     * At most one report this often (about 60 a second, a frame of a 60 Hz game), always the
     * newest state. More would not reach the game sooner, and on the main phone Bluetooth shares
     * the radio with a 2.4 GHz wifi: every report it does not have to receive is air time left
     * for the other link.
     */
    private static final long MIN_INTERVAL_MS = 16;
    /** The last state once more this long after it went: a report lost on the air would leave a button held. */
    private static final long REPEAT_MS = 60;
    /**
     * And then once a second while connected: idle for a few seconds, the stack drops the link into
     * a slow power-saving rhythm, and the next press would wait for it.
     */
    private static final long HEARTBEAT_MS = 1000;
    /** Between reconnections started by a press. */
    private static final long RECONNECT_GAP_MS = 4000;
    /** After a pairing made while waiting: the main phone usually connects first; if not, this side does. */
    private static final long PAIRED_CONNECT_DELAY_MS = 3000;

    private static final String SDP_NAME = "Pantalla Dual";
    private static final String SDP_DESCRIPTION = "Mando";
    private static final String SDP_PROVIDER = "Pantalla Dual";

    private final Context context;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("mando-bluetooth", Process.THREAD_PRIORITY_DISPLAY);
    private final Handler bt;
    private final BluetoothAdapter adapter;
    private final HostCallback callback = new HostCallback();
    private final AtomicInteger sent = new AtomicInteger();

    private final Object lock = new Object();
    /** Guarded by {@link #lock}: the newest state of the controls, and whether a flush is on its way. */
    private byte[] latest = HidGamepad.neutralReport();
    private boolean flushPending;

    private volatile boolean stopped;
    private volatile long lastSentAt;

    // Bluetooth thread only.
    private BluetoothHidDevice hid;
    private boolean registered;
    private boolean registering;
    private boolean retried;
    private BluetoothDevice host;
    /** The host the stack remembers, or the last one that connected. */
    private BluetoothDevice knownHost;
    /** What a connection in progress goes to. */
    private BluetoothDevice target;
    private BluetoothDevice justPaired;
    private long lastConnectAt = -RECONNECT_GAP_MS;
    private int state = -1;

    BluetoothPad(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.adapter = BluetoothAdapter.getDefaultAdapter();
        thread.start();
        bt = new Handler(thread.getLooper());
    }

    /** This phone's Bluetooth name, the one to look for on the main phone; null if unknown. */
    String localName() {
        try {
            return adapter != null ? adapter.getName() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    void start() {
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        Compat.registerPrivateReceiver(context, receiver, filter, null, bt); // system broadcasts only
        bt.post(new Runnable() {
            @Override
            public void run() {
                openProfile();
            }
        });
    }

    /** Back on screen: registers again if the system let go of this app meanwhile. */
    void resume() {
        bt.post(new Runnable() {
            @Override
            public void run() {
                if (!stopped && hid != null && !registered && !registering && state == PAUSED) {
                    register();
                }
            }
        });
    }

    /** A host the user picked from the paired devices: it becomes the one a press reconnects to. */
    void connect(final BluetoothDevice device) {
        bt.post(new Runnable() {
            @Override
            public void run() {
                if (stopped || device == null || device.equals(host) || hid == null || !registered) {
                    return;
                }
                knownHost = device;
                if (host == null) {
                    connectTo(device);
                    return;
                }
                // One host at a time: let go of this one first.
                try {
                    hid.disconnect(host);
                } catch (RuntimeException ignored) {
                    // already gone
                }
                host = null;
                bt.removeCallbacks(repeat);
                bt.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!stopped && host == null && device.equals(knownHost)) {
                            connectTo(device);
                        }
                    }
                }, 800);
            }
        });
    }

    /**
     * The newest state of the controls, from the UI thread. It goes out at most every
     * {@link #MIN_INTERVAL_MS}, always the newest one: older states waiting their turn are dropped.
     */
    void send(byte[] report) {
        synchronized (lock) {
            latest = report;
            if (flushPending) {
                return;
            }
            flushPending = true;
        }
        long wait = lastSentAt + MIN_INTERVAL_MS - SystemClock.uptimeMillis();
        bt.postDelayed(flush, Math.max(0L, wait));
    }

    /** Reports sent since the last call, for the statistics line. */
    int takeSentCount() {
        return sent.getAndSet(0);
    }

    /** Lets go of everything, unregisters (the host sees the gamepad leave) and ends the thread. */
    void stop() {
        stopped = true;
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
            // not registered
        }
        bt.post(new Runnable() {
            @Override
            public void run() {
                bt.removeCallbacksAndMessages(null);
                BluetoothHidDevice h = hid;
                BluetoothDevice d = host;
                hid = null;
                host = null;
                if (h != null) {
                    try {
                        if (d != null) {
                            h.sendReport(d, HidGamepad.BLUETOOTH_REPORT_ID, HidGamepad.neutralReport());
                        }
                        if (registered || registering) {
                            h.unregisterApp();
                        }
                    } catch (RuntimeException ignored) {
                        // the service is gone already
                    }
                    closeProxy(h);
                }
                registered = false;
                registering = false;
                thread.quitSafely();
            }
        });
    }

    // ------------------------------------------------------------------ profile and registration

    private void openProfile() {
        if (stopped) {
            return;
        }
        setState(STARTING);
        boolean asked;
        try {
            asked = adapter != null && adapter.getProfileProxy(context, profileListener, HID_DEVICE);
        } catch (RuntimeException e) {
            asked = false;
        }
        if (!asked) {
            setState(UNSUPPORTED);
            return;
        }
        // Where the manufacturer left the profile out, the request is taken and never answered.
        bt.postDelayed(proxyTimeout, PROXY_TIMEOUT_MS);
    }

    private final Runnable proxyTimeout = new Runnable() {
        @Override
        public void run() {
            if (!stopped && hid == null) {
                setState(UNSUPPORTED);
            }
        }
    };

    /** Called on the main thread. */
    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, final BluetoothProfile proxy) {
            boolean posted = !stopped && bt.post(new Runnable() {
                @Override
                public void run() {
                    bt.removeCallbacks(proxyTimeout);
                    if (stopped || !(proxy instanceof BluetoothHidDevice)) {
                        closeProxy(proxy);
                        return;
                    }
                    hid = (BluetoothHidDevice) proxy;
                    register();
                }
            });
            if (!posted) {
                closeProxy(proxy); // stopped before the profile answered
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            bt.post(new Runnable() {
                @Override
                public void run() {
                    if (stopped || hid == null) {
                        return;
                    }
                    hid = null;
                    host = null;
                    registered = false;
                    registering = false;
                    setState(BLUETOOTH_OFF); // Bluetooth turned off, or its service restarted
                }
            });
        }
    };

    private void register() {
        if (stopped || hid == null || registered || registering) {
            return;
        }
        registering = true;
        retried = false;
        if (callRegister()) {
            bt.postDelayed(registerTimeout, REGISTER_TIMEOUT_MS);
            return;
        }
        // Refused: either another app holds the profile, or this app still does from a session that
        // did not end cleanly. Only the holder can unregister, so this is harmless in the first case.
        try {
            hid.unregisterApp();
        } catch (RuntimeException ignored) {
            // not ours
        }
        retried = true;
        bt.postDelayed(registerRetry, REGISTER_RETRY_MS);
    }

    private final Runnable registerRetry = new Runnable() {
        @Override
        public void run() {
            if (stopped || hid == null || registered) {
                return;
            }
            if (callRegister()) {
                bt.postDelayed(registerTimeout, REGISTER_TIMEOUT_MS);
            } else {
                registering = false;
                setState(BUSY);
            }
        }
    };

    private final Runnable registerTimeout = new Runnable() {
        @Override
        public void run() {
            if (!stopped && registering && !registered) {
                registering = false;
                setState(FAILED);
            }
        }
    };

    private boolean callRegister() {
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(SDP_NAME, SDP_DESCRIPTION,
                SDP_PROVIDER, (byte) (BluetoothHidDevice.SUBCLASS1_NONE | BluetoothHidDevice.SUBCLASS2_GAMEPAD),
                HidGamepad.bluetoothDescriptor());
        try {
            // Default QoS both ways (null); callbacks on this thread.
            return hid.registerApp(sdp, null, null, onBluetoothThread, callback);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private final Executor onBluetoothThread = new Executor() {
        @Override
        public void execute(Runnable command) {
            bt.post(command);
        }
    };

    private void closeProxy(BluetoothProfile proxy) {
        try {
            if (adapter != null) {
                adapter.closeProfileProxy(HID_DEVICE, proxy);
            }
        } catch (RuntimeException ignored) {
            // already closed
        }
    }

    // ------------------------------------------------------------------ connection

    private void connectTo(BluetoothDevice device) {
        if (hid == null || !registered) {
            return;
        }
        lastConnectAt = SystemClock.uptimeMillis();
        target = device;
        setState(CONNECTING);
        boolean asked;
        try {
            asked = hid.connect(device);
        } catch (RuntimeException e) {
            asked = false;
        }
        if (!asked) {
            connectFailed(device);
            return;
        }
        bt.removeCallbacks(connectTimeout);
        bt.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
    }

    private final Runnable connectTimeout = new Runnable() {
        @Override
        public void run() {
            if (!stopped && host == null && state == CONNECTING) {
                connectFailed(target);
            }
        }
    };

    private void connectFailed(BluetoothDevice device) {
        bt.removeCallbacks(connectTimeout);
        target = null;
        if (host != null) {
            setState(CONNECTED);
        } else {
            setState(knownHost != null ? LOST : WAITING);
        }
    }

    private void hostConnected(BluetoothDevice device) {
        bt.removeCallbacks(connectTimeout);
        bt.removeCallbacks(connectJustPaired);
        host = device;
        knownHost = device;
        target = null;
        setState(CONNECTED);
        deliver(currentReport(), false); // whatever is held right now
        bt.removeCallbacks(repeat);
        bt.postDelayed(repeat, HEARTBEAT_MS);
    }

    /** A press while the host is away reconnects to it, as a real gamepad does when woken. */
    private void reconnect() {
        if (knownHost == null || !registered || state == CONNECTING
                || SystemClock.uptimeMillis() - lastConnectAt < RECONNECT_GAP_MS) {
            return;
        }
        connectTo(knownHost);
    }

    private final Runnable connectJustPaired = new Runnable() {
        @Override
        public void run() {
            BluetoothDevice d = justPaired;
            justPaired = null;
            if (!stopped && d != null && host == null && state == WAITING && hid != null
                    && hid.getConnectionState(d) == BluetoothProfile.STATE_DISCONNECTED) {
                connectTo(d);
            }
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (stopped) {
                return;
            }
            String action = intent.getAction();
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int s = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) {
                    host = null;
                    registered = false;
                    registering = false;
                    setState(BLUETOOTH_OFF);
                }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                if (device == null) {
                    return;
                }
                if (bond == BluetoothDevice.BOND_BONDED && state == WAITING) {
                    justPaired = device;
                    bt.removeCallbacks(connectJustPaired);
                    bt.postDelayed(connectJustPaired, PAIRED_CONNECT_DELAY_MS);
                } else if (bond == BluetoothDevice.BOND_NONE && device.equals(knownHost)) {
                    knownHost = null; // unpaired on either side: start over
                    if (state == LOST) {
                        setState(WAITING);
                    }
                }
            }
        }
    };

    private final class HostCallback extends BluetoothHidDevice.Callback {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            if (stopped) {
                return;
            }
            if (!isRegistered) {
                if (registering && retried) {
                    return; // the stale registration being cleared; the retry follows
                }
                boolean was = registered;
                boolean trying = registering;
                registered = false;
                registering = false;
                host = null;
                bt.removeCallbacks(repeat);
                bt.removeCallbacks(registerTimeout);
                if (was) {
                    setState(PAUSED); // this app left the screen, most likely
                } else if (trying) {
                    setState(FAILED);
                }
                return;
            }
            bt.removeCallbacks(registerTimeout);
            bt.removeCallbacks(registerRetry);
            // A fresh registration, or the stack telling which host is plugged now (after an unplug, say).
            boolean fresh = !registered;
            registering = false;
            registered = true;
            if (pluggedDevice != null || !fresh) {
                knownHost = pluggedDevice;
            }
            BluetoothDevice connected = firstConnected();
            if (connected != null) {
                hostConnected(connected);
            } else if (fresh && knownHost != null) {
                connectTo(knownHost);
            } else if (host == null && state != CONNECTING) {
                setState(knownHost != null ? LOST : WAITING);
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int s) {
            if (stopped || device == null) {
                return;
            }
            if (s == BluetoothProfile.STATE_CONNECTED) {
                hostConnected(device);
            } else if (s == BluetoothProfile.STATE_CONNECTING && host == null && state != CONNECTING) {
                target = device; // the main phone, right after pairing
                setState(CONNECTING);
            } else if (s == BluetoothProfile.STATE_DISCONNECTED) {
                if (device.equals(host)) {
                    host = null;
                    bt.removeCallbacks(repeat);
                    setState(LOST);
                } else if (host == null && device.equals(target)) {
                    connectFailed(device);
                }
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            BluetoothHidDevice h = hid;
            if (stopped || h == null) {
                return;
            }
            try {
                if (type != BluetoothHidDevice.REPORT_TYPE_INPUT) {
                    h.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ);
                } else if (id != 0 && id != HidGamepad.BLUETOOTH_REPORT_ID) {
                    h.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
                } else {
                    byte[] report = currentReport();
                    // The buffer size counts the report id byte.
                    if (bufferSize > 0 && report.length + 1 > bufferSize) {
                        report = Arrays.copyOf(report, Math.max(0, bufferSize - 1));
                    }
                    h.replyReport(device, type, (byte) HidGamepad.BLUETOOTH_REPORT_ID, report);
                }
            } catch (RuntimeException ignored) {
                // the host left meanwhile
            }
        }

        @Override
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            // Nothing can be set on this gamepad (no LEDs, no rumble): acknowledged and ignored.
            BluetoothHidDevice h = hid;
            if (!stopped && h != null) {
                try {
                    h.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS);
                } catch (RuntimeException ignored) {
                    // the host left meanwhile
                }
            }
        }

        @Override
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            // Report protocol only: boot protocol is for keyboards and mice.
        }

        @Override
        public void onInterruptData(BluetoothDevice device, byte reportId, byte[] data) {
            // No output reports: whatever the host sends is not read.
        }

        @Override
        public void onVirtualCableUnplug(BluetoothDevice device) {
            if (stopped) {
                return;
            }
            // The host removed this gamepad: forget it, and pair again from scratch.
            if (device == null || device.equals(knownHost)) {
                knownHost = null;
            }
            if (device == null || device.equals(host)) {
                host = null;
                bt.removeCallbacks(repeat);
            }
            setState(WAITING);
        }
    }

    private BluetoothDevice firstConnected() {
        try {
            List<BluetoothDevice> connected = hid.getConnectedDevices();
            return connected != null && !connected.isEmpty() ? connected.get(0) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ reports

    private byte[] currentReport() {
        synchronized (lock) {
            return latest;
        }
    }

    private final Runnable flush = new Runnable() {
        @Override
        public void run() {
            byte[] report;
            synchronized (lock) {
                report = latest;
                flushPending = false;
            }
            if (stopped) {
                return;
            }
            deliver(report, true);
            bt.removeCallbacks(repeat);
            bt.postDelayed(repeat, REPEAT_MS);
        }
    };

    /** The newest state again: {@link #REPEAT_MS} after a change, then every {@link #HEARTBEAT_MS}. */
    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            if (stopped || host == null) {
                return;
            }
            if (SystemClock.uptimeMillis() - lastSentAt >= REPEAT_MS) {
                deliver(currentReport(), false);
            }
            bt.postDelayed(this, HEARTBEAT_MS);
        }
    };

    /** {@code wake}: a press, which reconnects to a host that went away. */
    private void deliver(byte[] report, boolean wake) {
        BluetoothHidDevice h = hid;
        BluetoothDevice d = host;
        if (h == null || d == null || !registered) {
            if (wake && h != null) {
                reconnect();
            }
            return;
        }
        lastSentAt = SystemClock.uptimeMillis();
        try {
            if (h.sendReport(d, HidGamepad.BLUETOOTH_REPORT_ID, report)) {
                sent.incrementAndGet();
            }
        } catch (RuntimeException ignored) {
            // the profile went away: its callbacks say so
        }
    }

    // ------------------------------------------------------------------ state

    private void setState(final int s) {
        BluetoothDevice about = s == CONNECTING ? target : s == CONNECTED ? host : knownHost;
        if (s == state && s != CONNECTING) {
            return;
        }
        state = s;
        final String name = nameOf(about);
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!stopped) {
                    listener.onState(s, name);
                }
            }
        });
    }

    private static String nameOf(BluetoothDevice device) {
        if (device == null) {
            return null;
        }
        try {
            String name = device.getName();
            return name == null || name.trim().isEmpty() ? null : name.trim();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
