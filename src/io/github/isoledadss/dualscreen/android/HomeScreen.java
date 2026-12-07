// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.isoledadss.dualscreen.pad.PadLayout;

/**
 * The first screen, laid out like a printed page: the mark and the name over a rule, the
 * connection status and how to connect (cable or wireless), the three modes as a list, the
 * settings as rows and the help as links that unfold. No cards: only type, thin lines and one
 * blue for what can be touched.
 */
final class HomeScreen {

    interface Actions {
        /** MainActivity.MODE_EMULATOR, MODE_CONTROLLER or MODE_EXTENDED. */
        void onStartMode(int mode);

        void onDownloadServer();

        void onPickServer();

        void onOpenDeveloperOptions();

        /** Cable or wireless was chosen (already saved). */
        void onLinkChanged(boolean wireless);

        /** Wireless debugging: pair with the 6-digit code. */
        void onPair();

        void onForgetPairing();

        void onPrepareWireless();

        void onStopWireless();

        void onOpenRepository();
    }

    static final int NEUTRAL = 0;
    static final int OK = 1;
    static final int WORKING = 2;
    static final int ERROR = 3;

    static final String REPOSITORY = "github.com/ISoledadSS/pantalla-dual";

    private static final String BEFORE = "El teléfono principal necesita Android 10 o superior y la depuración USB "
            + "activada. Entre teléfonos recientes basta un cable USB-C a USB-C; si alguno es más viejo, el adaptador "
            + "OTG va en este teléfono, con un cable que transmita datos.";

    private static final String HELP_CONNECT = "1. En el principal, abre Ajustes, Acerca del teléfono (en Samsung, "
            + "Información de software) y toca siete veces «Número de compilación». Así aparecen las opciones de "
            + "desarrollador.\n"
            + "2. En las opciones de desarrollador, activa «Depuración USB». En Samsung, apaga también el Bloqueador "
            + "automático (Ajustes, Seguridad y privacidad), porque bloquea los comandos por cable.\n"
            + "3. Conecta los teléfonos. Con un cable USB-C a USB-C, abre aquí Ajustes, Dispositivos conectados, USB, "
            + "y en «USB controlado por» elige «Este dispositivo». Si esa opción no aparece, pon el adaptador OTG en "
            + "este teléfono y usa un cable que transmita datos.\n"
            + "4. Elige un modo. La primera vez, acepta aquí el permiso USB y, en el principal, marca «Permitir "
            + "siempre» y toca «Permitir».\n\n"
            + "Durante el uso, el botón Atrás de este teléfono es el Atrás del principal en pantalla extendida; en "
            + "el modo emulador y en el modo mando abre el menú, igual que el botón ···.";

    private static final String HELP_WIRELESS = "Sirve cuando el cable no puede ir en este teléfono, como con el "
            + "Moto Gamepad puesto, que tapa su puerto USB. Usa la depuración inalámbrica del principal (Android 11 "
            + "o superior), cifrada.\n"
            + "1. Pon los dos teléfonos en el mismo wifi. Fuera de casa, enciende el punto de acceso de este "
            + "teléfono y conecta el principal a él. El punto de acceso del principal no sirve: Android no enciende "
            + "la depuración inalámbrica mientras él comparte su conexión.\n"
            + "2. En el principal, en Opciones de desarrollador, enciende «Depuración inalámbrica» y, cuando "
            + "pregunte, marca «Permitir siempre en esta red».\n"
            + "3. Elige arriba «Inalámbrica» y toca «Emparejar con código». En el principal, dentro de Depuración "
            + "inalámbrica, toca la opción de vincular el dispositivo con un código y escribe aquí los 6 dígitos. "
            + "Esto se hace una sola vez.\n"
            + "4. Pon el mando y elige un modo: la app encuentra sola al principal.\n\n"
            + "Con Android 17, la depuración inalámbrica vuelve a encenderse sola en las redes que permitiste; si "
            + "no, enciéndela con su mosaico de ajustes rápidos (Opciones de desarrollador, mosaicos para "
            + "desarrolladores). Si pasa una semana sin usarlo, el principal olvida este teléfono y hay que "
            + "emparejar otra vez. La imagen va directo de un teléfono al otro, sin pasar por internet, aunque con "
            + "algo más de retraso que por cable. El retraso es menor en el punto de acceso de este teléfono que en "
            + "un módem (un salto por el aire en vez de dos) y en 5 GHz que en 2.4 GHz.\n\n"
            + "En el modo mando por wifi, este teléfono manda señales cortas cada 40 ms para que el wifi del "
            + "principal no se duerma entre botón y botón; gasta un poco más de batería.";

