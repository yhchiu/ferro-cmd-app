package dev.ferro.player;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * `call` with "seek" and a number of milliseconds, "pause", "play", "close" or "state". The answer is
 * the state afterwards, or null if nothing is open. With "file" it takes "data" as the PickedFile.
 */
public final class PlayerControl extends ContentProvider {
    @Override public Bundle call(String method, String value, Bundle extras) {
        if (method.equals("file")) {
            PickedFile.data = extras.getByteArray("data");
            return null;
        }
        FutureTask<Bundle> task = new FutureTask<>(() -> {
            PlayerActivity player = PlayerActivity.current;
            if (player == null) return null;
            player.operate(method, value == null ? 0 : Integer.parseInt(value));
            return player.state();
        });
        new Handler(Looper.getMainLooper()).post(task);
        try {
            return task.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] values, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String where, String[] values) { return 0; }
    @Override public int update(Uri uri, ContentValues columns, String where, String[] values) { return 0; }
}
