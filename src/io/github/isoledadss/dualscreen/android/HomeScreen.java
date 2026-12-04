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
import java.util.Locale;

import io.github.isoledadss.dualscreen.R;
import io.github.isoledadss.dualscreen.pad.PadLayout;

/**
 * The first screen: connection status, the two modes as cards, settings as rows with
 * switches, and the help folded into sections. Flat: one surface color, thin borders, no
 * shadows; every color comes from Palette, so it follows the system's light or dark theme.
 */
final class HomeScreen {

    interface Actions {
        void onStartMode(boolean emulator);

        void onDownloadServer();

        void onPickServer();

        void onOpenDeveloperOptions();

        void onOpenRepository();
    }

    static final int NEUTRAL = 0;
    static final int OK = 1;
    static final int WORKING = 2;
    static final int ERROR = 3;

    static final String REPOSITORY = "github.com/ISoledadSS/pantalla-dual";

    private static final String HELP_CONNECT = "Principal: el teléfono donde corren las apps y los emuladores "
            + "(Android 10 o superior). Solo necesita la depuración USB activada.\n\n"
            + "Secundaria: este teléfono (Android 7 o superior). Lleva la app y el adaptador OTG: es el anfitrión "
            + "USB, alimenta el cable y muestra la imagen.\n\n"
            + "1. En el principal, activa las opciones de desarrollador y la depuración USB. En Samsung, apaga "
            + "también Auto Blocker.\n"
            + "2. Pon el adaptador OTG (USB-C a USB-A) en este teléfono y usa un cable USB-A a USB-C que transmita "
            + "datos. Con un cable C a C los teléfonos negocian quién es el anfitrión y pueden quedar al revés.\n"
            + "3. La primera vez, el principal pregunta «¿Permitir depuración USB?». Marca «Permitir siempre» y "
            + "acepta.\n\n"
            + "Durante el uso, el botón Atrás de este teléfono es el Atrás del principal en pantalla extendida; en "
            + "modo emulador abre el menú, igual que el botón ···.";

    private static final String HELP_EMULATORS = "Azahar (3DS): en Ajustes, Diseño, elige «Single Screen» para la "
            + "pantalla horizontal y «Bottom Screen» para la pantalla secundaria. Para los controles: Ajustes, "
            + "Controles, «Mapeo de Mando Automático», y toca A aquí cuando lo pida; si tu versión no lo tiene, "
            + "asigna cada botón tocándolo aquí. Luego, en el menú del juego, apaga «Mostrar superposición de "
            + "controles».\n\n"
            + "melonDS con doble pantalla (DS): elige «Internal: Top, External: Bottom», usa el diseño DS y asigna "
            + "cada botón en su configuración de entrada.";

    private static final String HELP_SECURITY = "Mientras está conectado, este teléfono controla el principal con "
            + "permisos de depuración: puede abrir apps y leer los archivos a los que llega ADB, y el mando virtual "
            + "actúa sobre la app que tenga el foco.\n\n"
            + "«Permitir siempre» deja autorizada la llave de este teléfono. Al terminar, apaga la depuración USB "
            + "(en Samsung, vuelve a encender Auto Blocker). En las opciones de desarrollador, «Revocar "
            + "autorizaciones de depuración USB» borra la llave.\n\n"
            + "Internet solo se usa una vez, para descargar el servidor de scrcpy, que se verifica con su huella "
            + "SHA-256.";

    private static final String HELP_MAIN = "Aquí no hace falta la app. Activa la depuración USB en este teléfono "
            + "y conecta el otro, el que tiene la app, con el adaptador OTG.";

    private final Activity activity;
    private final Palette p;
    private final SharedPreferences prefs;
    private final Actions actions;
    private final float density;
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final ScrollView root;

    private LinearLayout statusBox;
    private View statusDot;
    private ProgressBar statusSpinner;
    private TextView statusTitle;
    private TextView statusDetail;
    private View serverCard;
    private TextView downloadButton;
    private final List<View> modeCards = new ArrayList<View>();
    private final List<View> padDependent = new ArrayList<View>();
    private boolean serverReady = true;

    HomeScreen(Activity activity, Palette palette, SharedPreferences prefs, String version, Actions actions) {
        this.activity = activity;
        this.p = palette;
        this.prefs = prefs;
        this.actions = actions;
        this.density = activity.getResources().getDisplayMetrics().density;

        root = new ScrollView(activity);
        root.setBackgroundColor(p.bg);
        root.setFillViewport(true);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(28), dp(20), dp(28));
        root.addView(column);

