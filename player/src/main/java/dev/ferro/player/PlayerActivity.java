package dev.ferro.player;

import android.app.Activity;
import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

/**
 * Plays a video with what the system offers, as many players do. The pictures go into memory instead
 * of onto the screen, so that they can be counted on devices without a graphics chip as well.
 */
public final class PlayerActivity extends Activity {
    /** Only used in the main thread. */
    static PlayerActivity current;

    private MediaPlayer player;
    private ImageReader pictures;
    private boolean prepared;
    private int frames;
    private int seeks;
    private String error;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (current != null) current.release();
        current = this;
        setContentView(new TextView(this));
        pictures = ImageReader.newInstance(640, 360, ImageFormat.YUV_420_888, 4);
        pictures.setOnImageAvailableListener(reader -> {
            try (Image image = reader.acquireLatestImage()) {
                if (image != null) frames++;
            }
        }, new Handler(Looper.getMainLooper()));
        player = new MediaPlayer();
        player.setOnErrorListener((p, what, extra) -> {
            error = "error " + what + " " + extra;
            return true;
        });
        player.setOnPreparedListener(p -> {
            prepared = true;
            p.start();
        });
        player.setOnSeekCompleteListener(p -> seeks++);
        try {
            player.setSurface(pictures.getSurface());
            player.setDataSource(this, getIntent().getData());
            player.prepareAsync();
        } catch (Exception e) {
            error = e.toString();
        }
    }

    Bundle state() {
        Bundle state = new Bundle();
        state.putString("error", error);
        state.putInt("frames", frames);
        state.putInt("seeks", seeks);
        state.putBoolean("prepared", prepared);
        if (prepared && player != null && error == null) {
            state.putInt("duration", player.getDuration());
            state.putInt("position", player.getCurrentPosition());
            state.putBoolean("playing", player.isPlaying());
        }
        return state;
    }

    void operate(String method, int value) {
        switch (method) {
            case "seek": player.seekTo(value, MediaPlayer.SEEK_CLOSEST); break;
            case "pause": player.pause(); break;
            case "play": player.start(); break;
            case "close": release(); finish(); break;
            default: break;
        }
    }

    private void release() {
        if (player != null) player.release();
        player = null;
        if (pictures != null) pictures.close();
        pictures = null;
        if (current == this) current = null;
    }

    @Override protected void onDestroy() {
        release();
        super.onDestroy();
    }
}
