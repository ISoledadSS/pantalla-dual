// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.input.InputManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.AdbServices;
import io.github.isoledadss.dualscreen.adb.MdnsBrowser;
import io.github.isoledadss.dualscreen.adb.AdbTransport;
import io.github.isoledadss.dualscreen.adb.SocketTransport;
import io.github.isoledadss.dualscreen.pad.HidGamepad;
import io.github.isoledadss.dualscreen.pad.PadCustom;
import io.github.isoledadss.dualscreen.pad.PadLayout;
import io.github.isoledadss.dualscreen.pad.PhysicalPad;
import io.github.isoledadss.dualscreen.scrcpy.AppListParser;
import io.github.isoledadss.dualscreen.scrcpy.ControlMessages;
import io.github.isoledadss.dualscreen.scrcpy.Controller;
import io.github.isoledadss.dualscreen.scrcpy.DeviceInfo;
import io.github.isoledadss.dualscreen.scrcpy.ScrcpySession;
import io.github.isoledadss.dualscreen.scrcpy.VideoPacketReader;
import io.github.isoledadss.dualscreen.scrcpy.Wireless;
import io.github.isoledadss.dualscreen.update.UpdateInfo;
import io.github.isoledadss.dualscreen.video.BlackBorders;

/**
 * Single screen app: a setup page, then a full-screen view of the main phone's virtual display, or,
 * in controller mode, a full-screen gamepad for the main phone. Everything that touches USB or the
 * network runs off the UI thread; results come back through {@link #ui}.
 */
