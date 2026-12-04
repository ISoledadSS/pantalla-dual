// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.AdbTransport;
import io.github.isoledadss.dualscreen.pad.HidGamepad;
import io.github.isoledadss.dualscreen.pad.PadLayout;
import io.github.isoledadss.dualscreen.scrcpy.AppListParser;
import io.github.isoledadss.dualscreen.scrcpy.ControlMessages;
import io.github.isoledadss.dualscreen.scrcpy.Controller;
import io.github.isoledadss.dualscreen.scrcpy.DeviceInfo;
import io.github.isoledadss.dualscreen.scrcpy.ScrcpySession;
import io.github.isoledadss.dualscreen.scrcpy.VideoPacketReader;

/**
 * Single screen app: a setup page, then a full-screen view of the main phone's virtual display.
 * Everything that touches USB runs off the UI thread; results come back through {@link #ui}.
 */
public final class MainActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "io.github.isoledadss.dualscreen.USB_PERMISSION";
    private static final int REQUEST_PICK_SERVER = 1;

    private static final int BG = Color.rgb(16, 24, 38);
    private static final int ACCENT = Color.rgb(46, 196, 182);
    private static final int MUTED = Color.rgb(170, 180, 195);

    private static final String PREFS = "ajustes";
    private static final String PREF_PAD = "controles";
    private static final String PREF_VIBRATE = "vibrar";
    private static final String PREF_STYLE = "diseno";
    private static final String PREF_STATS = "estadisticas";

    private static final String HELP = "Dos papeles:\n"
            + "Principal: el teléfono donde corren las apps y los emuladores (Android 10 o superior). No "
            + "necesita esta app, solo la depuración USB.\n"
            + "Secundaria: este teléfono (Android 7 o superior), con la app y el adaptador OTG. Es el anfitrión "
            + "USB: alimenta el cable y muestra la pantalla.\n\n"
            + "Antes de conectar:\n"
            + "1. En el principal: Opciones de desarrollador, Depuración USB activada. En Samsung, apaga también "
            + "Auto Blocker.\n"
            + "2. En este teléfono: adaptador OTG (USB-C a USB-A) y un cable USB-A a USB-C que transmita datos. "
            + "Con un cable C a C los papeles USB los negocian los teléfonos y pueden quedar al revés.\n"
            + "3. La primera vez, el principal pregunta «¿Permitir depuración USB?». Marca «Permitir siempre» y acepta.\n\n"
            + "Modo emulador: en el principal abre Azahar (3DS) o el fork de melonDS con doble pantalla (DS) y "
            + "elige la pantalla de abajo para la pantalla secundaria.\n\n"
            + "Controles: con la casilla activada, este teléfono muestra la pantalla de abajo rodeada de "
            + "controles (diseño 3DS o DS). El principal los ve como un mando real. En Azahar: Ajustes, "
            + "Controles, «Mapeo de Mando Automático», y toca A aquí cuando lo pida (si tu versión no lo tiene, "
            + "asigna cada botón tocándolo aquí); luego, en el menú del juego, apaga «Mostrar superposición de "
            + "controles». En melonDS asigna cada botón en su configuración de entrada.\n\n"
            + "Durante el uso: en pantalla extendida, el botón Atrás de este teléfono es el Atrás del principal; "
            + "en modo emulador abre el menú (también con el botón ···).\n\n"
            + "Seguridad: mientras está conectado, este teléfono controla el principal con permisos de "
            + "depuración. Al terminar, apaga la depuración USB (y en Samsung vuelve a encender Auto Blocker).\n\n"
            + "Código abierto, licencia Apache 2.0: github.com/ISoledadSS/pantalla-dual. Usa el servidor de "
            + "scrcpy (Apache 2.0, Genymobile).";

    private Handler ui;
    private UsbManager usbManager;
    private SharedPreferences prefs;

    // Setup page
    private TextView serverStatus;
    private TextView statusText;
    private Button downloadButton;
    private Button pickButton;

    // Display page
    private boolean displayMode;
    private FrameLayout displayRoot;
    private SurfaceView surfaceView;
    private TextView overlayText;
    private TextView statsText;
    private LinearLayout toolbar;
    private Surface currentSurface;
    private GamepadView padView;

    // Session state; the generation number discards callbacks from finished sessions.
    private int sessionGeneration;
    private boolean emulatorMode;
    /** Emulator mode with the on-screen controls (4:3 bottom screen in the middle). */
    private boolean padMode;
    private boolean pendingEmulatorMode;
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
                    emulatorMode = pendingEmulatorMode;
                    beginSession(device);
                } else if (!granted) {
                    setStatus("Sin el permiso USB no puedo hablar con el teléfono principal.");
                }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (displayMode) {
                    stopSession("Se desconectó el cable.");
                }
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
        registerReceiver(usbReceiver, filter);
        showSetup();
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(getIntent().getAction())) {
            setStatus("Teléfono principal conectado. Elige un modo.");
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction()) && !displayMode) {
            setStatus("Teléfono principal conectado. Elige un modo.");
        }
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(usbReceiver);
        stopSessionQuietly();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && displayMode) {
            applyImmersive();
        }
    }

    @Override
    public void onBackPressed() {
        if (displayMode) {
            Controller c = controller;
            if (c == null) {
                stopSession(null); // still connecting: back cancels
            } else if (emulatorMode) {
                // A BACK key on the emulator's presentation window could close the bottom screen.
                toggleToolbar();
            } else {
                c.pressKey(ControlMessages.KEYCODE_BACK);
            }
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ setup page

    private void showSetup() {
        displayMode = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        displayRoot = null;
        surfaceView = null;
        overlayText = null;
        statsText = null;
        ui.removeCallbacks(statsTick);
        toolbar = null;
        currentSurface = null;
        padView = null;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column);

        column.addView(text("Pantalla Dual", 28, Color.WHITE, true));
        column.addView(text("Usa este teléfono como segunda pantalla de otro Android, por cable USB.", 15, MUTED,
                false));
        column.addView(spacer(16));

        serverStatus = text("", 14, Color.WHITE, false);
        column.addView(serverStatus);
        downloadButton = button("Descargar servidor scrcpy " + ServerFile.VERSION + " (una vez, con Wi-Fi)", false);
        downloadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                downloadServer();
            }
        });
        column.addView(downloadButton);
        pickButton = button("Elegir el archivo del servidor", false);
        pickButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickServerFile();
            }
        });
        column.addView(pickButton);
        column.addView(spacer(12));

        Button extended = button("Pantalla extendida", true);
        extended.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startMode(false);
            }
        });
        column.addView(extended);
        Button emulator = button("Modo emulador (pantalla de abajo)", true);
        emulator.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startMode(true);
            }
        });
        column.addView(emulator);
        column.addView(checkBox("Controles en esta pantalla (modo emulador)", PREF_PAD, true));
        column.addView(styleChoice());
        column.addView(checkBox("Vibrar al pulsar los controles", PREF_VIBRATE, true));
        column.addView(checkBox("Mostrar estadísticas de video (latencia)", PREF_STATS, false));
        column.addView(spacer(12));

        statusText = text("", 15, ACCENT, false);
        column.addView(statusText);
        column.addView(spacer(12));
        column.addView(text(HELP, 13, MUTED, false));
        column.addView(spacer(12));
        column.addView(text("¿Este es el teléfono principal? Aquí no hace falta la app: activa la depuración "
                + "USB y conecta el otro teléfono con el adaptador OTG.", 13, MUTED, false));
        Button developer = button("Abrir opciones de desarrollador", false);
        developer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeveloperOptions();
            }
        });
        column.addView(developer);

        setContentView(scroll);
        refreshServerStatus();
    }

    private void refreshServerStatus() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ready = ServerFile.isReady(MainActivity.this);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (serverStatus == null) {
                            return;
                        }
                        if (ready) {
                            serverStatus.setText("Servidor scrcpy " + ServerFile.VERSION + ": listo y verificado.");
                            downloadButton.setVisibility(View.GONE);
                            pickButton.setVisibility(View.GONE);
                        } else {
                            serverStatus.setText("Falta el servidor oficial de scrcpy " + ServerFile.VERSION
                                    + ". Se descarga una sola vez y se verifica su huella SHA-256.");
                            downloadButton.setVisibility(View.VISIBLE);
                            pickButton.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        }).start();
    }

    private void downloadServer() {
        downloadButton.setEnabled(false);
        setStatus("Descargando el servidor desde GitHub...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                try {
                    ServerFile.download(MainActivity.this, new ServerFile.Progress() {
                        @Override
                        public void onProgress(final int bytes) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    setStatus("Descargando... " + (bytes / 1024) + " KB");
                                }
                            });
                        }
                    });
                    result = "Servidor descargado y verificado.";
                } catch (IOException e) {
                    result = "No se pudo descargar: " + e.getMessage()
                            + ". Conecta este teléfono a Wi-Fi o usa «Elegir el archivo».";
                }
                final String message = result;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (downloadButton != null) {
                            downloadButton.setEnabled(true);
                        }
                        setStatus(message);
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
            setStatus("No hay un selector de archivos disponible.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_SERVER || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        setStatus("Verificando el archivo...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                try {
                    ServerFile.importFrom(MainActivity.this, uri);
                    result = "Servidor verificado y guardado.";
                } catch (IOException e) {
                    result = e.getMessage();
                }
                final String message = result;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(message);
                        refreshServerStatus();
                    }
                });
            }
        }).start();
    }

    private void startMode(boolean emulator) {
        if (displayMode) {
            return;
        }
        if (!ServerFile.isReady(this)) {
            setStatus("Primero descarga el servidor (botón de arriba).");
            return;
        }
        UsbDevice device = null;
        boolean somethingAttached = false;
        for (UsbDevice d : usbManager.getDeviceList().values()) {
            somethingAttached = true;
            if (UsbAdbTransport.findAdbInterface(d) != null) {
                device = d;
                break;
            }
        }
        if (device == null) {
            setStatus(somethingAttached
                    ? "Veo el teléfono principal, pero sin depuración USB. Actívala en Opciones de desarrollador "
                    + "(en Samsung, apaga también Auto Blocker)."
                    : "No encuentro el teléfono principal. Revisa el adaptador OTG en este teléfono y que el cable "
                    + "transmita datos.");
            return;
        }
        if (usbManager.hasPermission(device)) {
            emulatorMode = emulator;
            beginSession(device);
        } else {
            pendingEmulatorMode = emulator;
            Intent i = new Intent(ACTION_USB_PERMISSION);
            i.setPackage(getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT);
            usbManager.requestPermission(device, pi);
            setStatus("Acepta el permiso de USB en esta pantalla.");
        }
    }

    // ------------------------------------------------------------------ session

    private void beginSession(final UsbDevice device) {
        final int generation = ++sessionGeneration;
        mainModel = "";
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int shortSide = Math.min(m.widthPixels, m.heightPixels);
        int longSide = Math.max(m.widthPixels, m.heightPixels);

        final ScrcpySession.Config config = new ScrcpySession.Config();
        config.dpi = m.densityDpi;
        padMode = emulatorMode && prefs.getBoolean(PREF_PAD, true);
        final boolean withPad = padMode;
        if (emulatorMode) {
            if (padMode) {
                // 4:3 like the 3DS/DS bottom screen, sized to the space between the controls.
                int[] size = PadLayout.videoSize(longSide, shortSide);
                config.width = size[0];
                config.height = size[1];
            } else {
                config.width = longSide;
                config.height = shortSide;
            }
            config.systemDecorations = false;
            config.imeLocal = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            config.width = shortSide;
            config.height = longSide;
            config.systemDecorations = true;
            config.imeLocal = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }

        showDisplay();
        showOverlay("Conectando con el teléfono principal...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                runSession(device, config, withPad, generation);
            }
        }, "session-start").start();
    }

    private void runSession(UsbDevice device, ScrcpySession.Config config, boolean withPad, final int generation) {
        AdbConnection connection = null;
        ScrcpySession newSession = null;
        ScrcpySession newPadSession = null;
        Controller newPadController = null;
        try {
            AdbTransport transport = UsbAdbTransport.open(usbManager, device);
            KeystoreAdbSigner signer = KeystoreAdbSigner.loadOrCreate("PantallaDual@" + Build.MODEL);
            connection = AdbConnection.connect(transport, signer, new AdbConnection.AuthListener() {
                @Override
                public void onAuthorizationRequested() {
                    overlay(generation, "En el teléfono principal aparece «¿Permitir depuración USB?». "
                            + "Marca «Permitir siempre» y toca Permitir.");
                }
            }, 120000);
            final byte[] jar = ServerFile.load(this);
            if (jar == null) {
                throw new IOException("Falta el servidor scrcpy");
            }
            DeviceInfo info = null;
            try {
                info = DeviceInfo.query(connection);
            } catch (IOException e) {
                // not essential: the server reports what it cannot do
            }
            mainModel = info != null ? info.displayName() : "";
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
                        if (padView != null) {
                            // Fingers may already be on the controls.
                            pc.send(ControlMessages.uhidInput(HidGamepad.HID_ID, padView.currentReport()));
                        }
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
                    showOverlay(!emulatorMode
                            ? "Pantalla lista. Toca ··· y luego Apps para abrir aquí una app del teléfono principal."
                            : pc != null
                            ? "Listo. Abre el emulador en " + name + ": la pantalla de abajo aparecerá aquí. "
                            + "Los controles ya funcionan como un mando conectado al teléfono principal."
                            : "Listo. Abre el emulador en " + name + ": la pantalla de abajo aparecerá aquí.");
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

    private void stopSession(String message) {
        stopSessionQuietly();
        showSetup();
        if (message != null) {
            setStatus(message);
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
        displayMode = true;
        firstFrameShown = false;
        videoWidth = 0;
        videoHeight = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersive();

        displayRoot = new FrameLayout(this);
        displayRoot.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(surfaceCallback);
        displayRoot.addView(surfaceView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        if (padMode) {
            // Transparent over the video; takes every touch and routes it.
            padView = new GamepadView(this, padListener, prefs.getBoolean(PREF_VIBRATE, true),
                    prefs.getInt(PREF_STYLE, PadLayout.STYLE_3DS));
            displayRoot.addView(padView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            padView = null;
            surfaceView.setOnTouchListener(touchListener);
        }

        overlayText = text("", 16, Color.WHITE, false);
        overlayText.setGravity(Gravity.CENTER);
        overlayText.setPadding(dp(18), dp(14), dp(18), dp(14));
        overlayText.setBackground(rounded(Color.argb(200, 16, 24, 38), dp(12)));
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        olp.leftMargin = dp(24);
        olp.rightMargin = dp(24);
        displayRoot.addView(overlayText, olp);

        statsText = null;
        if (prefs.getBoolean(PREF_STATS, false)) {
            statsText = text("", 11, Color.WHITE, false);
            statsText.setTypeface(Typeface.MONOSPACE);
            statsText.setPadding(dp(8), dp(4), dp(8), dp(4));
            statsText.setBackground(rounded(Color.argb(150, 0, 0, 0), dp(8)));
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            slp.topMargin = dp(4);
            displayRoot.addView(statsText, slp);
            ui.removeCallbacks(statsTick);
            ui.postDelayed(statsTick, 1000);
        }

        if (!padMode) { // with controls, ··· sits between SELECT and START
            TextView menu = text("···", 20, Color.WHITE, true);
            menu.setGravity(Gravity.CENTER);
            menu.setBackground(rounded(Color.argb(110, 0, 0, 0), dp(18)));
            menu.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleToolbar();
                }
            });
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(44), dp(36), Gravity.TOP | Gravity.END);
            mlp.topMargin = dp(6);
            mlp.rightMargin = dp(6);
            displayRoot.addView(menu, mlp);
        }

        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(dp(6), dp(6), dp(6), dp(6));
        toolbar.setBackground(rounded(Color.argb(220, 16, 24, 38), dp(14)));
        if (!emulatorMode) {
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
        toolbar.addView(toolbarButton("Salir", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopSession(null);
            }
        }));
        toolbar.setVisibility(View.GONE);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = dp(48);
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
            Controller c = padController;
            if (c != null) {
                c.send(ControlMessages.uhidInput(HidGamepad.HID_ID, report));
            }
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
    };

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
        if (videoWidth > 0 && videoHeight > 0) {
            float scale = Math.min(cw / (float) videoWidth, ch / (float) videoHeight);
            w = Math.round(videoWidth * scale);
            h = Math.round(videoHeight * scale);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            lp.gravity = Gravity.CENTER;
            surfaceView.setLayoutParams(lp);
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
            VideoDecoder d = decoder;
            t.setText(d != null ? d.getStats().snapshot() : "esperando video...");
            ui.postDelayed(this, 1000);
        }
    };

    private void showOverlay(String message) {
        if (overlayText != null) {
            overlayText.setText(message);
            overlayText.setVisibility(View.VISIBLE);
        }
    }

    private void hideOverlay() {
        if (overlayText != null) {
            overlayText.setVisibility(View.GONE);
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

    private void setStatus(String message) {
        if (statusText != null) {
            statusText.setText(message);
        }
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setLineSpacing(0f, 1.15f);
        return t;
    }

    private Button button(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 17 : 14);
        b.setTextColor(primary ? BG : Color.WHITE);
        b.setBackground(rounded(primary ? ACCENT : Color.rgb(40, 52, 72), dp(10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, primary ? dp(56) : dp(46));
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /** A setting stored right away. */
    private CheckBox checkBox(String label, final String key, boolean byDefault) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(Color.WHITE);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        box.setButtonTintList(ColorStateList.valueOf(ACCENT));
        box.setChecked(prefs.getBoolean(key, byDefault));
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        box.setLayoutParams(lp);
        return box;
    }

    /** 3DS or DS controls; stored right away. */
    private View styleChoice() {
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.HORIZONTAL);
        String[] labels = {"Diseño 3DS", "Diseño DS"};
        final int[] styles = {PadLayout.STYLE_3DS, PadLayout.STYLE_DS};
        int current = prefs.getInt(PREF_STYLE, PadLayout.STYLE_3DS);
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(View.generateViewId());
            b.setText(labels[i]);
            b.setTextColor(Color.WHITE);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            b.setButtonTintList(ColorStateList.valueOf(ACCENT));
            final int style = styles[i];
            b.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton button, boolean checked) {
                    if (checked) {
                        prefs.edit().putInt(PREF_STYLE, style).apply();
                    }
                }
            });
            group.addView(b);
            if (style == current) {
                group.check(b.getId());
            }
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(32);
        group.setLayoutParams(lp);
        return group;
    }

    /** Developer options, or "About phone" where they are still hidden. */
    private void openDeveloperOptions() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
                Toast.makeText(this, "Toca 7 veces «Número de compilación» para activar las opciones de desarrollador.",
                        Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, "Abre Ajustes y busca «Opciones de desarrollador».", Toast.LENGTH_LONG).show();
            }
        }
    }

    private Button toolbarButton(String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setBackground(rounded(Color.rgb(40, 52, 72), dp(10)));
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(76), dp(42));
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        b.setLayoutParams(lp);
        return b;
    }

    private View spacer(int heightDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return v;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
