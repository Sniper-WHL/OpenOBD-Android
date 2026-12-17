package dev.openobd.android;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Classic Bluetooth serial port (SPP). Only devices already paired in Android are offered. */
@SuppressLint("MissingPermission")
final class SerialLink extends Link {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private BluetoothSocket socket;

    SerialLink(Listener listener) { super(listener); }

    @Override void open(BluetoothDevice device) {
        try {
            socket = device.createRfcommSocketToServiceRecord(SPP);
        } catch (IOException | RuntimeException e) {
            fail("无法打开经典蓝牙串口，请检查系统配对");
            return;
        }
        io.execute(() -> {
            try {
                socket.connect();
                InputStream stream = socket.getInputStream();
                post(listener::onReady);
                byte[] bytes = new byte[512];
                int size;
                while (!closed && (size = stream.read(bytes)) >= 0) {
                    String packet = new String(bytes, 0, size, StandardCharsets.US_ASCII);
                    post(() -> listener.onBytes(packet));
                }
                post(() -> fail("经典蓝牙已断开"));
            } catch (IOException | RuntimeException e) {
                post(() -> fail("串口连接中断，请检查配对并关闭其他诊断应用"));
            }
        });
    }

    @Override void write(byte[] bytes) {
        io.execute(() -> {
            try {
                OutputStream out = socket.getOutputStream();
                out.write(bytes);
                out.flush();
                post(listener::onWritten);
            } catch (IOException | RuntimeException ex) {
                post(() -> fail("经典蓝牙写入失败，请重新连接"));
            }
        });
    }

    @Override void release() {
        if (socket != null) {
            try { socket.close(); } catch (IOException | RuntimeException ignored) {}
        }
        io.shutdownNow();
    }
}
