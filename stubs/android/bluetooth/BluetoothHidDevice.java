// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// Declarations only, to compile against: android-23.jar does not have this Android 9 (API 28)
// class. build.sh leaves it out of the APK; on the phone the system's own class is used, so every
// signature here must match the platform's exactly: they and the constants were checked against
// AOSP's public API list for Android 9 (api/current.txt, android-9.0.0_r1).

package android.bluetooth;

import java.util.List;
import java.util.concurrent.Executor;

public final class BluetoothHidDevice implements BluetoothProfile {

    public static final byte SUBCLASS1_NONE = (byte) 0x00;
    public static final byte SUBCLASS2_GAMEPAD = (byte) 0x02;

    public static final byte REPORT_TYPE_INPUT = (byte) 1;
    public static final byte REPORT_TYPE_OUTPUT = (byte) 2;
    public static final byte REPORT_TYPE_FEATURE = (byte) 3;

    public static final byte ERROR_RSP_SUCCESS = (byte) 0;
    public static final byte ERROR_RSP_INVALID_RPT_ID = (byte) 2;
    public static final byte ERROR_RSP_UNSUPPORTED_REQ = (byte) 3;

    private BluetoothHidDevice() {
        throw new RuntimeException("Stub!");
    }

    public abstract static class Callback {
        public Callback() {
            throw new RuntimeException("Stub!");
        }

        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            throw new RuntimeException("Stub!");
        }

        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            throw new RuntimeException("Stub!");
        }

        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            throw new RuntimeException("Stub!");
        }

        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            throw new RuntimeException("Stub!");
        }

        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            throw new RuntimeException("Stub!");
        }

        public void onInterruptData(BluetoothDevice device, byte reportId, byte[] data) {
            throw new RuntimeException("Stub!");
        }

        public void onVirtualCableUnplug(BluetoothDevice device) {
            throw new RuntimeException("Stub!");
        }
    }

    @Override
    public List<BluetoothDevice> getConnectedDevices() {
        throw new RuntimeException("Stub!");
    }

    @Override
    public List<BluetoothDevice> getDevicesMatchingConnectionStates(int[] states) {
        throw new RuntimeException("Stub!");
    }

    @Override
    public int getConnectionState(BluetoothDevice device) {
        throw new RuntimeException("Stub!");
    }

    public boolean registerApp(BluetoothHidDeviceAppSdpSettings sdp, BluetoothHidDeviceAppQosSettings inQos,
            BluetoothHidDeviceAppQosSettings outQos, Executor executor, Callback callback) {
        throw new RuntimeException("Stub!");
    }

    public boolean unregisterApp() {
        throw new RuntimeException("Stub!");
    }

    public boolean sendReport(BluetoothDevice device, int id, byte[] data) {
        throw new RuntimeException("Stub!");
    }

    public boolean replyReport(BluetoothDevice device, byte type, byte id, byte[] data) {
        throw new RuntimeException("Stub!");
    }

    public boolean reportError(BluetoothDevice device, byte error) {
        throw new RuntimeException("Stub!");
    }

    public boolean connect(BluetoothDevice device) {
        throw new RuntimeException("Stub!");
    }

    public boolean disconnect(BluetoothDevice device) {
        throw new RuntimeException("Stub!");
    }
}
