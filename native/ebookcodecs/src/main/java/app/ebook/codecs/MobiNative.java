// SPDX-License-Identifier: GPL-3.0-or-later
package app.ebook.codecs;

/** JNI bridge to libmobi built with encryption support left out. */
public final class MobiNative {
    static {
        System.loadLibrary("ebookcodecs");
    }

    private MobiNative() {}

    public static native String nativeText(String path);
}
