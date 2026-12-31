package com.juanm.easydashcam.core.net;

import java.nio.ByteBuffer;

/** A single RGBA preview from the beginning of a camera transport stream. */
public final class TsPoster {
    static { System.loadLibrary("posters"); }
    private TsPoster() {}
    public static final int WIDTH = 320;
    public static final int HEIGHT = 180;
    public static native boolean extract(byte[] bytes, ByteBuffer out);
}