        column.addView(header());
        TextView subtitle = text("Usa este teléfono como segunda pantalla de otro Android, por cable USB.", 14,
                p.text2, false);
        subtitle.setPadding(0, dp(6), 0, 0);
        column.addView(subtitle);

        column.addView(statusCard(), margins(matchWrap(), 0, 20, 0, 0));
        serverCard = serverCard();
        serverCard.setVisibility(View.GONE);
        column.addView(serverCard, margins(matchWrap(), 0, 12, 0, 0));

        column.addView(sectionLabel("Modo"));
        column.addView(modeCard(Glyph.EMULATOR, "Modo emulador",
                "La pantalla de abajo de Azahar o melonDS, con controles.", true), margins(matchWrap(), 0, 0, 0, 12));
        column.addView(modeCard(Glyph.EXTENDED, "Pantalla extendida",
                "Abre aquí apps del teléfono principal.", false), matchWrap());

        column.addView(sectionLabel("Controles"));
        LinearLayout controls = card();
        final View styleRow = segmentedRow("Diseño");
        final View vibrateRow = switchRow("Vibrar al pulsar", null, MainActivity.PREF_VIBRATE, true, null);
        padDependent.add(styleRow);
        padDependent.add(vibrateRow);
        controls.addView(switchRow("Controles en pantalla", "Mando virtual alrededor de la pantalla de abajo",
                MainActivity.PREF_PAD, true, new FlatSwitch.Listener() {
                    @Override
                    public void onChanged(boolean checked) {
                        updatePadDependent(checked);
                    }
                }));
        controls.addView(divider());
        controls.addView(styleRow);
        controls.addView(divider());
        controls.addView(vibrateRow);
        column.addView(controls, matchWrap());
        updatePadDependent(prefs.getBoolean(MainActivity.PREF_PAD, true));

        column.addView(sectionLabel("Avanzado"));
        LinearLayout advanced = card();
        advanced.addView(switchRow("Estadísticas de video", "Cuadros por segundo y latencia del decodificador",
                MainActivity.PREF_STATS, false, null));
        column.addView(advanced, matchWrap());

