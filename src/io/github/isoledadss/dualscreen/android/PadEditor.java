// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.isoledadss.dualscreen.pad.PadCustom;
import io.github.isoledadss.dualscreen.pad.PadLayout;

/**
 * Moving and resizing the on-screen controls. A bar on top (layouts, smaller, bigger, reset,
 * done) and under it the controls at the proportions of the full screen, only smaller, so every
 * place and size carries over exactly. Each change is saved as soon as a control is let go.
 */
final class PadEditor implements GamepadView.Listener {

    interface Host {
        void onEditorDone(int style);
    }

    static final String PREF_PREFIX = "editado_";

    /** The controller mode's layouts, in the order the app offers them, with their names. */
    static final int[] CONTROLLER_STYLES = {PadLayout.STYLE_3DS_PAD, PadLayout.STYLE_DS_PAD, PadLayout.STYLE_SWITCH,
            PadLayout.STYLE_N64, PadLayout.STYLE_GBA, PadLayout.STYLE_GB, PadLayout.STYLE_PS, PadLayout.STYLE_PSP};
    static final String[] CONTROLLER_NAMES = {"3DS", "DS", "Switch", "N64", "Game Boy Advance",
            "Game Boy y Game Boy Color", "PS1 y PS2", "PSP"};

    /** Every layout the editor can open: the emulator mode's two, then the controller mode's. */
    private static final int[] STYLES = {PadLayout.STYLE_3DS, PadLayout.STYLE_DS, PadLayout.STYLE_3DS_PAD,
            PadLayout.STYLE_DS_PAD, PadLayout.STYLE_SWITCH, PadLayout.STYLE_N64, PadLayout.STYLE_GBA,
            PadLayout.STYLE_GB, PadLayout.STYLE_PS, PadLayout.STYLE_PSP};
    /** Short, for the bar. */
    private static final String[] NAMES = {"3DS, emulador", "DS, emulador", "3DS", "DS", "Switch", "N64", "GBA",
            "GB y GBC", "PS1 y PS2", "PSP"};
    /** Long, for the list. */
    private static final String[] LONG_NAMES = {"Modo emulador: 3DS", "Modo emulador: DS", "Mando: 3DS", "Mando: DS",
            "Mando: Switch", "Mando: N64", "Mando: Game Boy Advance", "Mando: Game Boy y Game Boy Color",
            "Mando: PS1 y PS2", "Mando: PSP"};

    private static final int SURFACE = Color.argb(245, 20, 22, 25);
    private static final int LINE = Color.rgb(41, 45, 50);
    private static final int ACCENT = Color.rgb(138, 181, 255);
    private static final int TEXT2 = Color.rgb(184, 191, 204);

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Host host;
    private final int screenWidth;
    private final int screenHeight;
    private final FrameLayout root;
    private final TextView smaller;
    private final TextView bigger;
    private final TextView hint;
    private final TextView chooser;
    private GamepadView pad;
    private int style;

