// SPDX-License-Identifier: GPL-3.0-or-later
package app.ebook.codecs;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Renders DjVuLibre pages to PNG files. No DRM path exists in this library. */
public final class DjvuNative {
    static {
        System.loadLibrary("ebookcodecs");
    }

    private DjvuNative() {}

    public static native int nativePageCount(String path);

    public static native byte[] nativeRender(String path, int pageIndex, int[] sizeOut) throws IOException;

    /** Hidden text for one page, as a DjVu s-expression, or an empty string when the page has none. */
    public static native String nativePageText(String path, int pageIndex) throws IOException;

    public static List<File> render(File source, File directory) throws IOException {
        int pages = nativePageCount(source.getAbsolutePath());
        if (pages <= 0) {
            throw new IOException("That DjVu file has no pages.");
        }
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create DjVu pages.");
        }
        List<File> written = new ArrayList<>();
        for (int index = 0; index < pages; index++) {
            int[] size = new int[2];
            byte[] rgb = nativeRender(source.getAbsolutePath(), index, size);
            if (rgb == null || size[0] <= 0 || size[1] <= 0) {
                throw new IOException("Could not render DjVu page " + (index + 1) + ".");
            }
            Bitmap bitmap = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
            int[] pixels = new int[size[0] * size[1]];
            int cursor = 0;
            for (int pixel = 0; pixel < pixels.length; pixel++) {
                int red = rgb[cursor++] & 0xff;
                int green = rgb[cursor++] & 0xff;
                int blue = rgb[cursor++] & 0xff;
                pixels[pixel] = Color.rgb(red, green, blue);
            }
            bitmap.setPixels(pixels, 0, size[0], 0, 0, size[0], size[1]);
            File out = new File(directory, String.format("page-%04d.png", index + 1));
            try (FileOutputStream stream = new FileOutputStream(out)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 90, stream)) {
                    throw new IOException("Could not save DjVu page " + (index + 1) + ".");
                }
            } finally {
                bitmap.recycle();
            }
            written.add(out);
        }
        return written;
    }
}