        column.addView(sectionLabel("Ayuda"));
        LinearLayout help = card();
        help.addView(accordion("Cómo conectar los teléfonos", HELP_CONNECT, null));
        help.addView(divider());
        help.addView(accordion("Configurar Azahar y melonDS", HELP_EMULATORS, null));
        help.addView(divider());
        help.addView(accordion("Seguridad", HELP_SECURITY, null));
        help.addView(divider());
        TextView developer = softButton("Abrir opciones de desarrollador");
        developer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onOpenDeveloperOptions();
            }
        });
        help.addView(accordion("¿Este es el teléfono principal?", HELP_MAIN, developer));
        column.addView(help, matchWrap());

        TextView foot = text("Pantalla Dual " + version + " · Licencia Apache 2.0", 12, p.text3, false);
        foot.setGravity(Gravity.CENTER);
        column.addView(foot, margins(matchWrap(), 0, 24, 0, 0));
        TextView link = text(REPOSITORY, 12, p.accent, false);
        link.setGravity(Gravity.CENTER);
        link.setPadding(0, dp(4), 0, dp(4));
        link.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onOpenRepository();
            }
        });
        column.addView(link, matchWrap());
    }

    View root() {
        return root;
    }

    // ------------------------------------------------------------------ state

    void setStatus(int kind, String title, String detail) {
        int bg;
        int dot;
        switch (kind) {
            case OK:
                bg = p.okSoft;
                dot = p.ok;
                break;
            case WORKING:
                bg = p.accentSoft;
                dot = p.accent;
                break;
            case ERROR:
                bg = p.errorSoft;
                dot = p.error;
                break;
            default:
                bg = p.surface;
                dot = p.text3;
                break;
        }
        GradientDrawable box = rounded(bg, dp(14));
        if (kind == NEUTRAL) {
            box.setStroke(dp(1), p.line);
        }
        statusBox.setBackground(box);
        statusDot.setBackground(oval(dot));
        statusDot.setVisibility(kind == WORKING ? View.GONE : View.VISIBLE);
        statusSpinner.setVisibility(kind == WORKING ? View.VISIBLE : View.GONE);
        statusTitle.setText(title);
        statusDetail.setText(detail == null ? "" : detail);
        statusDetail.setVisibility(TextUtils.isEmpty(detail) ? View.GONE : View.VISIBLE);
    }

    void setServerReady(boolean ready) {
        serverReady = ready;
        serverCard.setVisibility(ready ? View.GONE : View.VISIBLE);
        for (View v : modeCards) {
            v.setAlpha(ready ? 1f : 0.45f);
        }
    }

    boolean isServerReady() {
        return serverReady;
    }

    void setDownloading(boolean busy) {
        downloadButton.setEnabled(!busy);
        downloadButton.setAlpha(busy ? 0.5f : 1f);
        downloadButton.setText(busy ? "Descargando..." : "Descargar");
    }

    private void updatePadDependent(boolean padOn) {
        for (View v : padDependent) {
            v.setAlpha(padOn ? 1f : 0.4f);
            v.setEnabled(padOn);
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
        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = text("Pantalla Dual", 26, p.text, true);
        title.setLetterSpacing(-0.01f);
        row.addView(title, margins(wrapWrap(), 12, 0, 0, 0));
        return row;
    }

    private View statusCard() {
        statusBox = new LinearLayout(activity);
        statusBox.setOrientation(LinearLayout.HORIZONTAL);
        statusBox.setGravity(Gravity.CENTER_VERTICAL);
        statusBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        statusBox.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusBox.setMinimumHeight(dp(56));

        statusDot = new View(activity);
        statusBox.addView(statusDot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        statusSpinner = new ProgressBar(activity, null, android.R.attr.progressBarStyleSmall);
        statusSpinner.setIndeterminateTintList(ColorStateList.valueOf(p.accent));
        statusBox.addView(statusSpinner, new LinearLayout.LayoutParams(dp(16), dp(16)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        statusTitle = text("", 14, p.text, true);
        statusDetail = text("", 13, p.text2, false);
        texts.addView(statusTitle);
        texts.addView(statusDetail);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        statusBox.addView(texts, lp);
        setStatus(NEUTRAL, "Conecta el teléfono principal", "Cable USB con adaptador OTG en este teléfono.");
        return statusBox;
    }

    private View serverCard() {
        LinearLayout card = card();
        card.setPadding(dp(16), dp(16), dp(16), dp(12));
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(iconTile(Glyph.DOWNLOAD), new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text("Falta un componente", 17, p.text, true));
        TextView body = text("El servidor de scrcpy " + ServerFile.VERSION + " se descarga una sola vez y se "
                + "verifica con su huella SHA-256 antes de usarlo.", 13, p.text2, false);
        body.setPadding(0, dp(3), 0, 0);
        texts.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(14);
        top.addView(texts, lp);
        card.addView(top);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        downloadButton = primaryButton("Descargar");
        downloadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onDownloadServer();
            }
        });
        buttons.addView(downloadButton, new LinearLayout.LayoutParams(0, dp(48), 1f));
        TextView pick = textButton("Elegir archivo");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onPickServer();
            }
        });
        buttons.addView(pick, margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
                8, 0, 0, 0));
        card.addView(buttons, margins(matchWrap(), 0, 14, 0, 0));
        return card;
    }

    private View modeCard(int glyph, String title, String description, final boolean emulator) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(12), dp(16));
        GradientDrawable content = rounded(p.surface, dp(20));
        content.setStroke(dp(1), p.line);
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), content, rounded(Color.WHITE, dp(20))));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onStartMode(emulator);
            }
        });
        card.addView(iconTile(glyph), new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 17, p.text, true));
        TextView desc = text(description, 13, p.text2, false);
        desc.setPadding(0, dp(3), 0, 0);
        texts.addView(desc);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(8);
        card.addView(texts, lp);

        ImageView chevron = new ImageView(activity);
        chevron.setImageDrawable(new Glyph(Glyph.CHEVRON_RIGHT, p.text3, dp(20)));
        card.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        card.setContentDescription(title + ". " + description);
        modeCards.add(card);
        return card;
    }

    private View iconTile(int glyph) {
        ImageView tile = new ImageView(activity);
        tile.setBackground(rounded(p.accentSoft, dp(14)));
        tile.setScaleType(ImageView.ScaleType.CENTER);
        tile.setImageDrawable(new Glyph(glyph, p.accent, dp(26)));
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return tile;
    }

    private View switchRow(String title, String subtitle, final String key, boolean byDefault,
                           final FlatSwitch.Listener extra) {
        LinearLayout row = row();
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 15, p.text, false));
        if (subtitle != null) {
            TextView sub = text(subtitle, 12, p.text3, false);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(12);
        row.addView(texts, lp);

        final FlatSwitch sw = new FlatSwitch(activity, p);
        sw.setChecked(prefs.getBoolean(key, byDefault), false);
        sw.setListener(new FlatSwitch.Listener() {
            @Override
            public void onChanged(boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
                if (extra != null) {
                    extra.onChanged(checked);
                }
            }
        });
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.toggle();
                v.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
            }
        });
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                FlatSwitch.describe(info, sw.isChecked());
            }

            @Override
            public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
                super.onInitializeAccessibilityEvent(host, event);
                FlatSwitch.describe(event, sw.isChecked());
            }
        });
        return row;
    }

    /** "Diseño" with a two-option segmented control: 3DS / DS. */
    private View segmentedRow(String title) {
        LinearLayout row = row();
        row.setClickable(false);
        row.setBackground(null);
        row.addView(text(title, 15, p.text, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setPadding(dp(2), dp(2), dp(2), dp(2));
        GradientDrawable groupBg = rounded(p.bg, dp(10));
        groupBg.setStroke(dp(1), p.line);
        group.setBackground(groupBg);
        String[] labels = {"3DS", "DS"};
        final int[] styles = {PadLayout.STYLE_3DS, PadLayout.STYLE_DS};
        final TextView[] options = new TextView[labels.length];
        int current = prefs.getInt(MainActivity.PREF_STYLE, PadLayout.STYLE_3DS);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView option = text(labels[i], 13, p.text2, false);
            option.setGravity(Gravity.CENTER);
            option.setPadding(dp(16), dp(6), dp(16), dp(6));
            option.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.edit().putInt(MainActivity.PREF_STYLE, styles[index]).apply();
                    selectSegment(options, index);
                }
            });
            options[i] = option;
            group.addView(option);
        }
        selectSegment(options, current == PadLayout.STYLE_DS ? 1 : 0);
        row.addView(group);
        return row;
    }

    private void selectSegment(TextView[] options, int selected) {
        for (int i = 0; i < options.length; i++) {
            TextView o = options[i];
            boolean on = i == selected;
            if (on) {
                GradientDrawable bg = rounded(p.surface, dp(8));
                bg.setStroke(dp(1), p.line);
                o.setBackground(bg);
            } else {
                o.setBackground(null);
            }
            o.setTextColor(on ? p.text : p.text2);
            o.setTypeface(on ? medium : Typeface.DEFAULT);
            o.setSelected(on);
            o.setContentDescription(o.getText() + (on ? ", seleccionado" : ""));
        }
    }

    private View accordion(String title, String body, View extra) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = row();
        head.addView(text(title, 15, p.text, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final ImageView chevron = new ImageView(activity);
        chevron.setImageDrawable(new Glyph(Glyph.CHEVRON_DOWN, p.text3, dp(20)));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        head.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        box.addView(head);

        final LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), dp(16));
        TextView text = text(body, 14, p.text2, false);
        text.setLineSpacing(dp(3), 1f);
        content.addView(text);
        if (extra != null) {
            content.addView(extra, margins(wrapWrap(), 0, 14, 0, 0));
        }
        content.setVisibility(View.GONE);
        box.addView(content);
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = content.getVisibility() != View.VISIBLE;
                content.setVisibility(open ? View.VISIBLE : View.GONE);
                chevron.animate().rotation(open ? 180f : 0f).setDuration(160).start();
            }
        });
        return box;
    }

    // ------------------------------------------------------------------ building blocks

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = rounded(p.surface, dp(20));
        bg.setStroke(dp(1), p.line);
        card.setBackground(bg);
        card.setClipToOutline(true); // keeps the rows' ripples inside the rounded corners
        return card;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), null, new ColorDrawable(Color.WHITE)));
        row.setClickable(true);
        return row;
    }

    private View divider() {
        View v = new View(activity);
        v.setBackgroundColor(p.line);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private TextView sectionLabel(String label) {
        TextView t = text(label.toUpperCase(Locale.ROOT), 12, p.text3, true);
        t.setLetterSpacing(0.05f);
        t.setPadding(dp(4), dp(28), dp(4), dp(10));
        return t;
    }

    private TextView primaryButton(String label) {
        TextView b = text(label, 15, p.onInk, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(20), 0, dp(20), 0);
        b.setBackground(pressable(p.ink, dp(12)));
        return b;
    }

    private TextView textButton(String label) {
        TextView b = text(label, 15, p.accent, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), null, rounded(Color.WHITE, dp(12))));
        return b;
    }

    private TextView softButton(String label) {
        TextView b = text(label, 14, p.accent, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(44));
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setBackground(pressable(p.accentSoft, dp(12)));
        return b;
    }

    private Drawable pressable(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(p.ripple), rounded(color, radius), rounded(Color.WHITE, radius));
    }

    private TextView text(String value, int sp, int color, boolean mediumWeight) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (mediumWeight) {
            t.setTypeface(medium);
        }
        t.setLineSpacing(0f, 1.1f);
        return t;
    }

    private static GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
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
