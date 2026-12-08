// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// Declarations only (Android 13, API 33), checked against AOSP's public API list
// (core/api/current.txt, android-13.0.0_r1). build.sh leaves them out of the APK; on the phone
// the system's own classes are used.

package android.window;

public interface OnBackInvokedCallback {
    void onBackInvoked();
}