    /**
     * @param withTabs every layout (from the first page) or only {@code style} (during a session)
     * @param screenWidth the screen in landscape, which the controls are laid out for
     */
    PadEditor(Activity activity, SharedPreferences prefs, int style, boolean withTabs, int screenWidth,
              int screenHeight, Host host) {
        this.activity = activity;
        this.prefs = prefs;
        this.host = host;
        this.screenWidth = Math.max(screenWidth, screenHeight);
        this.screenHeight = Math.min(screenWidth, screenHeight);
        this.style = PadLayout.validStyle(style);

        root = new FrameLayout(activity);
        root.setBackgroundColor(Color.BLACK);
        root.setClickable(true); // nothing reaches a session underneath

        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), 0, dp(8), 0);
        LayerDrawable barBg = new LayerDrawable(new Drawable[]{new ColorDrawable(SURFACE), new ColorDrawable(LINE)});
        barBg.setLayerGravity(1, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        barBg.setLayerHeight(1, Math.max(1, dp(1)));
        bar.setBackground(barBg);

        if (withTabs) {
            chooser = button("", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    chooseStyle();
                }
            });
            chooser.setTextColor(ACCENT);
            bar.addView(chooser);
            bar.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));
        } else {
            chooser = null;
            TextView title = label("Mover y ajustar: " + name(this.style));
            bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        smaller = button("−", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pad != null) {
                    pad.scaleSelected(1f / 1.1f);
                }
            }
        });
        smaller.setContentDescription("Más chico");
        bigger = button("+", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pad != null) {
                    pad.scaleSelected(1.1f);
                }
            }
        });
        bigger.setContentDescription("Más grande");
        smaller.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        bigger.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        bar.addView(smaller);
        bar.addView(bigger);
        bar.addView(button("Restablecer", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pad != null) {
                    pad.resetLayout();
                }
            }
        }));
        bar.addView(button("Listo", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PadEditor.this.host.onEditorDone(PadEditor.this.style);
            }
        }));
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barHeight(), Gravity.TOP));

        hint = label("Arrastra un control para moverlo. Con un segundo dedo, cambia su tamaño.");
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.bottomMargin = dp(10);
        root.addView(hint, hlp);

        showStyle(this.style);
    }

    View view() {
        return root;
    }

    int style() {
        return style;
    }

    static String name(int style) {
        for (int i = 0; i < STYLES.length; i++) {
            if (STYLES[i] == style) {
                return NAMES[i];
            }
        }
        return NAMES[0];
    }

    /** The list of every layout, the one on screen marked. */
    private void chooseStyle() {
        int checked = 0;
        for (int i = 0; i < STYLES.length; i++) {
            if (STYLES[i] == style) {
                checked = i;
            }
        }
        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Diseño")
                .setSingleChoiceItems(LONG_NAMES, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        showStyle(STYLES[which]);
                    }
                })
                .show();
    }

    static PadCustom load(SharedPreferences prefs, int style) {
        return PadCustom.decode(prefs.getString(PREF_PREFIX + style, null));
    }

    private void showStyle(int s) {
        style = PadLayout.validStyle(s);
        if (pad != null) {
            root.removeView(pad);
        }
        pad = new GamepadView(activity, this, false, style, load(prefs, style));
        // The full screen, scaled to fit under the bar: the same proportions, so the same places.
        float k = (screenHeight - barHeight()) / (float) screenHeight;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(screenWidth * k),
                Math.round(screenHeight * k), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = barHeight();
        root.addView(pad, 0, lp);
        pad.setEditing(true, style == PadLayout.STYLE_3DS || style == PadLayout.STYLE_DS);
        if (chooser != null) {
            chooser.setText(name(style) + "  ▾");
            chooser.setContentDescription("Diseño: " + name(style) + ". Cambiar");
        }
        hint.bringToFront();
    }

    // ------------------------------------------------------------------ GamepadView.Listener

    @Override
    public void onLayoutChanged(PadLayout layout) {
    }

    @Override
    public void onPadReport(byte[] report) {
    }

    @Override
    public void onVideoTouch(int action, int pointerId, int x, int y) {
    }

    @Override
    public void onMenu() {
    }

    @Override
    public void onEdited(int style, PadCustom custom) {
        SharedPreferences.Editor e = prefs.edit();
        if (custom.isEmpty()) {
            e.remove(PREF_PREFIX + style);
        } else {
            e.putString(PREF_PREFIX + style, custom.encode());
        }
        e.apply();
    }

    @Override
    public void onSelected(String partId) {
        boolean on = partId != null;
        smaller.setEnabled(on);
        bigger.setEnabled(on);
        smaller.setAlpha(on ? 1f : 0.35f);
        bigger.setAlpha(on ? 1f : 0.35f);
        if (on) {
            hint.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------ views

    private TextView button(String text, View.OnClickListener listener) {
        TextView b = label(text);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Fonts.semibold(activity));
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(dp(48));
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), null,
                new ColorDrawable(Color.WHITE)));
        b.setOnClickListener(listener);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, barHeight()));
        return b;
    }

    private TextView label(String text) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(TEXT2);
        t.setTypeface(Fonts.regular(activity));
        t.setPadding(dp(8), 0, dp(8), 0);
        return t;
    }

    private int barHeight() {
        return dp(52);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
