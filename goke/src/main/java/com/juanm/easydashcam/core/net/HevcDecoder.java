package com.juanm.easydashcam.core.net;

import java.io.Closeable;
import java.nio.ByteBuffer;

/** A single-threaded, software-only HEVC decoder for a camera access unit in Annex B format. */
public final class HevcDecoder implements Closeable {
    static { System.loadLibrary("goke"); }
    public static final int WIDTH = 1024;
    public static final int HEIGHT = 576;
    public final ByteBuffer pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);
    private long handle = open();

    public HevcDecoder() {
        if (handle == 0) throw new IllegalStateException("HEVC");
    }

    public synchronized int decode(byte[] unit) {
        pixels.rewind();
        return push(handle, unit, pixels);
    }

    @Override public synchronized void close() {
        destroy(handle);
        handle = 0;
    }
    private static native long open();
    private static native int push(long handle, byte[] unit, ByteBuffer out);
    private static native void destroy(long handle);
}
