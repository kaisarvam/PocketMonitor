package com.pocketmonitor.app;

import android.content.Context;
import android.media.MediaPlayer;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.MediaController;

import com.pocketmonitor.app.video.CubeLut;
import com.pocketmonitor.app.video.LutSurfaceView;

import java.io.File;
import java.io.IOException;

/** Plays a downloaded clip through the graphics chip so a LUT can be applied to what is seen. */
public final class LutPlayer extends FrameLayout implements MediaController.MediaPlayerControl {
    private static final String TAG = "PocketLut";

    private final LutSurfaceView surface;
    private final MediaController controller;
    private MediaPlayer player;
    private File file;
    private boolean surfaceReady;
    private boolean prepared;
    private boolean startWhenReady;
    private int videoWidth;
    private int videoHeight;
    private int resumeAt;
    private float lastX;
    private float lastY;
    private CubeLut pickBase;
    private java.util.function.Consumer<float[]> pickArmed;

    public LutPlayer(Context context, AttributeSet attrs) {
        super(context, attrs);
        surface = new LutSurfaceView(context, null);
        addView(surface, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        controller = new MediaController(context);
        controller.setMediaPlayer(this);
        controller.setAnchorView(this);
        surface.setListener(available -> {
            surfaceReady = available;
            if (available) {
                open();
            } else {
                close(true);
            }
        });
        setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                lastX = event.getX();
                lastY = event.getY();
            }
            return false;
        });
        setOnClickListener(v -> {
            if (pickBase != null || pickArmed != null) {
                java.util.function.Consumer<float[]> done = pickArmed;
                CubeLut base = pickBase;
                pickArmed = null;
                pickBase = null;
                // Show the picture without the grade for a moment, so the colour read is the one the grade acts on.
                surface.setLut(base);
                surface.readColor(Math.round(lastX - surface.getLeft()), Math.round(lastY - surface.getTop()), done);
                return;
            }
            if (controller.isShowing()) {
                controller.hide();
            } else {
                controller.show(3000);
            }
        });
    }

    /** Plays this clip from the start once the picture surface is ready. */
    public void play(File clip) {
        close(false);
        file = clip;
        resumeAt = 0;
        startWhenReady = true;
        if (surfaceReady) {
            open();
        }
    }

    public void stopPlayback() {
        controller.hide();
        close(false);
        file = null;
    }

    public void setLut(CubeLut lut) {
        surface.setLut(lut);
    }

    /**
     * The next tap on the picture reads the colour under the finger. {@code base} is the picture without any grade
     * (null for the original), {@code done} receives red, green, blue in 0..1.
     */
    public void armPick(CubeLut base, java.util.function.Consumer<float[]> done) {
        pickBase = base;
        pickArmed = done;
        if (base == null) {
            pickBase = CubeLut.identity(2);
        }
    }

    public void cancelPick() {
        pickBase = null;
        pickArmed = null;
    }

    public void setCompare(int mode, float fraction) {
        surface.setCompare(mode, fraction);
    }

    public void setBypass(boolean original) {
        surface.setBypass(original);
    }

    @Override public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (visibility != VISIBLE) {
            controller.hide();
        }
    }

    private void open() {
        Surface target = surface.videoSurface();
        if (file == null || target == null || player != null) {
            return;
        }
        MediaPlayer next = new MediaPlayer();
        player = next;
        prepared = false;
        try {
            next.setDataSource(file.getAbsolutePath());
            next.setSurface(target);
            next.setOnVideoSizeChangedListener((p, w, h) -> {
                videoWidth = w;
                videoHeight = h;
                fit();
            });
            next.setOnPreparedListener(p -> {
                if (player != p) {
                    return;
                }
                prepared = true;
                videoWidth = p.getVideoWidth();
                videoHeight = p.getVideoHeight();
                fit();
                if (resumeAt > 0) {
                    p.seekTo(resumeAt);
                }
                if (startWhenReady) {
                    p.start();
                }
                controller.show(2500);
            });
            next.setOnErrorListener((p, what, extra) -> {
                Log.w(TAG, "gallery playback error " + what + "/" + extra);
                return true;
            });
            next.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "gallery playback could not start", e);
            close(false);
        }
    }

    /** Releases the decoder. With {@code remember} the spot is kept so playback can carry on after a pause. */
    private void close(boolean remember) {
        MediaPlayer old = player;
        player = null;
        if (old != null) {
            if (remember && prepared) {
                try {
                    resumeAt = old.getCurrentPosition();
                    startWhenReady = old.isPlaying();
                } catch (IllegalStateException ignored) {
                    resumeAt = 0;
                }
            }
            old.release();
        }
        prepared = false;
    }

    /** Sizes the picture to fit this view without stretching it. */
    private void fit() {
        int w = getWidth();
        int h = getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) {
            return;
        }
        float scale = Math.min(w / (float) videoWidth, h / (float) videoHeight);
        LayoutParams lp = (LayoutParams) surface.getLayoutParams();
        int fitW = Math.round(videoWidth * scale);
        int fitH = Math.round(videoHeight * scale);
        if (lp.width != fitW || lp.height != fitH) {
            lp.width = fitW;
            lp.height = fitH;
            lp.gravity = Gravity.CENTER;
            surface.setLayoutParams(lp);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fit();
    }

    // MediaController needs these.
    @Override public void start() {
        if (player != null && prepared) {
            player.start();
        }
    }

    @Override public void pause() {
        if (player != null && prepared) {
            player.pause();
        }
    }

    @Override public int getDuration() {
        return player != null && prepared ? player.getDuration() : 0;
    }

    @Override public int getCurrentPosition() {
        return player != null && prepared ? player.getCurrentPosition() : 0;
    }

    @Override public void seekTo(int pos) {
        if (player != null && prepared) {
            player.seekTo(pos);
        }
    }

    @Override public boolean isPlaying() {
        return player != null && prepared && player.isPlaying();
    }

    @Override public int getBufferPercentage() {
        return 100;
    }

    @Override public boolean canPause() {
        return true;
    }

    @Override public boolean canSeekBackward() {
        return true;
    }

    @Override public boolean canSeekForward() {
        return true;
    }

    @Override public int getAudioSessionId() {
        return player != null ? player.getAudioSessionId() : 0;
    }
}
