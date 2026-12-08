// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.view.View;
import android.view.WindowInsets;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * The few newer platform calls the app makes while compiling against android-23.jar: by
 * reflection on public SDK methods, or through classes that only load where they exist.
 */
final class Compat {

    /** PendingIntent.FLAG_MUTABLE (API 31): the system fills in the result (USB permission, installs). */
    private static final int FLAG_MUTABLE = 0x02000000;
    /** Context.RECEIVER_NOT_EXPORTED (API 33): only the system and this app can reach the receiver. */
    private static final int RECEIVER_NOT_EXPORTED = 0x4;

    private Compat() {
    }

    /** Flags for a PendingIntent the system has to fill in. Mutable has to be said out loud from Android 12. */
    static int mutable(int flags) {
        return Build.VERSION.SDK_INT >= 31 ? flags | FLAG_MUTABLE : flags;
    }

    /**
     * A receiver closed to other apps: broadcasts come only from the system and from this app's
     * own PendingIntents. Android 14 requires saying so for anything but system broadcasts.
     */
    static void registerPrivateReceiver(Context context, BroadcastReceiver receiver, IntentFilter filter,
            String permission, Handler handler) {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                Method m = Context.class.getMethod("registerReceiver", BroadcastReceiver.class,
                        IntentFilter.class, String.class, Handler.class, int.class);
                m.invoke(context, receiver, filter, permission, handler, RECEIVER_NOT_EXPORTED);
                return;
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                }
                throw new IllegalStateException(cause);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e); // a public method since Android 8: not expected
            }
        }
        context.registerReceiver(receiver, filter, permission, handler);
    }

    /**
     * Pads a page so nothing sits under the status bar, the navigation bar or a camera cutout.
     * From Android 15 on, an app that targets it is drawn behind the bars (edge to edge); before,
     * the system keeps the page out of their way by itself, so this does nothing there.
     */
    static void padForSystemBars(View page) {
        if (Build.VERSION.SDK_INT < 35) {
            return;
        }
        page.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int[] cut = cutout(insets);
                v.setPadding(Math.max(insets.getSystemWindowInsetLeft(), cut[0]),
                        Math.max(insets.getSystemWindowInsetTop(), cut[1]),
                        Math.max(insets.getSystemWindowInsetRight(), cut[2]),
                        Math.max(insets.getSystemWindowInsetBottom(), cut[3]));
                return insets;
            }
        });
        page.requestApplyInsets();
    }

    /** Left, top, right and bottom of the display cutout's safe area (Android 9); zeros without one. */
    private static int[] cutout(WindowInsets insets) {
        int[] safe = new int[4];
        if (Build.VERSION.SDK_INT < 28) {
            return safe;
        }
        try {
            Object c = WindowInsets.class.getMethod("getDisplayCutout").invoke(insets);
            if (c != null) {
                Class<?> k = c.getClass();
                safe[0] = (Integer) k.getMethod("getSafeInsetLeft").invoke(c);
                safe[1] = (Integer) k.getMethod("getSafeInsetTop").invoke(c);
                safe[2] = (Integer) k.getMethod("getSafeInsetRight").invoke(c);
                safe[3] = (Integer) k.getMethod("getSafeInsetBottom").invoke(c);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new int[4]; // without the cutout, the bars still count
        }
        return safe;
    }

    /**
     * Takes the back gesture and button for {@code onBack} (Android 13 and newer), or lets them
     * go again with {@code onBack} null. Apps that target Android 16 get no onBackPressed() and no
     * KEYCODE_BACK there; elsewhere this does nothing and onBackPressed() keeps working. Returns
     * the registration to pass back later, or null.
     */
    static Object interceptBack(Activity activity, Object registration, Runnable onBack) {
        if (Build.VERSION.SDK_INT < 33) {
            return null;
        }
        if (registration != null) {
            BackCallback.unregister(activity, registration);
        }
        return onBack == null ? null : BackCallback.register(activity, onBack);
    }
}
