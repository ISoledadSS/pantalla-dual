// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.LeadingMarginSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.isoledadss.dualscreen.update.Notes;

/** The notes of a version, set like the rest of the app: Barlow, ink, and links in blue. */
final class NotesDialog {

    private NotesDialog() {
    }

    static void show(Activity activity, String title, String markdown) {
        Palette p = Palette.of(activity);
        float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24, density), dp(4, density), dp(24, density), dp(8, density));

        for (Notes.Block block : Notes.parse(markdown)) {
            TextView t = new TextView(activity);
            t.setIncludeFontPadding(false);
            t.setTextColor(p.text);
            t.setLinkTextColor(p.accent);
            t.setLineSpacing(0f, 1.18f);
            int top;
            if (block.kind == Notes.HEADING) {
                t.setTypeface(Fonts.semibold(activity));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                top = box.getChildCount() == 0 ? 4 : 20;
            } else {
                t.setTypeface(Fonts.regular(activity));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                top = box.getChildCount() == 0 ? 4 : 10;
            }

            SpannableStringBuilder s = new SpannableStringBuilder();
            String bullet = "•  ";
            if (block.kind == Notes.ITEM) {
                s.append(bullet);
            }
            boolean links = false;
            for (Notes.Span span : block.spans) {
                int start = s.length();
                s.append(span.text);
                if (span.kind == Notes.CODE) {
                    s.setSpan(new TypefaceSpan("monospace"), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (span.kind == Notes.LINK) {
                    s.setSpan(new URLSpan(span.url), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    links = true;
                }
            }
            if (block.kind == Notes.ITEM) {
                // The lines after the first start under the text, not under the bullet.
                int indent = Math.round(t.getPaint().measureText(bullet));
                s.setSpan(new LeadingMarginSpan.Standard(0, indent), 0, s.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
            }
            t.setText(s);
            if (links) {
                t.setMovementMethod(LinkMovementMethod.getInstance());
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(top, density);
            box.addView(t, lp);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        new AlertDialog.Builder(activity, p.dark
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton("Listo", null)
                .show();
    }

    private static int dp(int value, float density) {
        return Math.round(value * density);
    }
}
