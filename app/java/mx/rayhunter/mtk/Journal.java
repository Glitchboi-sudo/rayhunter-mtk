// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The app's own log, shown under Ajustes. Never contains message contents. */
final class Journal {
    private static final int MAX = 128 * 1024;

    private static File file(Context c) { return new File(c.getFilesDir(), "journal.txt"); }

    static synchronized void add(Context c, String s) {
        File f = file(c);
        if (f.length() > MAX) f.renameTo(new File(c.getFilesDir(), "journal.old.txt"));
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + s + "\n";
        try (FileOutputStream o = new FileOutputStream(f, true)) { o.write(line.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException ignored) { }
    }

    static synchronized String read(Context c) {
        try { return new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8); }
        catch (IOException e) { return ""; }
    }

    private Journal() { }
}