    private static final String HELP_EMULATORS = "Azahar (3DS): en Ajustes, Diseño, elige «Single Screen» para la "
            + "pantalla horizontal y «Bottom Screen» para la pantalla secundaria. Para los controles: Ajustes, "
            + "Controles, «Mapeo de Mando Automático», y toca A aquí cuando lo pida; si tu versión no lo tiene, "
            + "asigna cada botón tocándolo aquí. Luego, en el menú del juego, apaga «Mostrar superposición de "
            + "controles».\n\n"
            + "melonDS con doble pantalla (DS): elige «Internal: Top, External: Bottom», usa el diseño DS y asigna "
            + "cada botón en su configuración de entrada.\n\n"
            + "Modo mando: el principal ve un control llamado «Pantalla Dual control virtual», con dos sticks, "
            + "cruceta, A, B, X, Y, L, R, ZL, ZR, L3, R3, SELECT, START y HOME. En cada emulador, abre su "
            + "configuración de controles, elige ese control si pregunta cuál, y asigna cada botón tocándolo aquí. "
            + "Ese nombre no cambia, así que la asignación se guarda para la próxima vez.";

    private static final String HELP_MAIN = "Aquí no hace falta la app. Activa la depuración USB en este teléfono "
            + "y conecta el otro, el que tiene la app, con el adaptador OTG.";

    private static final String SECURITY = "Mientras está conectado, este teléfono controla el principal con "
            + "permisos de depuración. Al terminar, apaga la depuración USB del principal.";

    private static final String HELP_SECURITY = "El mando virtual actúa sobre la app que tenga el foco, no solo "
            + "sobre el emulador.\n\n"
            + "«Permitir siempre» deja autorizada la llave de este teléfono: quien lo tenga y un cable controla el "
            + "principal mientras la depuración USB esté activa. En las opciones de desarrollador, «Revocar "
            + "autorizaciones de depuración USB» borra la llave. En Samsung, vuelve a encender el Bloqueador "
            + "automático.\n\n"
            + "Sin cable, con la depuración inalámbrica todo va cifrado y solo entra el teléfono emparejado; la "
            + "llave vive en el Keystore de este teléfono y no sale de ahí. Aun así, enciéndela solo en redes "
            + "tuyas, no en redes públicas, y apágala cuando no la uses. Si el principal muestra un aviso de "
            + "depuración o de vinculación que no esperabas, recházalo.\n\n"
            + "«Preparar el principal por cable» es distinto: deja la depuración abierta por la red, sin cifrar, "
            + "hasta que lo reinicies o toques «Dejar de escuchar por red». Nadie lo controla sin una llave "
            + "autorizada, pero alguien en la misma red podría ver la imagen que viaja.\n\n"
            + "Internet solo se usa una vez, para descargar el servidor de scrcpy, que se verifica con su huella "
            + "SHA-256. Sin cable, la conexión entre los teléfonos va por la red local.";

    private static final int REGULAR = 0;
    private static final int MEDIUM = 1;
    private static final int SEMIBOLD = 2;

    private final Activity activity;
    private final Palette p;
    private final SharedPreferences prefs;
    private final Actions actions;
    private final float density;
    private final Typeface[] faces;
    private final ScrollView root;

    private View statusBar;
    private ProgressBar statusSpinner;
    private TextView statusTitle;
    private TextView statusDetail;
    private View serverSection;
    private TextView downloadButton;
    private View wirelessSection;
    private TextView pairedInfo;
    private TextView forgetPairingLink;
    private TextView wirelessInfo;
    private TextView stopWirelessLink;
    private View gamepadRow;
    private View gamepadDivider;
    private TextView gamepadName;
    private final List<View> modeRows = new ArrayList<View>();
    private final List<View> padDependent = new ArrayList<View>();
    private boolean serverReady = true;