public final class MainActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "io.github.isoledadss.dualscreen.USB_PERMISSION";
    private static final int REQUEST_PICK_SERVER = 1;
    private static final int REQUEST_ENABLE_BLUETOOTH = 2;
    private static final int REQUEST_VISIBLE = 3;
    private static final int REQUEST_NEARBY = 4;
    /**
     * Android 12 and newer ask for these at run time ("Nearby devices"): CONNECT to act as the
     * gamepad, ADVERTISE to become visible for pairing. One prompt covers both.
     */
    private static final String[] NEARBY_PERMISSIONS = {
            "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_ADVERTISE"};
    /** How long this phone stays visible to the main phone's search, when asked. */
    private static final int VISIBLE_SECONDS = 120;
    /** What to do once the USB permission arrives. */
    private static final int ACTION_EXTENDED = 0;
    private static final int ACTION_EMULATOR = 1;
    private static final int ACTION_PREPARE_WIRELESS = 2;
    private static final int ACTION_STOP_WIRELESS = 3;
    private static final int ACTION_CONTROLLER = 4;

    /** The modes on the first page. */
    static final int MODE_EXTENDED = 0;
    static final int MODE_EMULATOR = 1;
    static final int MODE_CONTROLLER = 2;
    /** Controller mode over Bluetooth: no debugging, no server, one more player per phone. */
    static final int MODE_BLUETOOTH = 3;

    /**
     * Controller mode over wifi: with no video going the other way, the main phone's wifi would doze
     * between presses and hold the next one back until it wakes. A repeat of the last report this
     * often keeps both radios awake; a repeated report changes nothing on the main phone.
     */
    private static final long HEARTBEAT_MS = 40;

    /** Dark surfaces over the video during a session. */
    // The session is always dark: the same surfaces as the dark theme of the first page.
    private static final int SESSION_SURFACE = Color.argb(245, 20, 22, 25);
    private static final int SESSION_LINE = Color.rgb(41, 45, 50);
    private static final int SESSION_ACCENT = Color.rgb(138, 181, 255);
    private static final int SESSION_ERROR = Color.rgb(255, 107, 92);
    private static final int SESSION_TEXT2 = Color.rgb(184, 191, 204);

    static final String PREFS = "ajustes";
    static final String PREF_PAD = "controles";
    static final String PREF_VIBRATE = "vibrar";
    /** Layout of the emulator mode's controls: 3DS or DS. */
    static final String PREF_STYLE = "diseno";
    /**
     * Shape of the emulator's screen when there are no on-screen controls (a gamepad on this phone,
     * or the controls turned off). Automatic keeps the old behaviour: 4:3 with a gamepad, the
     * whole screen without one.
     */
    static final String PREF_SCREEN_SHAPE = "forma_pantalla";
    static final int SHAPE_AUTO = 0;
    /** 4:3 like the 3DS/DS bottom screen, as tall as this screen, with bars at the sides. */
    static final int SHAPE_4_3 = 1;
    /** The same 4:3 screen, stretched over this whole screen. */
    static final int SHAPE_4_3_STRETCHED = 2;
    /** The virtual screen takes this screen's own shape (16:9, 20:9...). */
    static final int SHAPE_FULL = 3;
    /**
     * 16:9, always 1920x1080 like a Full HD monitor, whatever this screen: the size that apps made
     * for a TV or a monitor as their second screen expect.
     */
    static final int SHAPE_16_9 = 4;
    static final int WIDE_WIDTH = 1920;
    static final int WIDE_HEIGHT = 1080;
    /** The same 16:9 screen, stretched over this whole screen. */
    static final int SHAPE_16_9_STRETCHED = 5;
    static final int[] SHAPES = {SHAPE_AUTO, SHAPE_4_3, SHAPE_4_3_STRETCHED, SHAPE_16_9, SHAPE_16_9_STRETCHED,
            SHAPE_FULL};
    static final String[] SHAPE_NAMES = {"Automática", "4:3", "4:3 estirada", "16:9", "16:9 estirada", "Completa"};
    static final String[] SHAPE_CHOICES = {
            "Automática: 4:3 con un mando físico, completa sin él",
            "4:3, como la de abajo de 3DS y DS",
            "4:3 estirada a toda la pantalla",
            "16:9 en 1920x1080, como una pantalla Full HD",
            "16:9 estirada a toda la pantalla",
            "Completa, con la forma de esta pantalla"};
    /** Orientation of the extended screen: portrait, as it always was, or landscape. */
    static final String PREF_EXTENDED_ORIENTATION = "orientacion_extendida";
    static final int EXTENDED_PORTRAIT = 0;
    static final int EXTENDED_LANDSCAPE = 1;
    /** Layout of the controller mode: Switch, PSP, N64 or PS1/PS2. */
    static final String PREF_CONTROLLER_STYLE = "diseno_mando";
    static final String PREF_STATS = "estadisticas";
    static final String PREF_LAST_MODEL = "ultimo_modelo";

    private Handler ui;
    private UsbManager usbManager;
    private SharedPreferences prefs;

    // Setup page
    private HomeScreen home;
    private boolean homeDark;
    private boolean downloading;

    // Updates
    private Updater updater;
    /** The newer version offered on the first page, or null. */
    private UpdateInfo update;
    private boolean checkingUpdate;
    /** Downloading, checking or waiting for the system's confirmation. */
    private boolean updateBusy;
    private String updateBusyDetail;
    /** The install session this page started; set before the system can answer about it. */
    private volatile int installSession = -1;

    // Display page
    private boolean displayMode;
    private FrameLayout displayRoot;
    private SurfaceView surfaceView;
    private TextView overlayText;
    private LinearLayout overlayCard;
    private ProgressBar overlaySpinner;
    private TextView statsText;
    private LinearLayout toolbar;
    /** «Recortar» in the menu, or null where there is nothing to cut (controls around the video). */
    private TextView cropButton;
    /**
     * The picture inside the black the main phone's app left around it, as {left, top, right,
     * bottom} shares of the frame; it fills the screen. Null shows the whole frame.
     */
    private float[] crop;
    private Surface currentSurface;
    private GamepadView padView;
    /** Moving the controls, over a running session. */
    private PadEditor sessionEditor;
    /** Moving the controls, from the first page (no session). */
    private boolean editorMode;
    /** The back callback while it is taken (Android 13 and newer), or null. */
    private Object backRegistration;

    // Session state; the generation number discards callbacks from finished sessions.
    private int sessionGeneration;
    private boolean emulatorMode;
    /** Controller mode: no video, the whole screen is a gamepad for the main phone. */
    private boolean controllerMode;
    /** Emulator mode with the on-screen controls (4:3 bottom screen in the middle). */
    private boolean padMode;
    /** The video fills the whole screen, whatever its shape: the 4:3 screen stretched. */
    private boolean stretchVideo;
    /** Controller mode as a Bluetooth gamepad (controllerMode is set too): reports go to {@link #bluetoothPad}. */
    private boolean bluetoothMode;
    private BluetoothPad bluetoothPad;
    private int bluetoothState = -1;
    /** The visibility request goes out by itself once per session, the first time there is no host. */
    private boolean askedVisible;
    private int pendingAction;
    private boolean sessionOverUsb;
    private boolean wirelessBusy;
    private int probeGeneration;
    private ConnectivityManager.NetworkCallback wifiCallback;
    /** The wifi a wireless session goes through, or null (cable, or no wifi found). */
    private volatile Network sessionNetwork;
    /** A gamepad on this phone (the Moto Gamepad, for one): its state goes out merged with the on-screen controls. */
    private final PhysicalPad physicalPad = new PhysicalPad();
    private boolean physicalPadMode;
    private byte[] lastPadReport;
    private long lastPadSentAt;
    private WifiManager.WifiLock wifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;
    private volatile AdbConnection adb;
    private volatile ScrcpySession session;
    private volatile Controller controller;
    /** Second server, control only, that owns the virtual gamepad (see startControlOnly). */
    private volatile ScrcpySession padSession;
    private volatile Controller padController;
    /** Model of the main phone for messages ("Samsung SM-S921B"), empty until known. */
    private volatile String mainModel = "";
    private volatile VideoDecoder decoder;
    private volatile List<AppListParser.App> apps;
    private volatile boolean appsLoading;
    private volatile int videoWidth;
    private volatile int videoHeight;
    private volatile boolean firstFrameShown;

    private final Runnable hideToolbarRunnable = new Runnable() {
        @Override
        public void run() {
            if (toolbar != null) {
                toolbar.setVisibility(View.GONE);
            }
        }
    };

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (granted && device != null && !displayMode) {
                    if (pendingAction == ACTION_PREPARE_WIRELESS) {
                        runWirelessTask(device, true);
                    } else if (pendingAction == ACTION_STOP_WIRELESS) {
                        runWirelessTask(device, false);
                    } else {
                        emulatorMode = pendingAction == ACTION_EMULATOR;
                        controllerMode = pendingAction == ACTION_CONTROLLER;
                        beginSession(device);
                    }
                } else if (!granted) {
                    setStatus(HomeScreen.ERROR, "Falta el permiso USB",
                            "Sin él no puedo hablar con el teléfono principal.");
                }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (displayMode) {
                    if (sessionOverUsb) {
                        stopSession("Se desconectó el cable.");
                    }
                } else {
                    refreshConnectionStatus();
                }
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action) && !displayMode) {
                refreshConnectionStatus();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Handler(Looper.getMainLooper());
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        // Closed to other apps: the USB answer comes through this app's own PendingIntent.
        Compat.registerPrivateReceiver(this, usbReceiver, filter, null, null);
        updater = new Updater(this, prefs);
        updater.cleanUp();
        Compat.registerPrivateReceiver(this, installReceiver, new IntentFilter(Updater.ACTION_INSTALL_STATUS),
                Updater.PERMISSION_INSTALL_STATUS, ui);
        watchWifi();
        InputManager input = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (input != null) {
            input.registerInputDeviceListener(inputDevices, ui);
        }
        showSetup();
        if (updater.shouldShowNotes()) {
            updater.markNotesSeen();
            NotesDialog.show(this, "Novedades de la " + versionName(), updater.bundledNotes());
        }
    }

    /** A gamepad attached or removed: the first page says which one will be used. */
    private final InputManager.InputDeviceListener inputDevices = new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int deviceId) {
            changed();
        }

        @Override
        public void onInputDeviceRemoved(int deviceId) {
            changed();
        }

        @Override
        public void onInputDeviceChanged(int deviceId) {
            changed();
        }

        private void changed() {
            if (home != null && !displayMode) {
                home.setGamepad(physicalGamepadName());
            }
        }
    };

    /** Joining or leaving a wifi (the main phone's hotspot, say) updates the status of the wireless link. */
    private void watchWifi() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        wifiCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                changed(null);
            }

            @Override
            public void onLost(Network network) {
                changed(network);
            }

            private void changed(final Network lost) {
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (displayMode) {
                            // Without this, a session over a wifi that is gone waits for TCP to give up.
                            if (lost != null && lost.equals(sessionNetwork)) {
                                stopSession("Este teléfono se desconectó del wifi.");
                            }
                        } else if (WirelessLink.isWireless(prefs)) {
                            refreshConnectionStatus();
                        }
                    }
                }, 600); // let the addresses settle
            }
        };
        try {
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiCallback);
        } catch (RuntimeException e) {
            wifiCallback = null; // only the live status depends on it
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction()) && !displayMode) {
            refreshConnectionStatus();
        }
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(usbReceiver);
        unregisterReceiver(installReceiver);
        InputManager input = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (input != null) {
            input.unregisterInputDeviceListener(inputDevices);
        }
        if (wifiCallback != null) {
            try {
                ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE))
                        .unregisterNetworkCallback(wifiCallback);
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
        stopSessionQuietly();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Android lets go of the Bluetooth gamepad while this app is off screen: take it back.
        BluetoothPad bp = bluetoothPad;
        if (bp != null) {
            bp.resume();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean dark = (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (!displayMode && home != null && dark != homeDark) {
            showSetup(); // the session screen is always dark, so only the first page is rebuilt
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && displayMode) {
            applyImmersive();
        } else if (!hasFocus && displayMode) {
            // Key-ups go to whoever has the focus now: let go of everything instead of leaving it held.
            physicalPad.reset();
            physicalPadChanged();
        }
    }

    /** Up to Android 15, and wherever the system still calls it. */
    @Override
    public void onBackPressed() {
        if (!handleBack()) {
            super.onBackPressed();
        }
    }

    /**
     * Back inside the app: true if it was used here, false on the first page, where back leaves
     * the app as anywhere else.
     */
    private boolean handleBack() {
        if (editorMode) {
            showSetup();
            return true;
        }
        if (sessionEditor != null) {
            closeSessionEditor();
            return true;
        }
        if (displayMode && bluetoothMode) {
            if (bluetoothState == BluetoothPad.CONNECTED) {
                toggleToolbar(); // mid-game, back is not a way out
            } else {
                stopSession(null);
            }
            return true;
        }
        if (displayMode) {
            Controller c = controllerMode ? padController : controller;
            if (c == null) {
                stopSession(null); // still connecting: back cancels
            } else if (emulatorMode || controllerMode) {
                // A BACK key on the emulator's presentation window could close the bottom screen.
                toggleToolbar();
            } else {
                c.pressKey(ControlMessages.KEYCODE_BACK);
            }
            return true;
        }
        return false;
    }

    private final Runnable backAction = new Runnable() {
        @Override
        public void run() {
            handleBack();
        }
    };

    /**
     * Android 16 gives an app that targets it no onBackPressed(): back reaches it only through a
     * callback, taken while a session or an editor is open and let go on the first page.
     */
    private void updateBackInterception() {
        boolean inside = displayMode || editorMode;
        if (inside != (backRegistration != null)) {
            backRegistration = Compat.interceptBack(this, backRegistration, inside ? backAction : null);
        }
    }

    // ------------------------------------------------------------------ setup page

    private void showSetup() {
        displayMode = false;
        editorMode = false;
        sessionEditor = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        displayRoot = null;
        surfaceView = null;
        overlayText = null;
        overlayCard = null;
        overlaySpinner = null;
        statsText = null;
        ui.removeCallbacks(statsTick);
        toolbar = null;
        currentSurface = null;
        padView = null;

        Palette palette = Palette.of(this);
        homeDark = palette.dark;
        applySetupChrome(palette);
        home = new HomeScreen(this, palette, prefs, versionName(), homeActions);
        setContentView(home.root());
        Compat.padForSystemBars(home.root());
        updateBackInterception();
        home.setGamepad(physicalGamepadName());
        refreshConnectionStatus();
        refreshServerStatus();
        if (downloading) {
            home.setDownloading(true);
            setStatus(HomeScreen.WORKING, "Descargando el servidor", "Desde GitHub, una sola vez.");
        }
        showUpdate();
        checkForUpdate(false);
    }

    private final HomeScreen.Actions homeActions = new HomeScreen.Actions() {
        @Override
        public void onStartMode(int mode) {
            startMode(mode);
        }

        @Override
        public void onDownloadServer() {
            downloadServer();
        }

        @Override
        public void onPickServer() {
            pickServerFile();
        }

        @Override
        public void onLinkChanged(boolean wireless) {
            refreshConnectionStatus();
        }

        @Override
        public void onPair() {
            showPairingDialog();
        }

        @Override
        public void onForgetPairing() {
            PairedLink.forget(prefs);
            refreshConnectionStatus();
            setStatus(HomeScreen.NEUTRAL, "Emparejamiento olvidado",
                    "Quítalo también de los dispositivos vinculados del principal.");
        }

        @Override
        public void onPrepareWireless() {
            prepareWireless();
        }

        @Override
        public void onStopWireless() {
            stopWireless();
        }

        @Override
        public void onOpenRepository() {
            openLink("https://" + HomeScreen.REPOSITORY);
        }

        @Override
        public void onOpenHelp(String section) {
            openLink(HomeScreen.HELP_URL + (section == null ? "" : "#" + section));
        }

        @Override
        public void onUpdate() {
            startUpdate();
        }

        @Override
        public void onUpdateNotes() {
            if (update != null) {
                NotesDialog.show(MainActivity.this, "Novedades de la " + update.version,
                        update.notes.isEmpty() ? "Esta versión no trae notas." : update.notes);
            }
        }

        @Override
        public void onCheckUpdate() {
            checkForUpdate(true);
        }

        @Override
        public void onEditPad() {
            showPadEditor();
        }

        @Override
        public void onUpdatesChanged(boolean enabled) {
            if (enabled) {
                showUpdate();
                checkForUpdate(false);
            } else if (!updateBusy) {
                update = null;
                showUpdate();
            }
        }
    };

    // ------------------------------------------------------------------ updates

    /** The version to offer, as the page should show it now. */
    private void showUpdate() {
        if (home == null || displayMode) {
            return;
        }
        if (update == null && updater.isEnabled()) {
            update = updater.cached();
        }
        home.setUpdate(update == null ? null : update.version);
        if (update != null && updateBusy) {
            home.setUpdateProgress(updateBusyDetail);
        }
    }

    /** A look at GitHub for a newer version: every few hours on its own, or now if asked. */
    private void checkForUpdate(final boolean byHand) {
        if (checkingUpdate || updateBusy || (!byHand && !updater.isDue())) {
            return;
        }
        checkingUpdate = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                UpdateInfo found = null;
                String problem = null;
                try {
                    found = updater.check();
                } catch (IOException e) {
                    problem = e.getMessage() == null ? "sin conexión" : e.getMessage();
                }
                final UpdateInfo result = found;
                final String error = problem;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        checkingUpdate = false;
                        if (error == null) {
                            update = result;
                            showUpdate();
                        }
                        if (!byHand) {
                            return; // a look on its own only speaks when there is something new
                        }
                        if (error != null) {
                            Toast.makeText(MainActivity.this, "No pude revisar: " + error, Toast.LENGTH_LONG).show();
                        } else if (result == null) {
                            Toast.makeText(MainActivity.this, "Tienes la versión más nueva (" + versionName() + ").",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    /** Download, check and hand to the system, which asks before installing. */
    private void startUpdate() {
        final UpdateInfo info = update;
        if (info == null || updateBusy) {
            return;
        }
        if (!updater.canInstall()) {
            Toast.makeText(this, "Permite que Pantalla Dual instale apps y vuelve a tocar «Actualizar».",
                    Toast.LENGTH_LONG).show();
            try {
                startActivity(updater.installPermissionSettings());
            } catch (ActivityNotFoundException e) {
                // the confirmation screen will ask for it instead
            }
            return;
        }
        updateBusy = true;
        setUpdateProgress("Descargando la " + info.version);
        Thread t = new Thread(new Runnable() {
            private long lastShown;

            @Override
            public void run() {
                String problem = null;
                try {
                    File apk = updater.download(info, new Updater.Progress() {
                        @Override
                        public void onProgress(long bytes, long total) {
                            long now = SystemClock.uptimeMillis();
                            if (now - lastShown >= 250 || bytes >= total) {
                                lastShown = now;
                                postUpdateProgress("Descargando: " + Updater.megabytes(bytes, total));
                            }
                        }
                    });
                    postUpdateProgress("Comprobando la firma");
                    problem = updater.verify(apk, info);
                    if (problem == null) {
                        int session = updater.prepare(apk);
                        installSession = session; // before the system can answer about it
                        try {
                            updater.commit(session);
                        } catch (IOException | RuntimeException e) {
                            installSession = -1;
                            updater.abandon(session);
                            throw e;
                        }
                        postUpdateProgress("Confirma la instalación");
                    }
                } catch (IOException e) {
                    problem = e.getMessage() == null ? "No se pudo descargar." : e.getMessage();
                } catch (RuntimeException e) {
                    problem = "No se pudo instalar: " + e.getMessage();
                }
                if (problem != null) {
                    final String error = problem;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            updateBusy = false;
                            setUpdateError(error);
                        }
                    });
                }
            }
        }, "update-download");
        t.setDaemon(true);
        t.start();
    }

    private void postUpdateProgress(final String detail) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (updateBusy) {
                    setUpdateProgress(detail);
                }
            }
        });
    }

    private void setUpdateProgress(String detail) {
        updateBusyDetail = detail;
        if (home != null && !displayMode) {
            home.setUpdateProgress(detail);
        }
    }

    private void setUpdateError(String detail) {
        if (home != null && !displayMode) {
            home.setUpdate(update == null ? null : update.version);
            home.setUpdateError(detail);
        }
    }

    /** The system's answer about the install: first the screen to confirm it, then the result. */
    private final BroadcastReceiver installReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int session = installSession;
            if (session < 0 || intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) {
                return; // not the install this page started
            }
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = updater.confirmation(intent, session);
                if (confirm != null) {
                    try {
                        startActivity(confirm);
                        return;
                    } catch (ActivityNotFoundException e) {
                        // falls through to the failure below
                    }
                }
                updater.abandon(session);
                installSession = -1;
                updateBusy = false;
                setUpdateError("La confirmación no vino del sistema: no se instala.");
                return;
            }
            installSession = -1;
            updateBusy = false;
            if (status == PackageInstaller.STATUS_SUCCESS) {
                setUpdateProgress("Actualizada. Vuelve a abrir la app.");
            } else {
                setUpdateError(Updater.failure(intent));
            }
        }
    };

    /** Status and navigation bars in the page's color, with dark icons on the light theme. */
    private void applySetupChrome(Palette palette) {
        getWindow().setStatusBarColor(palette.bg);
        getWindow().setNavigationBarColor(palette.bg);
        getWindow().setBackgroundDrawable(new ColorDrawable(palette.bg));
        int flags = View.SYSTEM_UI_FLAG_VISIBLE;
        if (!palette.dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                flags |= 0x00000010; // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR (API 26)
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** What the cable (or the network) shows right now; replaces any older message. */
    private void refreshConnectionStatus() {
        if (home == null || displayMode) {
            return;
        }
        probeGeneration++;
        boolean attached = false;
        boolean adb = false;
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            attached = true;
            if (UsbAdbTransport.findAdbInterface(d) != null) {
                adb = true;
            }
        }
        if (WirelessLink.isWireless(prefs)) {
            refreshWirelessStatus(attached, adb);
            return;
        }
        if (adb) {
            String model = prefs.getString(PREF_LAST_MODEL, "");
            home.setStatus(HomeScreen.OK, "Teléfono principal conectado",
                    model.isEmpty() ? "Elige un modo para empezar." : model);
        } else if (attached) {
            home.setStatus(HomeScreen.ERROR, "Conectado, pero sin depuración USB",
                    "Actívala en el principal. En Samsung, apaga el Bloqueador automático.");
        } else {
            home.setStatus(HomeScreen.NEUTRAL, "Conecta el teléfono principal", "Por cable, o elige «Inalámbrica».");
        }
    }

    private void refreshWirelessStatus(boolean attached, boolean cableAdb) {
        final boolean paired = PairedLink.isPaired(prefs);
        final boolean prepared = WirelessLink.isPrepared(prefs);
        List<Wireless.Address> saved = WirelessLink.saved(prefs);
        home.setPairedInfo(paired ? "Emparejado con " + PairedLink.guid(prefs) + "." : null);
        home.setWirelessInfo(!prepared ? null : saved.isEmpty() ? "El principal quedó escuchando por red."
                : "El principal escucha en " + Wireless.describe(saved) + ".");
        if (wirelessBusy) {
            return; // the task in progress owns the status line
        }
        final List<String> candidates = prepared ? WirelessLink.candidates(this, prefs)
                : java.util.Collections.<String>emptyList();
        if (paired || prepared) {
            home.setStatus(HomeScreen.WORKING, "Buscando al principal en la red", null);
        } else if (attached && !cableAdb) {
            home.setStatus(HomeScreen.ERROR, "Conectado, pero sin depuración USB",
                    "Actívala en el principal. En Samsung, apaga el Bloqueador automático.");
            return;
        } else {
            home.setStatus(HomeScreen.NEUTRAL, "Empareja el principal", "Toca «Emparejar con código».");
            return;
        }
        final int generation = probeGeneration;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final MdnsBrowser.Service service = paired ? PairedLink.find(MainActivity.this, prefs, 3000) : null;
                final String legacy = service == null && !candidates.isEmpty()
                        ? WirelessLink.probe(MainActivity.this, candidates, 1500) : null;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != probeGeneration || home == null || displayMode || wirelessBusy
                                || !WirelessLink.isWireless(prefs)) {
                            return;
                        }
                        if (service != null) {
                            home.setStatus(HomeScreen.OK, "Principal encontrado en la red",
                                    "En " + service.address.getHostAddress() + ", cifrado.");
                        } else if (legacy != null) {
                            home.setStatus(HomeScreen.OK, "Principal encontrado en la red",
                                    "En " + legacy + ", sin cifrar.");
                        } else if (paired) {
                            home.setStatus(HomeScreen.NEUTRAL, "No veo al principal en la red", NOT_FOUND_PAIRED);
                        } else {
                            home.setStatus(HomeScreen.NEUTRAL, "No veo al principal en la red",
                                    "Revisa el wifi. Si lo reiniciaste, prepáralo otra vez por cable.");
                        }
                    }
                });
            }
        }, "wifi-probe");
        t.setDaemon(true);
        t.start();
    }

    static final String NOT_FOUND_PAIRED = "Enciende su depuración inalámbrica y revisa que estén en el mismo wifi.";

    // ------------------------------------------------------------------ wireless link

    /** The one ADB-capable USB device, or null after saying what is wrong. */
    private UsbDevice cableDevice(boolean explain) {
        boolean somethingAttached = false;
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            somethingAttached = true;
            if (UsbAdbTransport.findAdbInterface(d) != null) {
                return d;
            }
        }
        if (explain) {
            if (somethingAttached) {
                setStatus(HomeScreen.ERROR, "Conectado, pero sin depuración USB",
                        "Actívala en el principal. En Samsung, apaga el Bloqueador automático.");
            } else {
                setStatus(HomeScreen.ERROR, "No encuentro el teléfono principal",
                        "Revisa el cable. Con USB-C a USB-C, elige «USB controlado por: Este dispositivo».");
            }
        }
        return null;
    }

    /** Runs {@code action} with the USB permission, asking for it first if needed. */
    private boolean withUsbPermission(UsbDevice device, int action) {
        if (usbManager.hasPermission(device)) {
            return true;
        }
        pendingAction = action;
        Intent i = new Intent(ACTION_USB_PERMISSION);
        i.setPackage(getPackageName()); // explicit: only this app can receive it
        // Mutable: the system adds the device and the answer to it.
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, i, Compat.mutable(PendingIntent.FLAG_UPDATE_CURRENT));
        usbManager.requestPermission(device, pi);
        setStatus(HomeScreen.WORKING, "Acepta el permiso de USB", "Aparece en esta pantalla.");
        return false;
    }

    private void prepareWireless() {
        if (displayMode || wirelessBusy) {
            return;
        }
        UsbDevice device = cableDevice(true);
        if (device != null && withUsbPermission(device, ACTION_PREPARE_WIRELESS)) {
            runWirelessTask(device, true);
        }
    }

    /** By cable if it is connected, otherwise by the network itself. */
    private void stopWireless() {
        if (displayMode || wirelessBusy) {
            return;
        }
        UsbDevice device = cableDevice(false);
        if (device == null) {
            runWirelessTask(null, false);
        } else if (withUsbPermission(device, ACTION_STOP_WIRELESS)) {
            runWirelessTask(device, false);
        }
    }

    /**
     * "adb tcpip 5555" (enable) or "adb usb" (disable), from this phone. Enabling also notes where
     * the main phone can be found: its own hotspot and its wifi, as "ip" lists them.
     */
    private void runWirelessTask(final UsbDevice device, final boolean enable) {
        if (wirelessBusy) {
            return;
        }
        wirelessBusy = true;
        probeGeneration++;
        setStatus(HomeScreen.WORKING, enable ? "Preparando el principal" : "Apagando la escucha por red",
                device != null ? "Por cable, unos segundos." : "Por la red, unos segundos.");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int kind = HomeScreen.OK;
                String title;
                String detail;
                AdbConnection c = null;
                try {
                    AdbTransport transport = device != null ? UsbAdbTransport.open(usbManager, device)
                            : WirelessLink.connect(MainActivity.this,
                            WirelessLink.candidates(MainActivity.this, prefs), 1500);
                    KeystoreAdbSigner signer = KeystoreAdbSigner.loadOrCreate("PantallaDual@" + Build.MODEL);
                    c = AdbConnection.connect(transport, signer, new AdbConnection.AuthListener() {
                        @Override
                        public void onAuthorizationRequested() {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    setStatus(HomeScreen.WORKING, "Acepta la depuración en el principal",
                                            "Marca «Permitir siempre» y toca Permitir.");
                                }
                            });
                        }
                    }, 120000);
                    if (enable) {
                        List<Wireless.Address> addresses = Wireless.none();
                        try {
                            addresses = Wireless.parseAddresses(
                                    AdbServices.shell(c, Wireless.ADDRESSES_COMMAND, 64 * 1024));
                        } catch (IOException e) {
                            // without the list, this phone's gateway is still worth a try
                        }
                        String answer = AdbServices.tcpip(c, SocketTransport.DEFAULT_PORT);
                        if (!AdbServices.confirmedRestart(answer)) {
                            throw new IOException(answer.trim().isEmpty()
                                    ? "El principal no confirmó el cambio." : answer.trim());
                        }
                        WirelessLink.save(prefs, addresses);
                        title = "Listo para usar sin cable";
                        detail = addresses.isEmpty()
                                ? "No vi su wifi ni su punto de acceso: enciende el punto de acceso del principal y "
                                + "conecta este teléfono ahí. Ya puedes quitar el cable."
                                : "El principal escucha en " + Wireless.describe(addresses)
                                + ". Ya puedes quitar el cable; deja de escuchar cuando lo reinicies.";
                    } else {
                        AdbServices.usb(c);
                        WirelessLink.forget(prefs);
                        title = "El principal ya no escucha por red";
                        detail = "Para volver a usarlo sin cable, prepáralo otra vez por cable.";
                    }
                } catch (Exception e) {
                    kind = HomeScreen.ERROR;
                    title = enable ? "No se pudo preparar el principal" : "No se pudo apagar la escucha por red";
                    detail = e.getMessage() != null ? e.getMessage() : e.toString();
                    if (!enable && device == null) {
                        detail += " Si no lo encuentras, reinicia el principal: eso también la apaga.";
                    }
                } finally {
                    if (c != null) {
                        c.close(); // adbd is restarting anyway
                    }
                }
                final int k = kind;
                final String t1 = title;
                final String t2 = detail;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        wirelessBusy = false;
                        if (home != null && !displayMode) {
                            refreshConnectionStatus(); // the info line and the links
                            probeGeneration++; // keep the result below on screen
                            home.setStatus(k, t1, t2);
                        }
                    }
                });
            }
        }, "wireless-setup");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ pairing

    /**
     * The code from the main phone's "pair with code" dialog. Meanwhile we look for it on the
     * network (it announces itself while that dialog is open); if it cannot be found, the address
     * and port that the dialog shows can be typed.
     */
    private void showPairingDialog() {
        if (displayMode || home == null) {
            return;
        }
        Palette palette = Palette.of(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        TextView steps = text("En el principal: Depuración inalámbrica, vincular con código. Escribe aquí los 6 "
                + "dígitos.", 16, palette.text2, false);
        box.addView(steps);
        final EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new InputFilter[] {new InputFilter.LengthFilter(6)});
        code.setHint("Código de 6 dígitos");
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        code.setLetterSpacing(0.2f);
        box.addView(code, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView where = text("Buscando el principal en la red...", 15, palette.text2, false);
        where.setPadding(0, dp(8), 0, 0);
        box.addView(where);
        final EditText address = new EditText(this);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("IP y puerto, como 192.168.1.75:37123");
        address.setVisibility(View.GONE);
        box.addView(address, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog dialog = new AlertDialog.Builder(this, palette.dark
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Emparejar con código")
                .setView(box)
                .setPositiveButton("Emparejar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        final MdnsBrowser.Service[] found = new MdnsBrowser.Service[1];
        final boolean[] busy = new boolean[1];
        final int errorColor = palette.error;
        final int normalColor = palette.text2;
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (busy[0]) {
                            return;
                        }
                        final String c = code.getText().toString().trim();
                        if (!c.matches("\\d{6}")) {
                            where.setTextColor(errorColor);
                            where.setText("Escribe los 6 dígitos del código.");
                            return;
                        }
                        final String typed = address.getText().toString().trim();
                        busy[0] = true;
                        where.setTextColor(normalColor);
                        where.setText("Emparejando...");
                        startPairing(dialog, where, address, found, busy, c, typed, errorColor);
                    }
                });
            }
        });
        dialog.show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MdnsBrowser.Service s = PairedLink.findPairing(MainActivity.this, 8000);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!dialog.isShowing() || busy[0]) {
                            return;
                        }
                        if (s != null) {
                            found[0] = s;
                            where.setText("Encontrado en " + s.address.getHostAddress() + ".");
                        } else {
                            where.setText("No lo encuentro en la red. Revisa que estén en el mismo wifi, o escribe "
                                    + "la dirección IP y el puerto que muestra el principal.");
                            address.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        }, "pairing-search").start();
    }

    private void startPairing(final AlertDialog dialog, final TextView where, final EditText address,
                              final MdnsBrowser.Service[] found, final boolean[] busy, final String code,
                              final String typed, final int errorColor) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                String guid = null;
                try {
                    java.net.InetAddress host;
                    int port;
                    if (!typed.isEmpty()) {
                        int colon = typed.lastIndexOf(':');
                        if (colon <= 0) {
                            throw new IOException("Escribe la IP y el puerto separados por dos puntos.");
                        }
                        String ip = typed.substring(0, colon).trim();
                        if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
                            throw new IOException("Esa no parece una dirección IP.");
                        }
                        host = java.net.InetAddress.getByName(ip);
                        try {
                            port = Integer.parseInt(typed.substring(colon + 1).trim());
                        } catch (NumberFormatException e) {
                            throw new IOException("El puerto debe ser un número.");
                        }
                    } else {
                        MdnsBrowser.Service s = found[0];
                        if (s == null) {
                            s = PairedLink.findPairing(MainActivity.this, 5000);
                        }
                        if (s == null) {
                            throw new IOException("No encuentro al principal en la red. Escribe la dirección IP y el "
                                    + "puerto que muestra junto al código.");
                        }
                        host = s.address;
                        port = s.port;
                    }
                    guid = PairedLink.pair(MainActivity.this, prefs, host, port, code,
                            KeystoreTlsIdentity.loadOrCreate("PantallaDual@" + Build.MODEL));
                } catch (IOException e) {
                    error = e.getMessage() != null ? e.getMessage() : e.toString();
                }
                final String problem = error;
                final String paired = guid;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        busy[0] = false;
                        if (problem != null) {
                            where.setTextColor(errorColor);
                            where.setText(problem);
                            address.setVisibility(View.VISIBLE);
                            return;
                        }
                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                        if (home != null && !displayMode) {
                            refreshConnectionStatus();
                            probeGeneration++; // keep this message until something else changes
                            home.setStatus(HomeScreen.OK, "Emparejado",
                                    "El principal (" + paired + ") ya reconoce a este teléfono. Elige un modo.");
                        }
                    }
                });
            }
        }, "pairing").start();
    }

    private void refreshServerStatus() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ready = ServerFile.isReady(MainActivity.this);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (home != null) {
                            home.setServerReady(ready);
                        }
                    }
                });
            }
        }).start();
    }

    private void downloadServer() {
        if (downloading) {
            return;
        }
        downloading = true;
        if (home != null) {
            home.setDownloading(true);
        }
        setStatus(HomeScreen.WORKING, "Descargando el servidor", "Desde GitHub, una sola vez.");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    ServerFile.download(MainActivity.this, new ServerFile.Progress() {
                        @Override
                        public void onProgress(final int bytes) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    setStatus(HomeScreen.WORKING, "Descargando el servidor", (bytes / 1024) + " KB");
                                }
                            });
                        }
                    });
                } catch (IOException e) {
                    error = e.getMessage() + ". Conecta este teléfono a Wi-Fi o usa «Elegir archivo».";
                }
                final String problem = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        downloading = false;
                        if (home != null) {
                            home.setDownloading(false);
                        }
                        if (problem == null) {
                            setStatus(HomeScreen.OK, "Servidor descargado y verificado", null);
                        } else {
                            setStatus(HomeScreen.ERROR, "No se pudo descargar", problem);
                        }
                        refreshServerStatus();
                    }
                });
            }
        }).start();
    }

    private void pickServerFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_PICK_SERVER);
        } catch (RuntimeException e) {
            setStatus(HomeScreen.ERROR, "No hay un selector de archivos", null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE_BLUETOOTH) {
            if (displayMode) {
                return;
            }
            if (resultCode == RESULT_OK) {
                beginBluetoothSession();
            } else {
                setStatus(HomeScreen.ERROR, "Falta encender el Bluetooth", "El mando Bluetooth lo necesita.");
            }
            return;
        }
        if (requestCode == REQUEST_VISIBLE) {
            if (bluetoothMode && displayMode) {
                // Accepted: the result is the number of seconds. Refused: RESULT_CANCELED.
                int seconds = resultCode > 1 ? resultCode : VISIBLE_SECONDS;
                Toast.makeText(this, resultCode == RESULT_CANCELED
                        ? "Sin hacerlo visible, el teléfono principal no lo encuentra al buscar."
                        : "Visible por " + seconds + " segundos.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode != REQUEST_PICK_SERVER || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        setStatus(HomeScreen.WORKING, "Verificando el archivo", null);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    ServerFile.importFrom(MainActivity.this, uri);
                } catch (IOException e) {
                    error = e.getMessage();
                }
                final String problem = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (problem == null) {
                            setStatus(HomeScreen.OK, "Servidor verificado y guardado", null);
                        } else {
                            setStatus(HomeScreen.ERROR, "Ese archivo no sirve", problem);
                        }
                        refreshServerStatus();
                    }
                });
            }
        }).start();
    }

    private void startMode(int mode) {
        if (displayMode) {
            return;
        }
        if (mode == MODE_BLUETOOTH) {
            startBluetooth(); // no server and no debugging
            return;
        }
        boolean emulator = mode == MODE_EMULATOR;
        boolean pad = mode == MODE_CONTROLLER;
        if (!ServerFile.isReady(this)) {
            setStatus(HomeScreen.ERROR, "Falta el servidor de scrcpy", "Descárgalo aquí abajo.");
            return;
        }
        if (WirelessLink.isWireless(prefs)) {
            if (wirelessBusy) {
                return;
            }
            if (cableDevice(false) == null) {
                if (!PairedLink.isPaired(prefs) && !WirelessLink.isPrepared(prefs)) {
                    setStatus(HomeScreen.ERROR, "Falta emparejar el principal",
                            "Toca «Emparejar con código», aquí abajo, con su depuración inalámbrica abierta.");
                    return;
                }
                emulatorMode = emulator;
                controllerMode = pad;
                beginSession(null);
                return;
            }
            // The cable is still connected (just after preparing, say): it is the better link.
        }
        UsbDevice device = cableDevice(true);
        int action = emulator ? ACTION_EMULATOR : pad ? ACTION_CONTROLLER : ACTION_EXTENDED;
        if (device != null && withUsbPermission(device, action)) {
            emulatorMode = emulator;
            controllerMode = pad;
            beginSession(device);
        }
    }

    // ------------------------------------------------------------------ session

    /** {@code device} is the USB cable, or null to go by the network. */
    private void beginSession(final UsbDevice device) {
        final int generation = ++sessionGeneration;
        mainModel = "";
        sessionOverUsb = device != null;
        physicalPad.reset();
        lastPadReport = null;
        lastPadSentAt = 0;
        if (!sessionOverUsb) {
            holdWifi();
        }
        if (controllerMode) {
            emulatorMode = false;
            physicalPadMode = hasPhysicalGamepad();
            padMode = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            showDisplay();
            showOverlay(sessionOverUsb ? "Conectando con el teléfono principal..."
                    : "Buscando al teléfono principal en la red...");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    runControllerSession(device, generation);
                }
            }, "session-start").start();
            return;
        }
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int shortSide = Math.min(m.widthPixels, m.heightPixels);
        int longSide = Math.max(m.widthPixels, m.heightPixels);

        final ScrcpySession.Config config = new ScrcpySession.Config();
        config.dpi = m.densityDpi;
        stretchVideo = false;
        // A gamepad on this phone (the Moto Gamepad, for one) takes the place of the on-screen controls.
        physicalPadMode = emulatorMode && hasPhysicalGamepad();
        padMode = emulatorMode && !physicalPadMode && prefs.getBoolean(PREF_PAD, true);
        final boolean withPad = padMode || physicalPadMode;
        if (!sessionOverUsb) {
            config.bitRate = 6000000; // less to carry over wifi, and less delay when the signal dips
        }
        if (emulatorMode) {
            if (padMode) {
                // 4:3 like the 3DS/DS bottom screen, sized to the space between the controls.
                int[] size = PadLayout.videoSize(longSide, shortSide);
                config.width = size[0];
                config.height = size[1];
            } else {
                int shape = screenShape(prefs, physicalPadMode);
                if (shape == SHAPE_FULL) {
                    config.width = longSide;
                    config.height = shortSide;
                } else if (shape == SHAPE_16_9 || shape == SHAPE_16_9_STRETCHED) {
                    config.width = WIDE_WIDTH;
                    config.height = WIDE_HEIGHT;
                } else {
                    int[] size = PadLayout.shapeSize(longSide, shortSide, 4, 3);
                    config.width = size[0];
                    config.height = size[1];
                }
                stretchVideo = shape == SHAPE_4_3_STRETCHED || shape == SHAPE_16_9_STRETCHED;
                config.dpi = PadLayout.shapeDensity(longSide, shortSide, config.width, config.height, m.densityDpi);
            }
            config.systemDecorations = false;
            config.imeLocal = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            boolean landscape = prefs.getInt(PREF_EXTENDED_ORIENTATION, EXTENDED_PORTRAIT) == EXTENDED_LANDSCAPE;
            config.width = landscape ? longSide : shortSide;
            config.height = landscape ? shortSide : longSide;
            config.systemDecorations = true;
            config.imeLocal = true;
            setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }

        showDisplay();
        showOverlay(sessionOverUsb ? "Conectando con el teléfono principal..."
                : "Buscando al teléfono principal en la red...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                runSession(device, config, withPad, generation);
            }
        }, "session-start").start();
    }

    /** The shape to use without on-screen controls, with "automatic" resolved. */
    static int screenShape(SharedPreferences prefs, boolean physicalPad) {
        int shape = prefs.getInt(PREF_SCREEN_SHAPE, SHAPE_AUTO);
        if (shape != SHAPE_4_3 && shape != SHAPE_4_3_STRETCHED && shape != SHAPE_16_9
                && shape != SHAPE_16_9_STRETCHED && shape != SHAPE_FULL) {
            shape = physicalPad ? SHAPE_4_3 : SHAPE_FULL;
        }
        return shape;
    }

    private void runSession(UsbDevice device, ScrcpySession.Config config, boolean withPad, final int generation) {
        AdbConnection connection = null;
        ScrcpySession newSession = null;
        ScrcpySession newPadSession = null;
        Controller newPadController = null;
        try {
            connection = connectMain(device, generation);
            final byte[] jar = ServerFile.load(this);
            if (jar == null) {
                throw new IOException("Falta el servidor scrcpy");
            }
            DeviceInfo info = queryModel(connection);
            final String name = mainLabel(false);
            if (info != null && !info.supportsVirtualDisplay()) {
                throw new IOException(mainLabel(true) + " tiene Android " + info.release + ". La pantalla virtual "
                        + "necesita Android 10 o superior en el teléfono principal.");
            }
            overlay(generation, "Creando la pantalla virtual en " + name + "...");
            newSession = ScrcpySession.start(connection, jar, config);

            String padProblem = null;
            if (withPad) {
                overlay(generation, "Preparando los controles...");
                try {
                    newPadSession = ScrcpySession.startControlOnly(connection, jar);
                    newPadController = new Controller(newPadSession.getControlOutput(),
                            newPadSession.getControlInput());
                    newPadController.send(ControlMessages.uhidCreate(HidGamepad.HID_ID, HidGamepad.VENDOR_ID,
                            HidGamepad.PRODUCT_ID, HidGamepad.NAME, HidGamepad.reportDescriptor()));
                    newPadController.send(ControlMessages.uhidInput(HidGamepad.HID_ID,
                            HidGamepad.neutralReport()));
                } catch (IOException e) {
                    padProblem = e.getMessage() != null ? e.getMessage() : e.toString();
                    if (newPadController != null) {
                        newPadController.close();
                    }
                    if (newPadSession != null) {
                        newPadSession.close();
                    }
                    newPadController = null;
                    newPadSession = null;
                }
            }

            final AdbConnection c = connection;
            final ScrcpySession s = newSession;
            final ScrcpySession ps = newPadSession;
            final Controller pc = newPadController;
            final String padError = padProblem;
            final Controller ctl = new Controller(s.getControlOutput(), s.getControlInput());
            final VideoDecoder dec = new VideoDecoder(new VideoPacketReader(s.getVideoInput()),
                    decoderListener(generation));
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (generation != sessionGeneration) {
                        ctl.close();
                        dec.stop();
                        if (pc != null) {
                            pc.close();
                        }
                        if (ps != null) {
                            ps.close();
                        }
                        s.close();
                        c.close();
                        return;
                    }
                    adb = c;
                    session = s;
                    controller = ctl;
                    decoder = dec;
                    padSession = ps;
                    padController = pc;
                    if (pc != null) {
                        // Fingers or buttons may already be down.
                        lastPadReport = null;
                        sendPadReport(null);
                        checkPadAlive(generation, ps);
                    } else if (padError != null) {
                        Toast.makeText(MainActivity.this, "Los controles no se pudieron activar: " + padError,
                                Toast.LENGTH_LONG).show();
                    }
                    c.setDisconnectListener(new AdbConnection.DisconnectListener() {
                        @Override
                        public void onDisconnected(IOException cause) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (generation == sessionGeneration) {
                                        stopSession("Se perdió la conexión con " + mainLabel(false) + ".");
                                    }
                                }
                            });
                        }
                    });
                    if (currentSurface != null) {
                        dec.setSurface(currentSurface);
                    }
                    dec.start();
                    showOverlay(emulatorMode ? "Listo. Abre el emulador en el principal."
                            : "Listo. Toca ··· y luego Apps.", false);
                    Toast.makeText(MainActivity.this, emulatorMode
                            ? "Para salir: botón ··· o tu botón Atrás."
                            : "Menú: botón ··· arriba a la derecha.", Toast.LENGTH_LONG).show();
                    if (!emulatorMode) {
                        loadApps(c, jar, generation);
                    }
                }
            });
        } catch (final Exception e) {
            if (newPadController != null) {
                newPadController.close();
            }
            if (newPadSession != null) {
                newPadSession.close();
            }
            if (newSession != null) {
                newSession.close();
            }
            if (connection != null) {
                connection.close();
            }
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (generation == sessionGeneration) {
                        String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                        stopSession("No se pudo conectar: " + msg);
                    }
                }
            });
        }
    }

    /**
     * ADB with the main phone, by the cable or by the network. The keys come first, so that nothing
     * is left open if the Keystore fails.
     */
    private AdbConnection connectMain(UsbDevice device, final int generation) throws IOException {
        KeystoreAdbSigner signer = KeystoreAdbSigner.loadOrCreate("PantallaDual@" + Build.MODEL);
        boolean tls = device == null && PairedLink.isPaired(prefs);
        KeystoreTlsIdentity identity = tls ? KeystoreTlsIdentity.loadOrCreate("PantallaDual@" + Build.MODEL) : null;
        AdbTransport transport;
        if (device != null) {
            transport = UsbAdbTransport.open(usbManager, device);
        } else {
            transport = openWireless(generation);
            if (transport instanceof SocketTransport) {
                overlay(generation, "Conectando con el teléfono principal en "
                        + ((SocketTransport) transport).remoteAddress() + "...");
            }
        }
        return AdbConnection.connect(transport, signer, identity, new AdbConnection.AuthListener() {
            @Override
            public void onAuthorizationRequested() {
                overlay(generation, "En el teléfono principal aparece «¿Permitir depuración USB?». "
                        + "Marca «Permitir siempre» y toca Permitir.");
            }
        }, 120000);
    }

    /** The main phone's model, for the messages; null if it could not be read (not essential). */
    private DeviceInfo queryModel(AdbConnection connection) {
        DeviceInfo info = null;
        try {
            info = DeviceInfo.query(connection);
        } catch (IOException e) {
            // the server reports what it cannot do
        }
        mainModel = info != null ? info.displayName() : "";
        if (!mainModel.isEmpty()) {
            prefs.edit().putString(PREF_LAST_MODEL, mainModel).apply();
        }
        return info;
    }

    /**
     * Controller mode: only the control server, bound to the main display, with the virtual gamepad.
     * No virtual display and no video, so it also works while the main phone shows anything else.
     */
    private void runControllerSession(UsbDevice device, final int generation) {
        AdbConnection connection = null;
        ScrcpySession pad = null;
        Controller padCtl = null;
        try {
            connection = connectMain(device, generation);
            byte[] jar = ServerFile.load(this);
            if (jar == null) {
                throw new IOException("Falta el servidor scrcpy");
            }
            queryModel(connection);
            overlay(generation, "Creando el control virtual en " + mainLabel(false) + "...");
            pad = ScrcpySession.startControlOnly(connection, jar);
            padCtl = new Controller(pad.getControlOutput(), pad.getControlInput());
            padCtl.send(ControlMessages.uhidCreate(HidGamepad.HID_ID, HidGamepad.VENDOR_ID, HidGamepad.PRODUCT_ID,
                    HidGamepad.NAME, HidGamepad.reportDescriptor()));
            padCtl.send(ControlMessages.uhidInput(HidGamepad.HID_ID, HidGamepad.neutralReport()));

            final AdbConnection c = connection;
            final ScrcpySession ps = pad;
            final Controller pc = padCtl;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (generation != sessionGeneration) {
                        pc.close();
                        ps.close();
                        c.close();
                        return;
                    }
                    adb = c;
                    padSession = ps;
                    padController = pc;
                    lastPadReport = null;
                    sendPadReport(null); // fingers or buttons may already be down
                    c.setDisconnectListener(new AdbConnection.DisconnectListener() {
                        @Override
                        public void onDisconnected(IOException cause) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (generation == sessionGeneration) {
                                        stopSession("Se perdió la conexión con " + mainLabel(false) + ".");
                                    }
                                }
                            });
                        }
                    });
                    ui.postDelayed(padWatch, 1500);
                    if (!sessionOverUsb) {
                        ui.postDelayed(padHeartbeat, HEARTBEAT_MS);
                    }
                    showOverlay("Listo. " + mainLabel(true) + " ya ve este teléfono como un control.", false);
                    ui.postDelayed(hideOverlayLater, 5000);
                    Toast.makeText(MainActivity.this, "Para salir: botón ··· o tu botón Atrás.",
                            Toast.LENGTH_LONG).show();
                }
            });
        } catch (final Exception e) {
            if (padCtl != null) {
                padCtl.close();
            }
            if (pad != null) {
                pad.close();
            }
            if (connection != null) {
                connection.close();
            }
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (generation == sessionGeneration) {
                        String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                        stopSession("No se pudo conectar: " + msg);
                    }
                }
            });
        }
    }

    /**
     * In controller mode the control server is the whole session: if it stops (the main phone
     * refused /dev/uhid, say, or something killed it), say so instead of leaving dead buttons.
     */
    private final Runnable padWatch = new Runnable() {
        @Override
        public void run() {
            ScrcpySession ps = padSession;
            Controller pc = padController;
            if (!displayMode || !controllerMode || ps == null) {
                return;
            }
            AdbConnection c = adb;
            if (c != null && c.isClosed()) {
                return; // the disconnect listener tells this one
            }
            if (!ps.isServerRunning() || pc == null || pc.isClosed()) {
                String detail = ps.getServerLogTail();
                stopSession(mainLabel(true) + " cerró el control virtual."
                        + (detail.isEmpty() ? "" : "\n" + detail));
                return;
            }
            ui.postDelayed(this, 1000);
        }
    };

    /** See {@link #HEARTBEAT_MS}. Nothing is repeated while a report is still on its way. */
    private final Runnable padHeartbeat = new Runnable() {
        @Override
        public void run() {
            if (!displayMode || !controllerMode || sessionOverUsb) {
                return;
            }
            Controller c = padController;
            byte[] report = lastPadReport;
            long now = SystemClock.uptimeMillis();
            if (c != null && report != null && !c.isBusy() && now - lastPadSentAt >= HEARTBEAT_MS) {
                c.send(ControlMessages.uhidInput(HidGamepad.HID_ID, report));
                lastPadSentAt = now;
            }
            ui.postDelayed(this, HEARTBEAT_MS);
        }
    };

    private final Runnable hideOverlayLater = new Runnable() {
        @Override
        public void run() {
            hideOverlay();
        }
    };

    /**
     * The wifi at full power while a wireless session lasts: no power saving between packets, which
     * would hold a frame or a button for a beacon interval. Moonlight takes the same locks.
     */
    private void holdWifi() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) {
                return;
            }
            if (wifiLock == null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PantallaDual:sesion");
                wifiLock.setReferenceCounted(false);
            }
            wifiLock.acquire();
            if (Build.VERSION.SDK_INT >= 29) {
                if (lowLatencyWifiLock == null) {
                    // WIFI_MODE_FULL_LOW_LATENCY (API 29): only while this app is in front with the screen on.
                    lowLatencyWifiLock = wm.createWifiLock(4, "PantallaDual:baja-latencia");
                    lowLatencyWifiLock.setReferenceCounted(false);
                }
                lowLatencyWifiLock.acquire();
            }
        } catch (RuntimeException e) {
            // Some phones refuse it even with the permission; the session works without it.
        }
    }

    private void releaseWifi() {
        WifiManager.WifiLock[] locks = {wifiLock, lowLatencyWifiLock};
        for (WifiManager.WifiLock lock : locks) {
            try {
                if (lock != null && lock.isHeld()) {
                    lock.release();
                }
            } catch (RuntimeException ignored) {
                // already released
            }
        }
    }

    /**
     * The main phone over the network: by wireless debugging if it is paired (found by its name,
     * encrypted), otherwise where "Preparar el principal por cable" left it listening (plain).
     */
    private AdbTransport openWireless(int generation) throws IOException {
        boolean paired = PairedLink.isPaired(prefs);
        boolean prepared = WirelessLink.isPrepared(prefs);
        if (!paired && !prepared) {
            throw new IOException("Empareja primero el principal con el código de su depuración inalámbrica.");
        }
        WirelessLink.Wifi wifi = WirelessLink.wifi(this);
        if (paired) {
            MdnsBrowser.Service service = PairedLink.find(this, prefs, 4000);
            if (service != null) {
                String ip = service.address.getHostAddress();
                sessionNetwork = wifi != null && Wireless.sameSubnet(ip, wifi.local.ip, wifi.local.prefix)
                        ? wifi.network : null;
                return new SocketTransport(PairedLink.open(this, service.address, service.port, 3000));
            }
            if (!prepared) {
                throw new IOException("No encuentro al principal en la red. " + NOT_FOUND_PAIRED);
            }
            overlay(generation, "Probando donde lo preparaste por cable...");
        }
        sessionNetwork = wifi != null ? wifi.network : null;
        return WirelessLink.connect(this, WirelessLink.candidates(this, prefs), 1500);
    }

    /**
     * The control-only server exits if the main phone refuses /dev/uhid. That only shows up a moment
     * after UHID_CREATE, so look once and explain instead of failing silently.
     */
    private void checkPadAlive(final int generation, final ScrcpySession pad) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
                if (pad.isServerRunning()) {
                    return;
                }
                final String detail = pad.getServerLogTail();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation == sessionGeneration) {
                            Toast.makeText(MainActivity.this, mainLabel(true) + " no aceptó el control virtual."
                                    + (detail.isEmpty() ? "" : "\n" + detail), Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }, "pad-check");
        t.setDaemon(true);
        t.start();
    }

    private VideoDecoder.Listener decoderListener(final int generation) {
        return new VideoDecoder.Listener() {
            @Override
            public void onVideoSize(final int width, final int height) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation == sessionGeneration) {
                            onVideoSizeChanged(width, height);
                        }
                    }
                });
            }

            @Override
            public void onFrameRendered() {
                if (!firstFrameShown) {
                    firstFrameShown = true;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (generation == sessionGeneration) {
                                hideOverlay();
                            }
                        }
                    });
                }
            }

            @Override
            public void onStreamEnded(final Exception error) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation == sessionGeneration) {
                            ScrcpySession s = session;
                            String detail = s != null ? s.getServerLogTail() : "";
                            stopSession("El video del teléfono principal se detuvo." + (detail.isEmpty() ? "" : "\n" + detail));
                        }
                    }
                });
            }
        };
    }

    private void onVideoSizeChanged(int width, int height) {
        if (crop != null && (width != videoWidth || height != videoHeight)) {
            // Another frame shape (the screen turned, say): the box measured before no longer holds.
            crop = null;
            updateCropButton();
        }
        videoWidth = width;
        videoHeight = height;
        if (padView != null) {
            padView.setStreamSize(width, height);
        }
        if (!emulatorMode) {
            setRequestedOrientation(width > height
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        layoutSurface();
    }

    private void loadApps(final AdbConnection connection, final byte[] jar, final int generation) {
        appsLoading = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<AppListParser.App> list = null;
                try {
                    list = ScrcpySession.listApps(connection, jar);
                } catch (IOException ignored) {
                    // the picker will say the list is not available
                }
                final List<AppListParser.App> result = list;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation == sessionGeneration) {
                            apps = result;
                            appsLoading = false;
                        }
                    }
                });
            }
        }, "list-apps").start();
    }

    // ------------------------------------------------------------------ Bluetooth gamepad

    /** Checks what the mode needs before the session screen: Android 9, a Bluetooth adapter, and it on. */
    private void startBluetooth() {
        if (Build.VERSION.SDK_INT < BluetoothPad.MIN_SDK) {
            setStatus(HomeScreen.ERROR, "Este teléfono no puede ser mando Bluetooth",
                    "Necesita Android 9 o más reciente, y este tiene Android " + Build.VERSION.RELEASE
                            + ". Úsalo en el modo mando, con cable o wifi.");
            return;
        }
        if (!hasNearbyPermission()) {
            requestPermissions(NEARBY_PERMISSIONS, REQUEST_NEARBY); // onRequestPermissionsResult() comes back here
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            setStatus(HomeScreen.ERROR, "Este teléfono no tiene Bluetooth", null);
            return;
        }
        boolean on;
        try {
            on = adapter.isEnabled();
        } catch (RuntimeException e) {
            on = false;
        }
        if (on) {
            beginBluetoothSession();
            return;
        }
        try {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQUEST_ENABLE_BLUETOOTH);
        } catch (ActivityNotFoundException | SecurityException e) {
            setStatus(HomeScreen.ERROR, "Falta encender el Bluetooth", "Enciéndelo en los ajustes y vuelve a intentar.");
        }
    }

    /** Granted at install up to Android 11; from Android 12 on, asked the first time. */
    private boolean hasNearbyPermission() {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        for (String p : NEARBY_PERMISSIONS) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_NEARBY || displayMode) {
            return;
        }
        if (hasNearbyPermission()) {
            startBluetooth();
        } else {
            setStatus(HomeScreen.ERROR, "Falta el permiso «Dispositivos cercanos»",
                    "Sin él, Android no deja que este teléfono actúe como mando Bluetooth. Se da en Ajustes, "
                            + "Aplicaciones, Pantalla Dual, Permisos.");
        }
    }

    private void beginBluetoothSession() {
        sessionGeneration++;
        bluetoothMode = true;
        controllerMode = true;
        emulatorMode = false;
        padMode = true;
        sessionOverUsb = false;
        mainModel = "";
        physicalPadMode = hasPhysicalGamepad();
        physicalPad.reset();
        lastPadReport = null;
        lastPadSentAt = 0;
        bluetoothState = -1;
        askedVisible = false;
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        showDisplay();
        showOverlay("Preparando el Bluetooth...");
        bluetoothPad = new BluetoothPad(this, bluetoothListener);
        bluetoothPad.start();
    }

    private final BluetoothPad.Listener bluetoothListener = new BluetoothPad.Listener() {
        @Override
        public void onState(int state, String host) {
            if (!bluetoothMode || !displayMode || bluetoothPad == null) {
                return;
            }
            bluetoothState = state;
            showBluetoothState(state, host);
        }
    };

    private void showBluetoothState(int state, String host) {
        String main = host != null ? "«" + host + "»" : "el teléfono principal";
        ui.removeCallbacks(hideOverlayLater);
        switch (state) {
            case BluetoothPad.STARTING:
                showOverlay("Preparando el Bluetooth...");
                break;
            case BluetoothPad.WAITING: {
                String name = bluetoothPad.localName();
                showOverlay("Falta vincularlo. En el teléfono principal o en la PC, abre los ajustes de "
                        + "Bluetooth, busca " + (name != null ? "«" + name + "»" : "este teléfono")
                        + " y vincúlalo. Acepta el código en los dos.", false);
                if (!askedVisible) {
                    askedVisible = true;
                    requestVisible(); // so the main phone's search finds it
                }
                break;
            }
            case BluetoothPad.CONNECTING:
                showOverlay("Conectando con " + main + "...");
                break;
            case BluetoothPad.CONNECTED:
                showOverlay("Listo. " + (host != null ? main : "El teléfono principal")
                        + " ya ve este teléfono como un mando.", false);
                ui.postDelayed(hideOverlayLater, 4000);
                break;
            case BluetoothPad.LOST:
                // A PC settles which services it uses when it pairs: paired before this mode, it has
                // no mando to connect, and only pairing again fixes it.
                showOverlay("Sin conexión con " + main + ". Toca un control para reconectar, o en ··· elige "
                        + "«Conectar con». Si es una PC que ya estaba vinculada antes de usar este modo, "
                        + "quita este teléfono de su lista de Bluetooth y vincúlalo otra vez.", false);
                break;
            case BluetoothPad.PAUSED:
                showOverlay("En pausa: Android suelta el mando cuando la app sale de la pantalla.");
                if (hasWindowFocus()) {
                    bluetoothPad.resume(); // still on screen (the Bluetooth service restarted, say)
                }
                break;
            case BluetoothPad.UNSUPPORTED:
                stopWithError("Este teléfono no puede ser mando Bluetooth", "Su sistema no trae el perfil "
                        + "HID Device de Android, que es lo que deja a un teléfono actuar como mando. Usa el "
                        + "modo mando, con cable o wifi, o prueba en otro teléfono.");
                break;
            case BluetoothPad.BUSY:
                stopWithError("Otra app usa el Bluetooth como mando o teclado",
                        "Android deja que solo una app a la vez actúe así. Ciérrala y vuelve a intentar.");
                break;
            case BluetoothPad.FAILED:
                stopWithError("El Bluetooth no aceptó el mando", "Apaga y enciende el Bluetooth y vuelve a intentar.");
                break;
            case BluetoothPad.BLUETOOTH_OFF:
                stopWithError("Se apagó el Bluetooth", null);
                break;
            default:
                break;
        }
    }

    /** Asks the system to show this phone in the main phone's or a PC's search for {@link #VISIBLE_SECONDS}. */
    private void requestVisible() {
        Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_SECONDS);
        try {
            startActivityForResult(intent, REQUEST_VISIBLE);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "No pude hacerlo visible: abre los ajustes de Bluetooth de este teléfono.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** The phones and PCs already paired with this one, to connect to one of them by hand. */
    private void chooseBluetoothHost() {
        final BluetoothPad bp = bluetoothPad;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (bp == null || adapter == null) {
            return;
        }
        ui.removeCallbacks(hideToolbarRunnable);
        final List<BluetoothDevice> devices = new ArrayList<BluetoothDevice>();
        List<String> names = new ArrayList<String>();
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    String name = d.getName();
                    devices.add(d);
                    names.add(name != null && !name.trim().isEmpty() ? name.trim() : "Sin nombre");
                }
            }
        } catch (RuntimeException e) {
            devices.clear();
        }
        if (devices.isEmpty()) {
            Toast.makeText(this, "Todavía no hay nada vinculado: vincula este teléfono desde el principal o "
                    + "desde la PC.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("¿Con cuál me conecto?")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (toolbar != null) {
                            toolbar.setVisibility(View.GONE);
                        }
                        bp.connect(devices.get(which));
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void stopWithError(String title, String detail) {
        stopSessionQuietly();
        showSetup();
        setStatus(HomeScreen.ERROR, title, detail);
    }

    private void stopSession(String message) {
        stopSessionQuietly();
        showSetup();
        if (message != null) {
            setStatus(HomeScreen.ERROR, "Se cerró la conexión", message);
        }
    }

    private void stopSessionQuietly() {
        sessionGeneration++;
        final Controller ctl = controller;
        final VideoDecoder dec = decoder;
        final ScrcpySession s = session;
        final Controller pc = padController;
        final ScrcpySession ps = padSession;
        final AdbConnection c = adb;
        stretchVideo = false;
        BluetoothPad bp = bluetoothPad;
        bluetoothPad = null;
        bluetoothMode = false;
        bluetoothState = -1;
        if (bp != null) {
            bp.stop(); // the main phone sees the gamepad leave
        }
        controller = null;
        decoder = null;
        session = null;
        padController = null;
        padSession = null;
        adb = null;
        apps = null;
        appsLoading = false;
        videoWidth = 0;
        videoHeight = 0;
        physicalPad.reset();
        lastPadReport = null;
        lastPadSentAt = 0;
        sessionNetwork = null;
        ui.removeCallbacks(padWatch);
        ui.removeCallbacks(padHeartbeat);
        ui.removeCallbacks(hideOverlayLater);
        releaseWifi();
        if (dec != null) {
            dec.stop(); // before the surface goes away
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (pc != null) {
                    pc.send(ControlMessages.uhidDestroy(HidGamepad.HID_ID));
                    pc.close();
                }
                if (ps != null) {
                    ps.close(); // the server also removes the HID device when its socket closes
                }
                if (ctl != null) {
                    ctl.close();
                }
                if (s != null) {
                    s.close();
                }
                if (c != null) {
                    c.close();
                }
            }
        }, "session-stop").start();
    }

    // ------------------------------------------------------------------ display page

    private void showDisplay() {
        home = null;
        displayMode = true;
        firstFrameShown = false;
        videoWidth = 0;
        videoHeight = 0;
        crop = null;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        applyImmersive();

        displayRoot = new FrameLayout(this);
        displayRoot.setBackgroundColor(Color.BLACK);

        surfaceView = null;
        if (!controllerMode) {
            surfaceView = new SurfaceView(this);
            surfaceView.getHolder().addCallback(surfaceCallback);
            displayRoot.addView(surfaceView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        }
        if (padMode) {
            // Transparent over the video; takes every touch and routes it.
            int style = controllerMode ? controllerStyle(prefs) : emulatorStyle(prefs);
            padView = new GamepadView(this, padListener, prefs.getBoolean(PREF_VIBRATE, true), style,
                    PadEditor.load(prefs, style));
            displayRoot.addView(padView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            padView = null;
            surfaceView.setOnTouchListener(touchListener);
        }

        overlayCard = new LinearLayout(this);
        overlayCard.setOrientation(LinearLayout.HORIZONTAL);
        overlayCard.setGravity(Gravity.CENTER_VERTICAL);
        overlayCard.setPadding(dp(8), dp(8), dp(8), dp(8));
        overlaySpinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        overlaySpinner.setIndeterminateTintList(ColorStateList.valueOf(SESSION_ACCENT));
        LinearLayout.LayoutParams spl = new LinearLayout.LayoutParams(dp(18), dp(18));
        spl.rightMargin = dp(12);
        overlayCard.addView(overlaySpinner, spl);
        overlayText = text("", 17, Color.WHITE, false);
        overlayText.setLineSpacing(0f, 1.2f);
        shadow(overlayText);
        overlayCard.addView(overlayText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        olp.leftMargin = dp(24);
        olp.rightMargin = dp(24);
        displayRoot.addView(overlayCard, olp);

        statsText = null;
        if (prefs.getBoolean(PREF_STATS, false)) {
            statsText = text("", 13, Color.WHITE, false);
            statsText.setFontFeatureSettings("tnum"); // figures of one width, so the numbers do not jump
            statsText.setPadding(dp(8), dp(4), dp(8), dp(4));
            shadow(statsText);
            // In controller mode the top middle holds the ··· button: the numbers go at the bottom.
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    (controllerMode ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL);
            slp.topMargin = dp(4);
            slp.bottomMargin = dp(4);
            displayRoot.addView(statsText, slp);
            ui.removeCallbacks(statsTick);
            ui.postDelayed(statsTick, 1000);
        }

        if (!padMode) { // with controls, ··· sits between SELECT and START
            TextView menu = text("···", 26, Color.WHITE, true);
            menu.setGravity(Gravity.CENTER);
            menu.setContentDescription("Menú");
            shadow(menu);
            menu.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleToolbar();
                }
            });
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(52), dp(44), Gravity.TOP | Gravity.END);
            mlp.topMargin = dp(2);
            mlp.rightMargin = dp(2);
            displayRoot.addView(menu, mlp);
        }

        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), 0, dp(8), 0);
        LayerDrawable barBg = new LayerDrawable(new Drawable[] {
                new ColorDrawable(SESSION_SURFACE), new ColorDrawable(SESSION_LINE)});
        barBg.setLayerGravity(1, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        barBg.setLayerHeight(1, Math.max(1, dp(1)));
        toolbar.setBackground(barBg);
        toolbar.setClickable(true); // touches on the strip do not reach the video under it
        if (emulatorMode || controllerMode) {
            TextView label = text(bluetoothMode ? "Bluetooth" : controllerMode ? "Modo mando" : "Modo emulador",
                    16, SESSION_TEXT2, false);
            label.setPadding(dp(8), 0, dp(8), 0);
            toolbar.addView(label);
            if (padView != null) {
                toolbar.addView(toolbarButton("Mover controles", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSessionEditor();
                    }
                }));
            }
            if (bluetoothMode) {
                toolbar.addView(toolbarButton("Hacer visible", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toolbar.setVisibility(View.GONE);
                        requestVisible();
                    }
                }));
                toolbar.addView(toolbarButton("Conectar con", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        chooseBluetoothHost();
                    }
                }));
            }
        } else {
            toolbar.addView(toolbarButton("Atrás", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Controller c = controller;
                    if (c != null) {
                        c.pressKey(ControlMessages.KEYCODE_BACK);
                    }
                    scheduleToolbarHide();
                }
            }));
            toolbar.addView(toolbarButton("Inicio", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Controller c = controller;
                    if (c != null) {
                        c.pressKey(ControlMessages.KEYCODE_HOME);
                    }
                    scheduleToolbarHide();
                }
            }));
            toolbar.addView(toolbarButton("Apps", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showAppPicker();
                }
            }));
        }
        cropButton = null;
        if (surfaceView != null && padView == null) {
            cropButton = toolbarButton("Recortar", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleCrop();
                }
            });
            toolbar.addView(cropButton);
            updateCropButton();
        }
        toolbar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        toolbar.addView(toolbarButton("Salir", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopSession(null);
            }
        }));
        toolbar.setVisibility(View.GONE);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.TOP);
        displayRoot.addView(toolbar, tlp);

        displayRoot.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            layoutSurface();
                        }
                    });
                }
            }
        });
        setContentView(displayRoot);
        updateBackInterception();
    }

    private final SurfaceHolder.Callback surfaceCallback = new SurfaceHolder.Callback() {
        @Override
        public void surfaceCreated(SurfaceHolder holder) {
            currentSurface = holder.getSurface();
            VideoDecoder d = decoder;
            if (d != null) {
                d.setSurface(currentSurface);
                Controller c = controller;
                if (c != null) {
                    c.resetVideo(); // the new decoder needs a fresh config and key frame
                }
            }
        }

        @Override
        public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            // MediaCodec scales to whatever size the surface has.
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder holder) {
            currentSurface = null;
            VideoDecoder d = decoder;
            if (d != null) {
                d.setSurface(null);
            }
        }
    };

    private final View.OnTouchListener touchListener = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent e) {
            Controller c = controller;
            int vw = videoWidth;
            int vh = videoHeight;
            if (c == null || vw <= 0 || vh <= 0 || v.getWidth() == 0 || v.getHeight() == 0) {
                return true;
            }
            float sx = vw / (float) v.getWidth();
            float sy = vh / (float) v.getHeight();
            int i;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    i = e.getActionIndex();
                    c.touch(ControlMessages.ACTION_DOWN, e.getPointerId(i), clamp(e.getX(i) * sx, vw),
                            clamp(e.getY(i) * sy, vh), vw, vh, pressure(e, i));
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                    i = e.getActionIndex();
                    c.touch(ControlMessages.ACTION_UP, e.getPointerId(i), clamp(e.getX(i) * sx, vw),
                            clamp(e.getY(i) * sy, vh), vw, vh, 0f);
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (i = 0; i < e.getPointerCount(); i++) {
                        c.touch(ControlMessages.ACTION_MOVE, e.getPointerId(i), clamp(e.getX(i) * sx, vw),
                                clamp(e.getY(i) * sy, vh), vw, vh, pressure(e, i));
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    for (i = 0; i < e.getPointerCount(); i++) {
                        c.touch(ControlMessages.ACTION_UP, e.getPointerId(i), clamp(e.getX(i) * sx, vw),
                                clamp(e.getY(i) * sy, vh), vw, vh, 0f);
                    }
                    break;
                default:
                    break;
            }
            return true;
        }
    };

    private final GamepadView.Listener padListener = new GamepadView.Listener() {
        @Override
        public void onLayoutChanged(PadLayout layout) {
            ui.post(new Runnable() { // not during the layout pass that called us
                @Override
                public void run() {
                    layoutSurface();
                }
            });
        }

        @Override
        public void onPadReport(byte[] report) {
            sendPadReport(report);
        }

        @Override
        public void onVideoTouch(int action, int pointerId, int x, int y) {
            Controller c = controller;
            int vw = videoWidth;
            int vh = videoHeight;
            if (c != null && vw > 0 && vh > 0) {
                c.touch(action, pointerId, x, y, vw, vh, action == ControlMessages.ACTION_UP ? 0f : 1f);
            }
        }

        @Override
        public void onMenu() {
            toggleToolbar();
        }

        @Override
        public void onEdited(int style, PadCustom custom) {
            // the session's controls are never edited in place: PadEditor saves its own
        }

        @Override
        public void onSelected(String partId) {
        }
    };

    // ------------------------------------------------------------------ moving the controls

    static int controllerStyle(SharedPreferences prefs) {
        int s = prefs.getInt(PREF_CONTROLLER_STYLE, PadLayout.STYLE_SWITCH);
        return PadLayout.isControllerStyle(s) ? s : PadLayout.STYLE_SWITCH;
    }

    static int emulatorStyle(SharedPreferences prefs) {
        return prefs.getInt(PREF_STYLE, PadLayout.STYLE_3DS) == PadLayout.STYLE_DS
                ? PadLayout.STYLE_DS : PadLayout.STYLE_3DS;
    }

    private int[] landscapeSize() {
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        return new int[]{Math.max(m.widthPixels, m.heightPixels), Math.min(m.widthPixels, m.heightPixels)};
    }

    /** From the first page: every layout, without a session. */
    private void showPadEditor() {
        home = null;
        editorMode = true;
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        applyImmersive();
        int[] size = landscapeSize();
        PadEditor editor = new PadEditor(this, prefs, controllerStyle(prefs), true, size[0], size[1],
                new PadEditor.Host() {
                    @Override
                    public void onEditorDone(int style) {
                        showSetup();
                    }
                });
        setContentView(editor.view());
        updateBackInterception();
    }

    /** Over a session: the layout in use; the main phone gets a released gamepad meanwhile. */
    private void openSessionEditor() {
        if (padView == null || displayRoot == null || sessionEditor != null) {
            return;
        }
        if (toolbar != null) {
            toolbar.setVisibility(View.GONE);
        }
        ui.removeCallbacks(hideToolbarRunnable);
        padView.releaseAll();
        int[] size = landscapeSize();
        sessionEditor = new PadEditor(this, prefs, padView.getStyle(), false, size[0], size[1],
                new PadEditor.Host() {
                    @Override
                    public void onEditorDone(int style) {
                        closeSessionEditor();
                    }
                });
        displayRoot.addView(sessionEditor.view(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void closeSessionEditor() {
        PadEditor editor = sessionEditor;
        sessionEditor = null;
        if (editor == null) {
            return;
        }
        if (displayRoot != null) {
            displayRoot.removeView(editor.view());
        }
        if (padView != null) {
            padView.setCustom(PadEditor.load(prefs, padView.getStyle()));
        }
    }

    /**
     * One report for the virtual gamepad: the on-screen controls ({@code screen}, or their current
     * state if null) together with the physical pad. Repeats are not sent.
     */
    private void sendPadReport(byte[] screen) {
        Controller c = padController;
        BluetoothPad bp = bluetoothPad;
        if (c == null && bp == null) {
            return;
        }
        byte[] base = screen != null ? screen : padView != null ? padView.currentReport() : HidGamepad.neutralReport();
        byte[] report = HidGamepad.merge(base, physicalPad.report());
        if (lastPadReport != null && Arrays.equals(lastPadReport, report)) {
            return;
        }
        lastPadReport = report;
        lastPadSentAt = SystemClock.uptimeMillis();
        if (bp != null) {
            bp.send(report);
        } else {
            c.send(ControlMessages.uhidInput(HidGamepad.HID_ID, report));
        }
    }

    /** The physical gamepad changed: to the main phone, and lit on the screen in controller mode. */
    private void physicalPadChanged() {
        if (padView != null) {
            padView.setPhysicalState(physicalPad.buttons(), physicalPad.hat(), physicalPad.leftX(),
                    physicalPad.leftY(), physicalPad.rightX(), physicalPad.rightY());
        }
        sendPadReport(null);
    }

    /** A gamepad or joystick attached to this phone (not one of the system's virtual devices). */
    private static boolean hasPhysicalGamepad() {
        return physicalGamepadName() != null;
    }

    /** Its name ("Moto Gamepad", or empty if it has none), or null if there is no gamepad. */
    static String physicalGamepadName() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && isGamepad(d.getSources())) {
                return d.getName() == null ? "" : d.getName().trim();
            }
        }
        return null;
    }

    private static boolean isGamepad(int sources) {
        return (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    private static boolean fromGamepad(InputDevice device, int eventSource) {
        return isGamepad(eventSource) || device != null && !device.isVirtual() && isGamepad(device.getSources());
    }

    /**
     * Buttons of a gamepad on this phone, in emulator and controller mode: they go to the main phone
     * through the virtual gamepad. Taking them also keeps Android from turning B into Back and A into
     * a tap. Home opens this app's menu in emulator mode; in controller mode it is one more button.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (displayMode && (emulatorMode || controllerMode) && fromGamepad(event.getDevice(), event.getSource())) {
            int code = event.getKeyCode();
            if (!controllerMode && PhysicalPad.isMenuKey(code)) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    toggleToolbar();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN || event.getAction() == KeyEvent.ACTION_UP) {
                // Held buttons also arrive as repeats: same state, and the report is not sent twice.
                if (physicalPad.key(code, event.getAction() == KeyEvent.ACTION_DOWN)) {
                    physicalPadChanged();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** Sticks, d-pad as a hat and analog triggers of a gamepad on this phone. */
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (displayMode && (emulatorMode || controllerMode) && event.getActionMasked() == MotionEvent.ACTION_MOVE
                && (event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            InputDevice d = event.getDevice();
            // Right stick: Z/RZ on most pads, RX/RY on some.
            boolean zStick = d == null || d.getMotionRange(MotionEvent.AXIS_Z, event.getSource()) != null;
            physicalPad.axes(
                    stick(event, d, MotionEvent.AXIS_X),
                    stick(event, d, MotionEvent.AXIS_Y),
                    stick(event, d, zStick ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX),
                    stick(event, d, zStick ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY),
                    event.getAxisValue(MotionEvent.AXIS_HAT_X),
                    event.getAxisValue(MotionEvent.AXIS_HAT_Y),
                    Math.max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
                    Math.max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)));
            physicalPadChanged();
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    /** A stick axis with its dead zone: the device's own "flat" range, and never less than 8 %. */
    private static float stick(MotionEvent event, InputDevice device, int axis) {
        float value = event.getAxisValue(axis);
        float flat = 0.08f;
        if (device != null) {
            InputDevice.MotionRange range = device.getMotionRange(axis, event.getSource());
            if (range != null) {
                flat = Math.max(flat, range.getFlat());
            }
        }
        return Math.abs(value) > flat ? value : 0f;
    }

    private static int clamp(float value, int size) {
        return (int) Math.max(0f, Math.min(value, size - 1));
    }

    private static float pressure(MotionEvent e, int index) {
        float p = e.getPressure(index);
        return p > 0f ? Math.min(p, 1f) : 1f;
    }

    private void layoutSurface() {
        if (surfaceView == null || displayRoot == null) {
            return;
        }
        if (padMode) {
            layoutSurfaceInPad();
            return;
        }
        int cw = displayRoot.getWidth();
        int ch = displayRoot.getHeight();
        if (cw == 0 || ch == 0) {
            return;
        }
        int w = cw;
        int h = ch;
        int left = 0;
        int top = 0;
        int gravity = Gravity.CENTER;
        if (crop != null && videoWidth > 0 && videoHeight > 0) {
            // The picture inside the black fills the screen, stretched or keeping its shape as the
            // whole frame would, and the black hangs off the edges. Touches still land right: they
            // are scaled by the view's size, which still spans the whole frame.
            float cutW = crop[2] - crop[0];
            float cutH = crop[3] - crop[1];
            float targetW = cw;
            float targetH = ch;
            if (!stretchVideo) {
                float pictureW = cutW * videoWidth;
                float pictureH = cutH * videoHeight;
                float scale = Math.min(cw / pictureW, ch / pictureH);
                targetW = pictureW * scale;
                targetH = pictureH * scale;
            }
            float viewW = targetW / cutW;
            float viewH = targetH / cutH;
            w = Math.round(viewW);
            h = Math.round(viewH);
            left = Math.round((cw - targetW) / 2f - crop[0] * viewW);
            top = Math.round((ch - targetH) / 2f - crop[1] * viewH);
            gravity = Gravity.TOP | Gravity.LEFT;
        } else if (!stretchVideo && videoWidth > 0 && videoHeight > 0) {
            // Stretched: the whole screen. Touches still land right: they are scaled by the view's size.
            float scale = Math.min(cw / (float) videoWidth, ch / (float) videoHeight);
            w = Math.round(videoWidth * scale);
            h = Math.round(videoHeight * scale);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (lp.width != w || lp.height != h || lp.leftMargin != left || lp.topMargin != top
                || lp.gravity != gravity) {
            lp.width = w;
            lp.height = h;
            lp.leftMargin = left;
            lp.topMargin = top;
            lp.gravity = gravity;
            surfaceView.setLayoutParams(lp);
        }
    }

    /**
     * «Recortar»: measures the black around the picture on the frame on screen now and lets the
     * picture fill the screen. Again: the whole frame back.
     */
    private void toggleCrop() {
        scheduleToolbarHide();
        if (crop != null) {
            crop = null;
            updateCropButton();
            layoutSurface();
            return;
        }
        SurfaceView view = surfaceView;
        if (view == null || !firstFrameShown || videoWidth <= 0 || videoHeight <= 0) {
            Toast.makeText(this, "Todavía no hay imagen que recortar.", Toast.LENGTH_SHORT).show();
            return;
        }
        // A small copy is enough to find the edges: a column is half a percent of the width.
        int w = 200;
        int h = Math.max(24, Math.round(w * videoHeight / (float) videoWidth));
        final Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final int generation = sessionGeneration;
        try {
            PixelCopy.request(view, frame, new PixelCopy.OnPixelCopyFinishedListener() {
                @Override
                public void onPixelCopyFinished(int result) {
                    onFrameCopied(frame, result, generation);
                }
            }, ui);
        } catch (IllegalArgumentException e) {
            frame.recycle(); // the surface is gone: the session is ending
        }
    }

    private void onFrameCopied(Bitmap frame, int result, int generation) {
        if (generation != sessionGeneration || surfaceView == null || result != PixelCopy.SUCCESS) {
            if (generation == sessionGeneration && surfaceView != null) {
                Toast.makeText(this, "No pude leer la imagen para recortarla.", Toast.LENGTH_LONG).show();
            }
            frame.recycle();
            return;
        }
        int w = frame.getWidth();
        int h = frame.getHeight();
        int[] pixels = new int[w * h];
        frame.getPixels(pixels, 0, w, 0, 0, w, h);
        frame.recycle();
        float[] picture = BlackBorders.find(pixels, w, h);
        if (picture == null) {
            Toast.makeText(this, "La imagen está casi toda negra: prueba cuando se vea algo en ella.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (BlackBorders.isWhole(picture)) {
            Toast.makeText(this, "No hay bordes negros que recortar.", Toast.LENGTH_SHORT).show();
            return;
        }
        crop = picture;
        updateCropButton();
        layoutSurface();
    }

    private void updateCropButton() {
        if (cropButton != null) {
            cropButton.setText(crop != null ? "Sin recorte" : "Recortar");
            cropButton.setContentDescription(crop != null ? "Quitar el recorte" : "Recortar los bordes negros");
        }
    }

    /** The video goes in the bottom-screen rectangle that the controls leave free. */
    private void layoutSurfaceInPad() {
        PadLayout l = padView != null ? padView.getLayout() : null;
        if (l == null) {
            return;
        }
        int w = l.videoWidth;
        int h = l.videoHeight;
        if (videoWidth > 0 && videoHeight > 0) {
            float scale = Math.min(l.videoWidth / (float) videoWidth, l.videoHeight / (float) videoHeight);
            w = Math.round(videoWidth * scale);
            h = Math.round(videoHeight * scale);
        }
        int left = l.videoLeft + (l.videoWidth - w) / 2;
        int top = l.videoTop + (l.videoHeight - h) / 2;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        int gravity = Gravity.TOP | Gravity.LEFT;
        if (lp.width != w || lp.height != h || lp.leftMargin != left || lp.topMargin != top || lp.gravity != gravity) {
            lp.width = w;
            lp.height = h;
            lp.leftMargin = left;
            lp.topMargin = top;
            lp.gravity = gravity;
            surfaceView.setLayoutParams(lp);
        }
    }

    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void toggleToolbar() {
        if (toolbar == null) {
            return;
        }
        if (toolbar.getVisibility() == View.VISIBLE) {
            toolbar.setVisibility(View.GONE);
        } else {
            toolbar.setVisibility(View.VISIBLE);
            scheduleToolbarHide();
        }
    }

    private void scheduleToolbarHide() {
        ui.removeCallbacks(hideToolbarRunnable);
        ui.postDelayed(hideToolbarRunnable, 5000);
    }

    /** "el teléfono principal (Samsung SM-S921B)", or without the model while it is unknown. */
    private String mainLabel(boolean capital) {
        String base = capital ? "El teléfono principal" : "el teléfono principal";
        String model = mainModel;
        return model.isEmpty() ? base : base + " (" + model + ")";
    }

    /** Refreshes the statistics once a second while they are on screen. */
    private final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            TextView t = statsText;
            if (t == null || t.getParent() == null || displayRoot == null) {
                return;
            }
            BluetoothPad bp = bluetoothPad;
            String network = bp != null ? null : networkSummary();
            if (bp != null) {
                t.setText("Bluetooth: " + bp.takeSentCount() + " reportes en el último segundo");
            } else if (controllerMode) {
                t.setText("red, ida y vuelta: " + (network != null ? network : "sin datos todavía"));
            } else {
                VideoDecoder d = decoder;
                String video = d != null ? d.getStats().snapshot() : "esperando video...";
                t.setText(network != null ? video + "\nred, ida y vuelta: " + network : video);
            }
            ui.postDelayed(this, 1000);
        }
    };

    /**
     * Round trips of the control messages over the last second: the gamepad's stream if there is
     * one, otherwise the touches'. Null while nothing was sent.
     */
    private String networkSummary() {
        ScrcpySession ps = padSession;
        ScrcpySession s = session;
        String pad = ps != null ? ps.controlRoundTrips().takeSummary() : null;
        String touches = s != null ? s.controlRoundTrips().takeSummary() : null;
        return pad != null ? pad : touches;
    }

    /** Message card over the video; the spinner shows while something is still being set up. */
    private void showOverlay(String message) {
        showOverlay(message, true);
    }

    private void showOverlay(String message, boolean busy) {
        if (overlayText != null) {
            overlayText.setText(message);
            overlaySpinner.setVisibility(busy ? View.VISIBLE : View.GONE);
            overlayCard.setVisibility(View.VISIBLE);
        }
    }

    private void hideOverlay() {
        if (overlayCard != null) {
            overlayCard.setVisibility(View.GONE);
        }
    }

    private void overlay(final int generation, final String message) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (generation == sessionGeneration) {
                    showOverlay(message);
                }
            }
        });
    }

    private void showAppPicker() {
        final Controller c = controller;
        if (c == null) {
            return;
        }
        final List<AppListParser.App> all = apps;
        if (all == null) {
            Toast.makeText(this, appsLoading ? "Cargando la lista de apps del teléfono principal..."
                    : "No se pudo leer la lista de apps del teléfono principal.", Toast.LENGTH_SHORT).show();
            return;
        }
        ui.removeCallbacks(hideToolbarRunnable);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText search = new EditText(this);
        search.setHint("Buscar");
        search.setSingleLine(true);
        box.addView(search);
        final List<AppListParser.App> shown = new ArrayList<AppListParser.App>(all);
        final ArrayAdapter<AppListParser.App> adapter = new ArrayAdapter<AppListParser.App>(
                this, android.R.layout.simple_list_item_1, shown);
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));

        final AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Abrir en esta pantalla")
                .setView(box)
                .setNegativeButton("Cerrar", null)
                .create();
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (AppListParser.App a : all) {
                    if (q.isEmpty() || a.name.toLowerCase(Locale.ROOT).contains(q) || a.packageName.contains(q)) {
                        shown.add(a);
                    }
                }
                adapter.notifyDataSetChanged();
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppListParser.App app = shown.get(position);
                c.startApp(app.packageName);
                dialog.dismiss();
                if (toolbar != null) {
                    toolbar.setVisibility(View.GONE);
                }
                Toast.makeText(MainActivity.this, "Abriendo " + app.name, Toast.LENGTH_SHORT).show();
            }
        });
        dialog.show();
    }

    // ------------------------------------------------------------------ small helpers

    private void setStatus(int kind, String title, String detail) {
        if (home != null) {
            home.setStatus(kind, title, detail);
        }
    }

    private TextView text(String value, int sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(medium ? Fonts.medium(this) : Fonts.regular(this));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0f, 1.15f);
        return t;
    }

    /** Text straight over the video, legible on light and dark frames alike. */
    private void shadow(TextView t) {
        t.setShadowLayer(dp(3), 0, dp(1), Color.argb(170, 0, 0, 0));
    }

    /** A page in the browser; without one, the address in a toast so it can be typed. */
    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    private TextView toolbarButton(String label, View.OnClickListener listener) {
        TextView b = text(label, 16, label.equals("Salir") ? SESSION_ERROR : Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), null,
                new ColorDrawable(Color.WHITE)));
        b.setOnClickListener(listener);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)));
        return b;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
