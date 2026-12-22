package com.pocketmonitor.app.video;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import com.pocketmonitor.app.protocol.HevcDepacketizer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Decodes the camera's HEVC live view onto a surface, on its own thread. Single use. */
public final class LiveDecoder {
    public interface Listener {
        void onVideoSize(int width, int height);
    }

    private static final String TAG = "PocketVideo";

    private final Surface surface;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(30);
    private final Thread thread = new Thread(this::run, "video");
    private volatile boolean stopped;
    private volatile boolean needKeyframe = true;

    public LiveDecoder(Surface surface, Listener listener) {
        this.surface = surface;
        this.listener = listener;
        thread.start();
    }

    /** True until a picture that can be decoded on its own has arrived. */
    public boolean needsKeyframe() {
        return needKeyframe;
    }

    /** A picture was lost, so later ones would decode as garbage. */
    public void lost() {
        needKeyframe = true;
    }

    public void offer(byte[] unit) {
        if (needKeyframe) {
            if (!HevcDepacketizer.isKeyframe(unit)) {
                return;
            }
            needKeyframe = false;
        }
        if (!queue.offer(unit)) {
            queue.clear();
            needKeyframe = true;
        }
    }

    /** Blocks until the codec has let go of the surface. */
    public void stop() {
        stopped = true;
        thread.interrupt();
        try {
            thread.join(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        MediaCodec codec = null;
        try {
            MediaFormat format =
                    MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, 1280, 720);
            format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC);
            codec.configure(format, surface, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pending = null;
            long shown = 0;
            while (!stopped) {
                if (pending == null) {
                    pending = queue.poll(5, TimeUnit.MILLISECONDS);
                }
                if (pending != null) {
                    int in = codec.dequeueInputBuffer(5_000);
                    if (in >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(in);
                        if (pending.length <= buffer.capacity()) {
                            buffer.put(pending);
                            codec.queueInputBuffer(in, 0, pending.length,
                                    System.nanoTime() / 1_000, 0);
                        } else {
                            codec.queueInputBuffer(in, 0, 0, 0, 0);
                            needKeyframe = true;
                        }
                        pending = null;
                    }
                }
                int out;
                while ((out = codec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (out >= 0) {
                        codec.releaseOutputBuffer(out, true);
                        if (++shown % 150 == 1) {
                            Log.i(TAG, "pictures shown=" + shown);
                        }
                    } else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        report(codec.getOutputFormat());
                    }
                }
            }
        } catch (InterruptedException expected) {
            // stop()
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "decoder failed", e);
        } finally {
            if (codec != null) {
                codec.release();
            }
        }
    }

    private void report(MediaFormat format) {
        boolean cropped = format.containsKey("crop-right");
        int width = cropped ? format.getInteger("crop-right") - format.getInteger("crop-left") + 1
                : format.getInteger(MediaFormat.KEY_WIDTH);
        int height = cropped ? format.getInteger("crop-bottom") - format.getInteger("crop-top") + 1
                : format.getInteger(MediaFormat.KEY_HEIGHT);
        Log.i(TAG, "video " + width + "x" + height);
        handler.post(() -> {
            if (!stopped) {
                listener.onVideoSize(width, height);
            }
        });
    }
}
