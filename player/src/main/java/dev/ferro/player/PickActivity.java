package dev.ferro.player;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Chooses the PickedFile. It stands in for the picker of Android, which the small system images for
 * tests do not have.
 */
public final class PickActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_OK, new Intent().setData(PickedFile.ADDRESS).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        finish();
    }
}
