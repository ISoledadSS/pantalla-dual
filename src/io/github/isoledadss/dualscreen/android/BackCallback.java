// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.Activity;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Back for Android 13 and newer: an app that targets Android 16 gets neither onBackPressed() nor
 * KEYCODE_BACK there, only these callbacks. Only {@link Compat} touches this class, and only on
 * Android 13 or newer, where the interface it implements exists.
 */
final class BackCallback implements OnBackInvokedCallback {

    private final Runnable action;

    private BackCallback(Runnable action) {
        this.action = action;
    }

    @Override
    public void onBackInvoked() {
        action.run();
    }

    static Object register(Activity activity, Runnable action) {
        OnBackInvokedDispatcher d = dispatcher(activity);
        if (d == null) {
            return null;
        }
        BackCallback callback = new BackCallback(action);
        d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        return callback;
    }

    static void unregister(Activity activity, Object registration) {
        OnBackInvokedDispatcher d = dispatcher(activity);
        if (d != null && registration instanceof BackCallback) {
            d.unregisterOnBackInvokedCallback((BackCallback) registration);
        }
    }

    private static OnBackInvokedDispatcher dispatcher(Activity activity) {
        try {
            // Activity.getOnBackInvokedDispatcher(), public since Android 13.
            return (OnBackInvokedDispatcher) Activity.class.getMethod("getOnBackInvokedDispatcher").invoke(activity);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
