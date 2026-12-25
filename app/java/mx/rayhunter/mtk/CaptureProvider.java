// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Read-only access to one file of a recording at a time, granted when the user shares it. */
public final class CaptureProvider extends ContentProvider {
    static Uri uri(File f) { return Uri.parse("content://mx.rayhunter.mtk.captures/" + f.getName()); }

    static String mime(String name) {
        if (name.endsWith(".zip")) return "application/zip";
        if (name.endsWith(".pcap")) return "application/vnd.tcpdump.pcap";
        if (name.endsWith(".json")) return "application/json";
        return "application/x-ndjson";
    }

    private File file(Uri u) throws FileNotFoundException {
        String n = u.getLastPathSegment();
        if (n == null) throw new FileNotFoundException();
        File dir = getContext().getCacheDir();
        if (n.endsWith(".pcap") || n.endsWith(".ndjson") || n.equals(Marks.CANONICAL)
                || n.matches("marks-export(-latest|-[0-9_-]+)?\\.json")) dir = Store.dir(getContext());
        else if (!n.matches("[0-9_-]+\\.(pcap|ndjson|zip)")) throw new FileNotFoundException();
        return new File(dir, n);
    }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try { File f = file(u); c.addRow(new Object[]{f.getName(), f.length()}); } catch (FileNotFoundException ignored) { }
        return c;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return mime(String.valueOf(u.getLastPathSegment())); }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
