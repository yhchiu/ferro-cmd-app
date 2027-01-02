package dev.ferro.player;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;

/** The file that PickActivity chooses. Only the app that asked for one may read it. */
public final class PickedFile extends ContentProvider {
    static final Uri ADDRESS = Uri.parse("content://dev.ferro.player.picked/file");
    static volatile byte[] data;

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        byte[] content = data;
        if (!uri.equals(ADDRESS) || !mode.equals("r") || content == null) throw new FileNotFoundException();
        return openPipeHelper(uri, getType(uri), null, content, (output, at, type, options, bytes) -> {
            try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                stream.write(bytes);
            } catch (IOException ignored) {
                // The reader has enough.
            }
        });
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] values, String order) { return null; }
    @Override public String getType(Uri uri) { return "application/octet-stream"; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String where, String[] values) { return 0; }
    @Override public int update(Uri uri, ContentValues columns, String where, String[] values) { return 0; }
}
