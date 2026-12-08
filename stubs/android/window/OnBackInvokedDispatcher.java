// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// Declarations only (Android 13, API 33): see OnBackInvokedCallback.java in this folder.

package android.window;

public interface OnBackInvokedDispatcher {
    int PRIORITY_DEFAULT = 0;
    int PRIORITY_OVERLAY = 1000000;

    void registerOnBackInvokedCallback(int priority, OnBackInvokedCallback callback);

    void unregisterOnBackInvokedCallback(OnBackInvokedCallback callback);
}
