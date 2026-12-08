// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// Declarations only (Android 7, API 24, the app's minimum), checked against AOSP's public API list
// (api/current.txt, android-7.0.0_r1). build.sh leaves them out of the APK; on the phone the
// system's own class is used.

package android.view;

import android.graphics.Bitmap;
import android.os.Handler;

public final class PixelCopy {
    public static final int SUCCESS = 0;
    public static final int ERROR_UNKNOWN = 1;
    public static final int ERROR_TIMEOUT = 2;
    public static final int ERROR_SOURCE_NO_DATA = 3;
    public static final int ERROR_SOURCE_INVALID = 4;
    public static final int ERROR_DESTINATION_INVALID = 5;

    private PixelCopy() {
    }

    public interface OnPixelCopyFinishedListener {
        void onPixelCopyFinished(int copyResult);
    }

    public static void request(SurfaceView source, Bitmap dest, OnPixelCopyFinishedListener listener,
                               Handler listenerThread) {
        throw new RuntimeException("Stub!");
    }

    public static void request(Surface source, Bitmap dest, OnPixelCopyFinishedListener listener,
                               Handler listenerThread) {
        throw new RuntimeException("Stub!");
    }
}
