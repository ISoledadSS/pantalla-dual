// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
 * connection status and how to connect (cable or wireless), the three modes as a list and the
 * settings as rows. No cards and no explanations: only type, thin lines and one blue for what
 * can be touched. The help lives in FAQ.md on GitHub, one tap away.
 */
final class HomeScreen {

    interface Actions {
        /** MainActivity.MODE_EMULATOR, MODE_CONTROLLER, MODE_EXTENDED or MODE_BLUETOOTH. */
        void onStartMode(int mode);

        void onDownloadServer();

        void onPickServer();

        /** Cable or wireless was chosen (already saved). */
        void onLinkChanged(boolean wireless);

        /** Wireless debugging: pair with the 6-digit code. */
        void onPair();

        void onForgetPairing();

        void onPrepareWireless();

        void onStopWireless();

        void onOpenRepository();

        /** The help (FAQ.md on GitHub), at one of its sections or at the top if null. */
        void onOpenHelp(String section);

        /** Download and install the version offered on the page. */
        void onUpdate();

        /** The notes of the version offered on the page. */
        void onUpdateNotes();

        /** Look for a new version now. */
        void onCheckUpdate();

        /** «Buscar actualizaciones» was turned on or off (already saved). */
        void onUpdatesChanged(boolean enabled);

        /** Move and resize the on-screen controls. */
        void onEditPad();
    }

    static final int NEUTRAL = 0;
    static final int OK = 1;
    static final int WORKING = 2;
    static final int ERROR = 3;

    static final String REPOSITORY = "github.com/ISoledadSS/pantalla-dual";

    /** The help on GitHub; sections are the anchors GitHub makes from FAQ.md's headings. */
    static final String HELP_URL = "https://" + REPOSITORY + "/blob/main/FAQ.md";
    static final String HELP_WIRELESS = "cómo-conecto-sin-cable";
    static final String HELP_SECURITY = "seguridad";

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
    private View updateSection;
    private TextView updateTitle;
    private TextView updateDetail;
    private View updateLinks;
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
    /** The emulator screen's shape: it only counts without on-screen controls, or with a gamepad here. */
    private View shapeRow;
    private boolean padOn;
    private boolean gamepadHere;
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
        page.addView(status(), margins(matchWrap(), 0, 2, 0, 0));
        serverSection = serverSection();
        serverSection.setVisibility(View.GONE);
        page.addView(serverSection, matchWrap());
        updateSection = updateSection();
        page.addView(updateSection, margins(matchWrap(), 0, 18, 0, 0));
        setUpdate(null);

        boolean wireless = WirelessLink.isWireless(prefs);
        page.addView(connectionRow(), margins(matchWrap(), 0, 16, 0, 0));
        page.addView(divider(), lineParams());
        wirelessSection = wirelessSection();
        wirelessSection.setVisibility(wireless ? View.VISIBLE : View.GONE);
        page.addView(wirelessSection, matchWrap());

        page.addView(heading("Modos"));
        page.addView(modeRow(Drawings.EMULATOR, "Modo emulador", "La pantalla de abajo, con controles.",
                MainActivity.MODE_EMULATOR));
        page.addView(divider(), margins(lineParams(), 70, 0, 0, 0));
        page.addView(modeRow(Drawings.CONTROLLER, "Modo mando", "Este teléfono como control, por cable o wifi.",
                MainActivity.MODE_CONTROLLER));
        page.addView(divider(), margins(lineParams(), 70, 0, 0, 0));
        page.addView(modeRow(Drawings.EXTENDED, "Pantalla extendida", "Apps del principal en esta pantalla.",
                MainActivity.MODE_EXTENDED));
        page.addView(divider(), margins(lineParams(), 70, 0, 0, 0));
        // Without debugging or the server: neither dims it. Below Android 9 it cannot work at all.
        boolean bluetooth = Build.VERSION.SDK_INT >= BluetoothPad.MIN_SDK;
        View bluetoothRow = modeRow(Drawings.BLUETOOTH, "Mando Bluetooth", bluetooth
                ? "Para jugar entre varios o en una PC, sin cable ni depuración."
                : "Necesita Android 9 o más reciente.",
                MainActivity.MODE_BLUETOOTH);
        modeRows.remove(bluetoothRow);
        bluetoothRow.setAlpha(bluetooth ? 1f : 0.45f);
        page.addView(bluetoothRow);
        page.addView(divider(), lineParams());