    HomeScreen(Activity activity, Palette palette, SharedPreferences prefs, String version, Actions actions) {
        this.activity = activity;
        this.p = palette;
        this.prefs = prefs;
        this.actions = actions;
        this.density = activity.getResources().getDisplayMetrics().density;
        this.faces = new Typeface[] {
                Fonts.regular(activity), Fonts.medium(activity), Fonts.semibold(activity)};

        root = new ScrollView(activity);
        root.setBackgroundColor(p.bg);
        root.setFillViewport(true);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(28), dp(24), dp(32));
        root.addView(page);

        page.addView(header());
        View rule = new View(activity);
        rule.setBackgroundColor(p.text);
        page.addView(rule, margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)),
                0, 18, 0, 18));
        page.addView(paragraph("Usa este teléfono como segunda pantalla o como control de otro Android, por cable USB "
                + "o por wifi.", p.text));

        page.addView(status(), margins(matchWrap(), 0, 20, 0, 0));
        serverSection = serverSection();
        serverSection.setVisibility(View.GONE);
        page.addView(serverSection, matchWrap());

        boolean wireless = WirelessLink.isWireless(prefs);
        page.addView(connectionRow(), margins(matchWrap(), 0, 16, 0, 0));
        page.addView(divider(), lineParams());
        wirelessSection = wirelessSection();
        wirelessSection.setVisibility(wireless ? View.VISIBLE : View.GONE);
        page.addView(wirelessSection, matchWrap());

        page.addView(paragraph("Elige un modo.", p.text), margins(matchWrap(), 0, 28, 0, 4));
        page.addView(modeRow(Drawings.EMULATOR, "Modo emulador",
                "La pantalla de abajo de Azahar o melonDS, con controles.", MainActivity.MODE_EMULATOR));
        page.addView(divider(), margins(lineParams(), 70, 0, 0, 0));
        page.addView(modeRow(Drawings.CONTROLLER, "Modo mando",
                "Este teléfono como control del principal, para cualquier emulador o juego.",
                MainActivity.MODE_CONTROLLER));
        page.addView(divider(), margins(lineParams(), 70, 0, 0, 0));
        page.addView(modeRow(Drawings.EXTENDED, "Pantalla extendida",
                "Abre aquí apps del teléfono principal.", MainActivity.MODE_EXTENDED));
        page.addView(divider(), lineParams());

        page.addView(heading("Controles"));
        gamepadRow = gamepadRow();
        gamepadDivider = divider();
        page.addView(gamepadRow);
        page.addView(gamepadDivider, lineParams());
        setGamepad(null);
        final View layoutRow = layoutRow();
        final View vibrateRow = checkRow("Vibrar al pulsar", null, MainActivity.PREF_VIBRATE, true, null);
        padDependent.add(layoutRow); // vibration also serves the controller mode
        page.addView(checkRow("Controles en pantalla", "Un mando alrededor de la pantalla de abajo, en el modo "
                + "emulador.", MainActivity.PREF_PAD, true, new FlatCheckbox.Listener() {
                    @Override
                    public void onChanged(boolean checked) {
                        updatePadDependent(checked);
                    }
                }));
        page.addView(divider(), lineParams());
        page.addView(layoutRow);
        page.addView(divider(), lineParams());
        page.addView(vibrateRow);
        page.addView(divider(), lineParams());
        updatePadDependent(prefs.getBoolean(MainActivity.PREF_PAD, true));

        page.addView(heading("Avanzado"));
        page.addView(checkRow("Estadísticas", "Cuadros por segundo, tiempo del decodificador, bitrate e ida y "
                + "vuelta por la red.", MainActivity.PREF_STATS, false, null));
        page.addView(divider(), lineParams());

        page.addView(heading("Antes de empezar"));
        page.addView(paragraph(BEFORE, p.text), margins(matchWrap(), 0, 0, 0, 6));
        page.addView(unfolding("Ver cómo conectar los teléfonos", HELP_CONNECT, p.text, null));
        page.addView(unfolding("Usar sin cable", HELP_WIRELESS, p.text, null));
        page.addView(unfolding("Configurar los emuladores", HELP_EMULATORS, p.text, null));
        TextView developer = secondaryButton("Abrir opciones de desarrollador");
        developer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onOpenDeveloperOptions();
            }
        });
        page.addView(unfolding("¿Este es el teléfono principal?", HELP_MAIN, p.text, developer));

        page.addView(divider(), margins(lineParams(), 0, 28, 0, 16));
        page.addView(paragraph(SECURITY, p.text2));
        page.addView(unfolding("Leer sobre seguridad", HELP_SECURITY, p.text2, null));

        TextView code = link("Ver el código en GitHub");
        code.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onOpenRepository();
            }
        });
        page.addView(code, margins(wrapWrap(), 0, 12, 0, 0));
        TextView colophon = text("Pantalla Dual, versión " + version + ". Licencia Apache 2.0.", 15, p.text2,
                REGULAR);
        page.addView(colophon, margins(matchWrap(), 0, 8, 0, 0));
    }

    View root() {
        return root;
    }

    // ------------------------------------------------------------------ state

    void setStatus(int kind, String title, String detail) {
        int bar;
        switch (kind) {
            case OK:
                bar = p.ok;
                break;
            case WORKING:
                bar = p.accent;
                break;
            case ERROR:
                bar = p.error;
                break;
            default:
                bar = p.text2;
                break;
        }
        statusBar.setBackgroundColor(bar);
        statusSpinner.setVisibility(kind == WORKING ? View.VISIBLE : View.GONE);
        statusTitle.setText(title);
        statusTitle.setTextColor(kind == ERROR ? p.error : p.text);
        statusDetail.setText(detail == null ? "" : detail);
        statusDetail.setVisibility(TextUtils.isEmpty(detail) ? View.GONE : View.VISIBLE);
    }

    void setServerReady(boolean ready) {
        serverReady = ready;
        serverSection.setVisibility(ready ? View.GONE : View.VISIBLE);
        for (View v : modeRows) {
            v.setAlpha(ready ? 1f : 0.45f);
        }
    }

    boolean isServerReady() {
        return serverReady;
    }

    /** Which main phone is paired; null hides the line and «Olvidar el emparejamiento». */
    void setPairedInfo(String info) {
        pairedInfo.setText(info == null ? "" : info);
        pairedInfo.setVisibility(info == null ? View.GONE : View.VISIBLE);
        forgetPairingLink.setVisibility(info == null ? View.GONE : View.VISIBLE);
    }

    /** Where the main phone listens, once it was prepared; null hides the line and «Dejar de escuchar». */
    void setWirelessInfo(String info) {
        wirelessInfo.setText(info == null ? "" : info);
        wirelessInfo.setVisibility(info == null ? View.GONE : View.VISIBLE);
        stopWirelessLink.setVisibility(info == null ? View.GONE : View.VISIBLE);
    }

    /** The gamepad attached to this phone, if any: in emulator mode it replaces the on-screen controls. */
    void setGamepad(String name) {
        int visibility = name == null ? View.GONE : View.VISIBLE;
        gamepadRow.setVisibility(visibility);
        gamepadDivider.setVisibility(visibility);
        if (name != null) {
            gamepadName.setText(name.isEmpty() ? "Mando conectado" : "Mando conectado: " + name);
        }
    }

    void setDownloading(boolean busy) {
        downloadButton.setEnabled(!busy);
        downloadButton.setAlpha(busy ? 0.5f : 1f);
        downloadButton.setText(busy ? "Descargando..." : "Descargar el servidor");
    }

    private void updatePadDependent(boolean padOn) {
        for (View v : padDependent) {
            v.setAlpha(padOn ? 1f : 0.4f);
            setEnabledDeep(v, padOn);
        }
    }

    private static void setEnabledDeep(View v, boolean enabled) {
        v.setEnabled(enabled);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                setEnabledDeep(g.getChildAt(i), enabled);
            }
        }
    }

    // ------------------------------------------------------------------ pieces

    private View header() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(activity);
        mark.setImageDrawable(Drawings.mark(p, dp(66)));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark, new LinearLayout.LayoutParams(dp(66), dp(47)));
        TextView title = text("Pantalla Dual", 30, p.text, SEMIBOLD);
        title.setLineSpacing(0f, 1f);
        row.addView(title, margins(wrapWrap(), 18, 0, 0, 0));
        return row;
    }

    /** A colored bar and two lines of text: what the cable shows right now. */
    private View status() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusBar = new View(activity);
        box.addView(statusBar, new LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), dp(2), 0, dp(2));
        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        statusSpinner = new ProgressBar(activity, null, android.R.attr.progressBarStyleSmall);
        statusSpinner.setIndeterminateTintList(ColorStateList.valueOf(p.accent));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(16), dp(16));
        sp.rightMargin = dp(8);
        titleRow.addView(statusSpinner, sp);
        statusTitle = text("", 17, p.text, SEMIBOLD);
        titleRow.addView(statusTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(titleRow);
        statusDetail = text("", 16, p.text2, REGULAR);
        statusDetail.setPadding(0, dp(2), 0, 0);
        texts.addView(statusDetail);
        box.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        setStatus(NEUTRAL, "Conecta el teléfono principal",
                "Con un cable USB-C a USB-C, o con el adaptador OTG en este teléfono.");
        return box;
    }

    private View serverSection() {
        LinearLayout section = new LinearLayout(activity);
        section.setOrientation(LinearLayout.VERTICAL);
        section.addView(heading("Falta el servidor de scrcpy"));
        section.addView(paragraph("Se descarga una sola vez desde GitHub y se verifica con su huella SHA-256 antes "
                + "de usarlo.", p.text2));
        downloadButton = primaryButton("Descargar el servidor");
        downloadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onDownloadServer();
            }
        });
        section.addView(downloadButton, margins(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)), 0, 16, 0, 4));
        TextView pick = link("Elegir un archivo guardado");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onPickServer();
            }
        });
        section.addView(pick, wrapWrap());
        return section;
    }

    private View modeRow(int drawing, String title, String detail, final int mode) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(76));
        row.setPadding(dp(2), dp(14), dp(2), dp(14));
        row.setBackground(ripple());
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onStartMode(mode);
            }
        });

        ImageView picture = new ImageView(activity);
        picture.setImageDrawable(Drawings.mode(drawing, p, drawing == Drawings.EXTENDED ? dp(29) : dp(52)));
        picture.setScaleType(ImageView.ScaleType.CENTER);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(picture, new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 19, p.text, SEMIBOLD));
        TextView d = text(detail, 16, p.text2, REGULAR);
        d.setPadding(0, dp(2), 0, 0);
        texts.addView(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(10);
        row.addView(texts, lp);

        ImageView chevron = new ImageView(activity);
        chevron.setImageDrawable(Drawings.chevron(p.accent, 2.2f * density, dp(11), dp(18)));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(12), dp(20));
        cp.rightMargin = dp(6);
        row.addView(chevron, cp);
        row.setContentDescription(title + ". " + detail);
        modeRows.add(row);
        return row;
    }

    private View checkRow(String title, String detail, final String key, boolean byDefault,
                          final FlatCheckbox.Listener extra) {
        LinearLayout row = settingRow();
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 17, p.text, REGULAR));
        if (detail != null) {
            TextView d = text(detail, 15, p.text2, REGULAR);
            d.setPadding(0, dp(2), 0, 0);
            texts.addView(d);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(16);
        row.addView(texts, lp);

        final FlatCheckbox box = new FlatCheckbox(activity, p);
        box.setChecked(prefs.getBoolean(key, byDefault), false);
        box.setListener(new FlatCheckbox.Listener() {
            @Override
            public void onChanged(boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
                if (extra != null) {
                    extra.onChanged(checked);
                }
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.rightMargin = dp(4);
        row.addView(box, bp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                box.toggle();
                v.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
            }
        });
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                FlatCheckbox.describe(info, box.isChecked());
            }

            @Override
            public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
                super.onInitializeAccessibilityEvent(host, event);
                FlatCheckbox.describe(event, box.isChecked());
            }
        });
        return row;
    }

    /** "Conexión": cable or wireless, as words like «Diseño». */
    private View connectionRow() {
        LinearLayout row = settingRow();
        row.setClickable(false);
        row.setBackground(null);
        row.setPadding(dp(2), dp(4), 0, dp(4));
        row.addView(text("Conexión", 17, p.text, REGULAR),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] labels = {"Cable", "Inalámbrica"};
        final TextView[] options = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final boolean wireless = i == 1;
            options[i] = option(labels[i]);
            options[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (WirelessLink.isWireless(prefs) == wireless) {
                        return;
                    }
                    WirelessLink.setWireless(prefs, wireless);
                    select(options, wireless ? 1 : 0, "Conexión");
                    wirelessSection.setVisibility(wireless ? View.VISIBLE : View.GONE);
                    actions.onLinkChanged(wireless);
                }
            });
            row.addView(options[i]);
        }
        select(options, WirelessLink.isWireless(prefs) ? 1 : 0, "Conexión");
        return row;
    }

    /**
     * What wireless needs, under the selector: pairing (the normal way), and, folded away, the
     * older way of leaving the main phone listening after preparing it by cable.
     */
    private View wirelessSection() {
        LinearLayout section = new LinearLayout(activity);
        section.setOrientation(LinearLayout.VERTICAL);
        section.addView(paragraph("Con la depuración inalámbrica del principal (Android 11 o superior): se empareja "
                + "una vez con un código y después se conecta solo, cifrado. Los dos deben estar en el mismo wifi; "
                + "fuera de casa, el punto de acceso lo pone este teléfono.", p.text2), margins(matchWrap(), 0, 12, 0, 0));
        pairedInfo = text("", 16, p.text, REGULAR);
        pairedInfo.setLineSpacing(0f, 1.22f);
        section.addView(pairedInfo, margins(matchWrap(), 0, 10, 0, 0));
        TextView pair = link("Emparejar con código");
        pair.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onPair();
            }
        });
        section.addView(pair, margins(wrapWrap(), 0, 4, 0, 0));
        forgetPairingLink = link("Olvidar el emparejamiento");
        forgetPairingLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onForgetPairing();
            }
        });
        section.addView(forgetPairingLink, wrapWrap());
        setPairedInfo(null);

        LinearLayout legacy = new LinearLayout(activity);
        legacy.setOrientation(LinearLayout.VERTICAL);
        wirelessInfo = text("", 16, p.text, REGULAR);
        wirelessInfo.setLineSpacing(0f, 1.22f);
        legacy.addView(wirelessInfo, margins(matchWrap(), 0, 0, 0, 4));
        TextView prepare = link("Preparar el principal por cable");
        prepare.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onPrepareWireless();
            }
        });
        legacy.addView(prepare, wrapWrap());
        stopWirelessLink = link("Dejar de escuchar por red");
        stopWirelessLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onStopWireless();
            }
        });
        legacy.addView(stopWirelessLink, wrapWrap());
        setWirelessInfo(null);
        section.addView(unfolding("Sin depuración inalámbrica", "Si el principal comparte su punto de acceso, no puede "
                + "encender la depuración inalámbrica. Entonces prepáralo por cable: queda escuchando por red, sin "
                + "cifrar, hasta que lo reinicies. Úsalo solo en su punto de acceso, con contraseña.", p.text2, legacy),
                margins(matchWrap(), 0, 4, 0, 0));
        return section;
    }

    /** "Mando conectado: Moto Gamepad", shown only while one is attached. */
    private View gamepadRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(2), dp(12), dp(2), dp(12));
        row.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        gamepadName = text("", 17, p.text, REGULAR);
        row.addView(gamepadName);
        TextView d = text("En el modo emulador se usa en lugar de los controles en pantalla; en el modo mando, "
                + "junto con ellos.", 15, p.text2, REGULAR);
        d.setPadding(0, dp(2), 0, 0);
        row.addView(d);
        return row;
    }

    /** "Diseño" with its two options as words; the chosen one is underlined. */
    private View layoutRow() {
        LinearLayout row = settingRow();
        row.setClickable(false);
        row.setBackground(null);
        row.setPadding(dp(2), dp(4), 0, dp(4));
        row.addView(text("Diseño", 17, p.text, REGULAR),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] labels = {"3DS", "DS"};
        final int[] styles = {PadLayout.STYLE_3DS, PadLayout.STYLE_DS};
        final TextView[] options = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView option = option(labels[i]);
            option.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.edit().putInt(MainActivity.PREF_STYLE, styles[index]).apply();
                    select(options, index, "Diseño");
                }
            });
            options[i] = option;
            row.addView(option);
        }
        int current = prefs.getInt(MainActivity.PREF_STYLE, PadLayout.STYLE_3DS);
        select(options, current == PadLayout.STYLE_DS ? 1 : 0, "Diseño");
        return row;
    }

    private TextView option(String label) {
        TextView option = text(label, 17, p.text2, REGULAR);
        option.setGravity(Gravity.CENTER);
        option.setMinWidth(dp(56));
        option.setMinHeight(dp(48));
        option.setPadding(dp(14), 0, dp(14), 0);
        return option;
    }

    private void select(TextView[] options, int selected, String setting) {
        for (int i = 0; i < options.length; i++) {
            TextView o = options[i];
            boolean on = i == selected;
            Drawable mark = on ? Drawings.underline(p.accent, dp(3), dp(10)) : null;
            o.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), mark, new ColorDrawable(Color.WHITE)));
            o.setTextColor(on ? p.text : p.text2);
            o.setTypeface(on ? faces[SEMIBOLD] : faces[REGULAR]);
            o.setSelected(on);
            o.setContentDescription(setting + " " + o.getText() + (on ? ", elegido" : ""));
        }
    }

    /** A link that opens the text under it, marked with + and − like the rest of the help. */
    private View unfolding(final String label, String body, int bodyColor, View extra) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView head = link(label + " +");
        box.addView(head, wrapWrap());

        final LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(2), 0, dp(12));
        TextView text = paragraph(body, bodyColor);
        content.addView(text);
        if (extra != null) {
            content.addView(extra, margins(wrapWrap(), 0, 14, 0, 0));
        }
        content.setVisibility(View.GONE);
        box.addView(content);
        head.setContentDescription(label + ", contraído");
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = content.getVisibility() != View.VISIBLE;
                content.setVisibility(open ? View.VISIBLE : View.GONE);
                head.setText(label + (open ? " −" : " +"));
                head.setContentDescription(label + (open ? ", desplegado" : ", contraído"));
            }
        });
        return box;
    }

    // ------------------------------------------------------------------ building blocks

    private LinearLayout settingRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(2), dp(12), dp(2), dp(12));
        row.setBackground(ripple());
        row.setClickable(true);
        return row;
    }

    private TextView heading(String label) {
        TextView t = text(label, 19, p.text, SEMIBOLD);
        t.setPadding(0, dp(32), 0, dp(6));
        return t;
    }

    private TextView paragraph(String value, int color) {
        TextView t = text(value, 17, color, REGULAR);
        t.setLineSpacing(0f, 1.22f);
        return t;
    }

    private TextView link(String label) {
        TextView t = text(label, 17, p.accent, MEDIUM);
        t.setMinHeight(dp(44));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(ripple());
        return t;
    }

    private TextView primaryButton(String label) {
        TextView b = text(label, 17, p.onAccent, MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(20), 0, dp(20), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(p.accent);
        shape.setCornerRadius(dp(14));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(14));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), shape, mask));
        return b;
    }

    private TextView secondaryButton(String label) {
        TextView b = text(label, 16, p.accent, MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setPadding(dp(20), 0, dp(20), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setStroke(Math.round(1.5f * density), p.accent);
        shape.setCornerRadius(dp(14));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(14));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), shape, mask));
        return b;
    }

    private Drawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(p.ripple), null, new ColorDrawable(Color.WHITE));
    }

    private View divider() {
        View v = new View(activity);
        v.setBackgroundColor(p.line);
        return v;
    }

    private LinearLayout.LayoutParams lineParams() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
    }

    private TextView text(String value, int sp, int color, int weight) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(faces[weight]);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0f, 1.1f);
        return t;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margins(LinearLayout.LayoutParams lp, int l, int t, int r, int b) {
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
