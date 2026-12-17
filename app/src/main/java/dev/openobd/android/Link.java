package dev.openobd.android;

import android.bluetooth.BluetoothDevice;
import android.os.Handler;
import android.os.Looper;
import java.nio.charset.StandardCharsets;

/** Connection state and callbacks are confined to the main thread. */
abstract class Link {
    interface Listener {
        void onStatus(String status);
        void onDetail(String message);
        void onReady();
        void onBytes(String bytes);
        void onWritten();
        void onLost(String reason);
    }

    final Handler main = new Handler(Looper.getMainLooper());
    final Listener listener;
    volatile boolean closed;

    Link(Listener listener) { this.listener = listener; }

    abstract void open(BluetoothDevice device);
    abstract void write(byte[] bytes);
    abstract void release();

    final void send(String command) {
        if (closed) return;
        try {
            write((command + "\r").getBytes(StandardCharsets.US_ASCII));
        } catch (RuntimeException e) {
            fail("发送失败，请重新连接");
        }
    }

    final void post(Runnable event) {
        main.post(() -> { if (!closed) event.run(); });
    }

    final void fail(String reason) {
        if (closed) return;
        close();
        listener.onLost(reason);
    }

    final void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        release();
    }
}