        page.addView(heading("Controles"));
        gamepadRow = gamepadRow();
        gamepadDivider = divider();
        page.addView(gamepadRow);
        page.addView(gamepadDivider, lineParams());
        setGamepad(null);
        final View layoutRow = choiceRow("Emulador", new String[]{"3DS", "DS"},
                new int[]{PadLayout.STYLE_3DS, PadLayout.STYLE_DS}, MainActivity.PREF_STYLE,
                MainActivity.emulatorStyle(prefs));
        final View vibrateRow = checkRow("Vibrar al pulsar", null, MainActivity.PREF_VIBRATE, true, null);
        padDependent.add(layoutRow); // vibration also serves the controller mode
        page.addView(checkRow("Controles en pantalla", null, MainActivity.PREF_PAD, true,
                new FlatCheckbox.Listener() {
                    @Override
                    public void onChanged(boolean checked) {
                        updatePadDependent(checked);
                    }
                }));
        page.addView(divider(), lineParams());
        page.addView(layoutRow);
        page.addView(divider(), lineParams());
        shapeRow = pickerRow("Pantalla sin controles", MainActivity.SHAPE_NAMES, MainActivity.SHAPE_CHOICES,
                MainActivity.SHAPES, MainActivity.PREF_SCREEN_SHAPE,
                prefs.getInt(MainActivity.PREF_SCREEN_SHAPE, MainActivity.SHAPE_AUTO));
        page.addView(shapeRow);
        page.addView(divider(), lineParams());
        page.addView(pickerRow("Mando", PadEditor.CONTROLLER_NAMES, PadEditor.CONTROLLER_STYLES,
                MainActivity.PREF_CONTROLLER_STYLE, MainActivity.controllerStyle(prefs)));
        page.addView(divider(), lineParams());
        page.addView(vibrateRow);
        page.addView(divider(), lineParams());
        TextView edit = link("Mover y ajustar controles");
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onEditPad();
            }
        });
        page.addView(edit, margins(wrapWrap(), 0, 4, 0, 0));
        updatePadDependent(prefs.getBoolean(MainActivity.PREF_PAD, true));

        page.addView(heading("Pantalla extendida"));
        page.addView(choiceRow("Orientación", new String[]{"Vertical", "Horizontal"},
                new int[]{MainActivity.EXTENDED_PORTRAIT, MainActivity.EXTENDED_LANDSCAPE},
                MainActivity.PREF_EXTENDED_ORIENTATION,
                prefs.getInt(MainActivity.PREF_EXTENDED_ORIENTATION, MainActivity.EXTENDED_PORTRAIT)));

        page.addView(heading("Avanzado"));
        page.addView(checkRow("Estadísticas", null, MainActivity.PREF_STATS, false, null));
        page.addView(divider(), lineParams());
        page.addView(checkRow("Buscar actualizaciones", null, Updater.PREF_ENABLED, true,
                new FlatCheckbox.Listener() {
                    @Override
                    public void onChanged(boolean checked) {
                        HomeScreen.this.actions.onUpdatesChanged(checked);
                    }
                }));
        page.addView(divider(), lineParams());

        page.addView(helpLink("Ayuda", null), margins(wrapWrap(), 0, 24, 0, 0));
        page.addView(helpLink("Seguridad", HELP_SECURITY), wrapWrap());
        TextView code = link("Código en GitHub");
        code.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onOpenRepository();
            }
        });
        page.addView(code, wrapWrap());
        TextView check = link("Buscar actualización");
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeScreen.this.actions.onCheckUpdate();
            }
        });
        page.addView(check, wrapWrap());
        TextView colophon = text("Pantalla Dual " + version + ". Licencia Apache 2.0.", 15, p.text2, REGULAR);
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
        gamepadHere = name != null;
        updateShapeRow();
        int visibility = name == null ? View.GONE : View.VISIBLE;
        gamepadRow.setVisibility(visibility);
        gamepadDivider.setVisibility(visibility);
        if (name != null) {
            gamepadName.setText(name.isEmpty() ? "Mando conectado" : "Mando conectado: " + name);
        }
    }

    /** A newer version to offer, or null to hide the lines. */
    void setUpdate(String version) {
        updateSection.setVisibility(version == null ? View.GONE : View.VISIBLE);
        if (version == null) {
            return;
        }
        updateTitle.setText("Versión " + version + " disponible");
        updateDetail.setVisibility(View.GONE);
        updateLinks.setVisibility(View.VISIBLE);
    }

    /** While it downloads, checks or waits for the system: what is happening, and no links. */
    void setUpdateProgress(String detail) {
        updateDetail.setText(detail);
        updateDetail.setTextColor(p.text2);
        updateDetail.setVisibility(View.VISIBLE);
        updateLinks.setVisibility(View.GONE);
    }

    /** What went wrong; the links come back to try again. */
    void setUpdateError(String detail) {
        updateDetail.setText(detail);
        updateDetail.setTextColor(p.error);
        updateDetail.setVisibility(View.VISIBLE);
        updateLinks.setVisibility(View.VISIBLE);
    }

    void setDownloading(boolean busy) {
        downloadButton.setEnabled(!busy);
        downloadButton.setAlpha(busy ? 0.5f : 1f);
        downloadButton.setText(busy ? "Descargando..." : "Descargar el servidor");
    }

    private void updatePadDependent(boolean padOn) {
        this.padOn = padOn;
        for (View v : padDependent) {
            v.setAlpha(padOn ? 1f : 0.4f);
            setEnabledDeep(v, padOn);
        }
        updateShapeRow();
    }

    /** A gamepad on this phone replaces the on-screen controls, so then the shape counts too. */
    private void updateShapeRow() {
        if (shapeRow == null) {
            return;
        }
        boolean counts = !padOn || gamepadHere;
        shapeRow.setAlpha(counts ? 1f : 0.4f);
        setEnabledDeep(shapeRow, counts);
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

    /** "Versión 0.8 disponible", with its two links, under a blue bar like the status. */
    private View updateSection() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        View bar = new View(activity);
        bar.setBackgroundColor(p.accent);
        box.addView(bar, new LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), dp(2), 0, 0);
        updateTitle = text("", 17, p.text, SEMIBOLD);
        texts.addView(updateTitle);
        updateDetail = text("", 16, p.text2, REGULAR);
        updateDetail.setPadding(0, dp(4), 0, dp(2));
        texts.addView(updateDetail);

        LinearLayout links = new LinearLayout(activity);
        links.setOrientation(LinearLayout.HORIZONTAL);
        TextView install = link("Actualizar");
        install.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onUpdate();
            }
        });
        links.addView(install, wrapWrap());
        TextView notes = link("Novedades");
        notes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onUpdateNotes();
            }
        });
        links.addView(notes, margins(wrapWrap(), 28, 0, 0, 0));
        updateLinks = links;
        texts.addView(links);
        box.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return box;
    }

    private View serverSection() {
        LinearLayout section = new LinearLayout(activity);
        section.setOrientation(LinearLayout.VERTICAL);
        section.addView(heading("Falta el servidor de scrcpy"));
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

    /** "Conexión": cable or wireless, as words like «Emulador». */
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
        pairedInfo = text("", 16, p.text, REGULAR);
        pairedInfo.setLineSpacing(0f, 1.22f);
        section.addView(pairedInfo, margins(matchWrap(), 0, 12, 0, 0));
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
        section.addView(unfolding("Sin depuración inalámbrica", legacy), margins(matchWrap(), 0, 4, 0, 0));
        section.addView(helpLink("Cómo conectar sin cable", HELP_WIRELESS), wrapWrap());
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
        return row;
    }

    /**
     * A setting with its options as words, the chosen one underlined: «Emulador: 3DS DS».
     * The options scroll sideways if the row is too narrow for them.
     */
    private View choiceRow(final String title, String[] labels, final int[] values, final String pref, int current) {
        LinearLayout row = settingRow();
        row.setClickable(false);
        row.setBackground(null);
        row.setPadding(dp(2), dp(4), 0, dp(4));
        row.addView(text(title, 17, p.text, REGULAR), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.HORIZONTAL);
        list.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        final TextView[] options = new TextView[labels.length];
        int selected = 0;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView option = option(labels[i]);
            option.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.edit().putInt(pref, values[index]).apply();
                    select(options, index, title);
                }
            });
            options[i] = option;
            list.addView(option);
            if (values[i] == current) {
                selected = i;
            }
        }
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END));
        row.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        select(options, selected, title);
        return row;
    }

    /** A setting whose value opens a list to pick from: «Mando   Switch ›». */
    private View pickerRow(final String title, final String[] labels, final int[] values, final String pref,
                           int current) {
        return pickerRow(title, labels, labels, values, pref, current);
    }

    /** {@code choices}: what the list says for each value, when the row's short name is not enough. */
    private View pickerRow(final String title, final String[] labels, final String[] choices, final int[] values,
                           final String pref, int current) {
        LinearLayout row = settingRow();
        row.addView(text(title, 17, p.text, REGULAR),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) {
                index = i;
            }
        }
        final int[] chosen = {index};
        final TextView value = text(labels[index], 17, p.text, SEMIBOLD);
        row.addView(value);
        ImageView chevron = new ImageView(activity);
        chevron.setImageDrawable(Drawings.chevron(p.accent, 2.2f * density, dp(9), dp(15)));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(10), dp(16));
        cp.leftMargin = dp(10);
        cp.rightMargin = dp(6);
        row.addView(chevron, cp);
        row.setContentDescription(title + ": " + labels[index]);
        final LinearLayout clickable = row;
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(activity, p.dark
                        ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                        : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle(title)
                        .setSingleChoiceItems(choices, chosen[0], new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                chosen[0] = which;
                                prefs.edit().putInt(pref, values[which]).apply();
                                value.setText(labels[which]);
                                clickable.setContentDescription(title + ": " + labels[which]);
                            }
                        })
                        .show();
            }
        });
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

    /** A link that shows or hides {@code content} under it, marked with + and −. */
    private View unfolding(final String label, View content) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView head = link(label + " +");
        box.addView(head, wrapWrap());
        content.setPadding(0, dp(2), 0, dp(8));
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

    /** A link to the help on GitHub, at {@code section} or at its top. */
    private TextView helpLink(String label, final String section) {
        TextView t = link(label);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                actions.onOpenHelp(section);
            }
        });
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
