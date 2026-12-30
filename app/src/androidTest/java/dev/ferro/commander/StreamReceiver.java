package dev.ferro.commander;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Debug;
import android.os.Messenger;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.ResultReceiver;
import android.system.Os;
import android.system.ErrnoException;
import android.system.OsConstants;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Standalone receiver in the test APK, using only platform APIs in its own process. */
public final class StreamReceiver extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri uri = getIntent().getData();
        ResultReceiver reply = getIntent().getParcelableExtra("reply");
        if (reply == null || uri == null || !"content".equals(uri.getScheme())
                || !"dev.ferro.commander.files".equals(uri.getAuthority())) {
            finish();
            return;
        }
        new Thread(() -> {
            Bundle metrics = new Bundle();
            metrics.putInt("uid", Process.myUid());
            int status = 0;
            try (ParcelFileDescriptor file = getContentResolver().openFileDescriptor(uri, "r")) {
                long size = file.getStatSize();
                byte[] bytes = new byte[11];
                if (size == (5L << 30)
                        && Os.pread(file.getFileDescriptor(), bytes, 0, bytes.length, size - bytes.length) == 11
                        && new String(bytes, StandardCharsets.US_ASCII).equals("END-OF-LOG\n")
                        && Os.pread(file.getFileDescriptor(), bytes, 0, 1, 5) == 1 && bytes[0] == 0) {
                    CountDownLatch changed = new CountDownLatch(1);
                    Bundle ready = new Bundle();
                    ready.putParcelable("resume", new Messenger(new Handler(Looper.getMainLooper(), message -> {
                        changed.countDown();
                        return true;
                    })));
                    reply.send(2, ready);
                    if (changed.await(15, TimeUnit.SECONDS)) {
                        try {
                            Os.pread(file.getFileDescriptor(), bytes, 0, 1, size / 2);
                        } catch (ErrnoException expected) {
                            if (expected.errno == OsConstants.EIO) status = 1;
                        }
                    }
                }
            } catch (Exception ignored) {
                status = -1;
            }
            metrics.putLong("pss", Debug.getPss());
            reply.send(status, metrics);
            runOnUiThread(this::finish);
        }).start();
    }
}
