package com.pocketmonitor.app.video;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Shows the live video through the graphics chip so a colour lookup table can be applied to what is seen.
 * The video decoder draws into {@link #videoSurface()}; nothing here touches the camera or its recording.
 */
public final class LutSurfaceView extends GLSurfaceView implements GLSurfaceView.Renderer {
    public interface Listener {
        /** The decoder may draw into {@link #videoSurface()} (true), or must stop using it (false). */
        void onVideoSurface(boolean available);
    }

    private static final String TAG = "PocketLut";

    private static final String VERTEX = "#version 300 es\n"
            + "in vec2 aPos;\n"
            + "uniform mat4 uMat;\n"
            + "out vec2 vUv;\n"
            + "void main() {\n"
            + "  vUv = (uMat * vec4(aPos * 0.5 + 0.5, 0.0, 1.0)).xy;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT = "#version 300 es\n"
            + "#extension GL_OES_EGL_image_external_essl3 : require\n"
            + "precision highp float;\n"
            + "precision highp sampler3D;\n"
            + "uniform samplerExternalOES uVideo;\n"
            + "uniform sampler3D uLut;\n"
            + "uniform float uSize;\n"
            + "uniform float uOn;\n"
            + "uniform float uMode;\n"
            + "uniform float uFrac;\n"
            + "uniform float uWidth;\n"
            + "uniform float uZebra;\n"
            + "uniform float uPeak;\n"
            + "uniform float uFalse;\n"
            + "uniform vec2 uTexel;\n"
            + "float luma(vec3 v) { return dot(v, vec3(0.2126, 0.7152, 0.0722)); }\n"
            + "in vec2 vUv;\n"
            + "out vec4 color;\n"
            + "void main() {\n"
            + "  vec3 c = texture(uVideo, vUv).rgb;\n"
            + "  if (uOn > 0.5) {\n"
            + "    c = texture(uLut, clamp(c, 0.0, 1.0) * ((uSize - 1.0) / uSize) + 0.5 / uSize).rgb;\n"
            + "  }\n"
            + "  if (uMode > 0.5) {\n"
            + "    vec3 o = texture(uVideo, vUv).rgb;\n"
            + "    float x = gl_FragCoord.x / uWidth;\n"
            + "    if (uMode < 1.5) { if (x < uFrac) c = o; }\n"
            + "    else if (uMode < 2.5) { if (x > uFrac) c = o; }\n"
            + "    else { c = mix(c, o, uFrac); }\n"
            + "  }\n"
            // Monitoring aids read the camera's own picture, so a look never changes what they report.
            + "  if (uZebra > 0.0 || uPeak > 0.5 || uFalse > 0.5) {\n"
            + "    float y = luma(texture(uVideo, vUv).rgb);\n"
            + "    if (uFalse > 0.5) {\n"
            + "      c = vec3(y);\n"
            + "      if (y < 0.03) c = vec3(0.45, 0.0, 0.65);\n"
            + "      else if (y < 0.10) c = vec3(0.0, 0.25, 0.95);\n"
            + "      else if (y > 0.40 && y < 0.48) c = vec3(0.1, 0.75, 0.2);\n"
            + "      else if (y > 0.54 && y < 0.62) c = vec3(1.0, 0.5, 0.65);\n"
            + "      else if (y > 0.97) c = vec3(1.0, 0.05, 0.05);\n"
            + "      else if (y > 0.90) c = vec3(1.0, 0.9, 0.1);\n"
            + "    }\n"
            + "    if (uZebra > 0.0 && y > uZebra && mod(gl_FragCoord.x + gl_FragCoord.y, 16.0) < 7.0) c = vec3(0.0);\n"
            + "    if (uPeak > 0.5) {\n"
            + "      float e = abs(4.0 * y - luma(texture(uVideo, vUv + vec2(uTexel.x, 0.0)).rgb)\n"
            + "          - luma(texture(uVideo, vUv - vec2(uTexel.x, 0.0)).rgb)\n"
            + "          - luma(texture(uVideo, vUv + vec2(0.0, uTexel.y)).rgb)\n"
            + "          - luma(texture(uVideo, vUv - vec2(0.0, uTexel.y)).rgb));\n"
            + "      if (e > 0.22) c = vec3(1.0, 0.1, 0.1);\n"
            + "    }\n"
            + "  }\n"
            + "  color = vec4(c, 1.0);\n"
            + "}\n";

    private static final float[] QUAD = {-1, -1, 1, -1, -1, 1, 1, 1};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final float[] matrix = new float[16];
    private final FloatBuffer quad = ByteBuffer.allocateDirect(QUAD.length * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private Listener listener;
    private volatile Surface videoSurface;
    private SurfaceTexture texture;
    private int videoTexture;
    private int lutTexture;
    private int program;
    private int aPos;
    private int uMat;
    private int uVideo;
    private int uLut;
    private int uSize;
    private int uOn;
    private int uMode;
    private int uFrac;
    private int uWidth;
    private int uZebra;
    private int uPeak;
    private int uFalse;
    private int uTexel;
    private volatile float zebra;
    private volatile boolean peaking;
    private volatile boolean falseColour;
    private volatile java.util.function.Consumer<int[]> histogram;
    private int drawn;
    private volatile int compareMode;
    private volatile float compareFraction = 0.5f;
    private volatile boolean frameReady;

    // Written on any thread, read on the graphics thread.
    private final Object lock = new Object();
    private CubeLut pending;
    private boolean pendingChanged;
    private volatile boolean bypass;
    private int uploadedSize;
    private int surfaceWidth;
    private int surfaceHeight;
    private volatile int readX = -1;
    private volatile int readY = -1;
    private volatile java.util.function.Consumer<float[]> readDone;
    private boolean haveLut;

    public LutSurfaceView(Context context, AttributeSet attrs) {
        super(context, attrs);
        quad.put(QUAD).position(0);
        setEGLContextClientVersion(3);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** The surface the decoder draws into, or null until the graphics side is ready. */
    public Surface videoSurface() {
        return videoSurface;
    }

    /** Applies this table to the picture, or shows the original when null. */
    public void setLut(CubeLut lut) {
        synchronized (lock) {
            pending = lut;
            pendingChanged = true;
        }
        requestRender();
    }

    /** Before/after: 0 off, 1 original on the left of the divider, 2 original on the right, 3 overlay. */
    public void setCompare(int mode, float fraction) {
        compareMode = mode;
        compareFraction = fraction;
        requestRender();
    }

    /** Zebra stripes above this brightness (0 = off), red focus edges, and exposure false colour. */
    public void setAssists(float zebraAbove, boolean focusPeaking, boolean falseColor) {
        zebra = zebraAbove;
        peaking = focusPeaking;
        falseColour = falseColor;
        requestRender();
    }

    /** Receives 64 brightness bins of the camera's picture a few times a second, or null to stop. */
    public void setHistogram(java.util.function.Consumer<int[]> done) {
        histogram = done;
        requestRender();
    }

    /** True shows the original picture for a moment without dropping the chosen look. */
    public void setBypass(boolean on) {
        bypass = on;
        requestRender();
    }

    @Override public void onPause() {
        Surface gone = videoSurface;
        videoSurface = null;
        if (gone != null && listener != null) {
            listener.onVideoSurface(false);
        }
        super.onPause();
    }

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        release();
        program = link(VERTEX, FRAGMENT);
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        uMat = GLES20.glGetUniformLocation(program, "uMat");
        uVideo = GLES20.glGetUniformLocation(program, "uVideo");
        uLut = GLES20.glGetUniformLocation(program, "uLut");
        uSize = GLES20.glGetUniformLocation(program, "uSize");
        uOn = GLES20.glGetUniformLocation(program, "uOn");
        uMode = GLES20.glGetUniformLocation(program, "uMode");
        uFrac = GLES20.glGetUniformLocation(program, "uFrac");
        uWidth = GLES20.glGetUniformLocation(program, "uWidth");
        uZebra = GLES20.glGetUniformLocation(program, "uZebra");
        uPeak = GLES20.glGetUniformLocation(program, "uPeak");
        uFalse = GLES20.glGetUniformLocation(program, "uFalse");
        uTexel = GLES20.glGetUniformLocation(program, "uTexel");
        int[] names = new int[2];
        GLES20.glGenTextures(2, names, 0);
        videoTexture = names[0];
        lutTexture = names[1];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        uploadedSize = 0;
        haveLut = false;
        synchronized (lock) {
            pendingChanged = true; // upload again into the new context
        }
        texture = new SurfaceTexture(videoTexture);
        frameReady = false;
        texture.setOnFrameAvailableListener(t -> {
            frameReady = true;
            requestRender();
        });
        Surface surface = new Surface(texture);
        videoSurface = surface;
        main.post(() -> {
            if (videoSurface == surface && listener != null) {
                listener.onVideoSurface(true);
            }
        });
    }

    /**
     * Reads the colour shown at a spot (view pixels, averaged over a small patch) after the next frame is drawn.
     * The answer is red, green, blue in 0..1 and comes back on the main thread.
     */
    public void readColor(int x, int y, java.util.function.Consumer<float[]> done) {
        readDone = done;
        readX = x;
        readY = y;
        requestRender();
    }

    @Override public void onSurfaceChanged(GL10 unused, int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
        GLES20.glViewport(0, 0, width, height);
    }

    @Override public void onDrawFrame(GL10 unused) {
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (texture == null) {
            return;
        }
        if (frameReady) {
            frameReady = false;
            try {
                texture.updateTexImage();
            } catch (RuntimeException e) {
                Log.w(TAG, "updateTexImage failed", e);
                return;
            }
            texture.getTransformMatrix(matrix);
        } else if (matrix[0] == 0 && matrix[5] == 0) {
            return; // nothing decoded yet
        }
        uploadLut();
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture);
        GLES20.glUniform1i(uVideo, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture);
        GLES20.glUniform1i(uLut, 1);
        boolean on = haveLut && !bypass;
        GLES20.glUniform1f(uOn, on ? 1f : 0f);
        GLES20.glUniform1f(uMode, compareMode);
        GLES20.glUniform1f(uFrac, compareFraction);
        GLES20.glUniform1f(uWidth, Math.max(1, surfaceWidth));
        GLES20.glUniform1f(uSize, Math.max(uploadedSize, 2));
        GLES20.glUniformMatrix4fv(uMat, 1, false, matrix, 0);
        GLES20.glUniform2f(uTexel, 1f / 1280, 1f / 720);
        quad.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
        java.util.function.Consumer<int[]> bins = histogram;
        if (bins != null && drawn++ % 6 == 0) {
            measure(bins, on);
        }
        GLES20.glUniform1f(uZebra, zebra);
        GLES20.glUniform1f(uPeak, peaking ? 1f : 0f);
        GLES20.glUniform1f(uFalse, falseColour ? 1f : 0f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPos);
        java.util.function.Consumer<float[]> done = readDone;
        if (done != null && readX >= 0) {
            readDone = null;
            int half = 3;
            int x0 = Math.max(0, Math.min(surfaceWidth - 2 * half - 1, readX - half));
            int y0 = Math.max(0, Math.min(surfaceHeight - 2 * half - 1, surfaceHeight - 1 - readY - half));
            int n = 2 * half + 1;
            ByteBuffer px = ByteBuffer.allocateDirect(n * n * 4);
            GLES20.glReadPixels(x0, y0, n, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px);
            float[] sum = new float[3];
            for (int i = 0; i < n * n; i++) {
                for (int k = 0; k < 3; k++) {
                    sum[k] += (px.get(i * 4 + k) & 0xFF) / 255f;
                }
            }
            for (int k = 0; k < 3; k++) {
                sum[k] /= n * n;
            }
            main.post(() -> done.accept(sum));
        }
    }

    /** Draws the untouched picture small in a corner, counts its brightness, then lets the real draw cover it. */
    private void measure(java.util.function.Consumer<int[]> done, boolean lutOn) {
        int w = Math.min(160, surfaceWidth);
        int h = Math.min(90, surfaceHeight);
        if (w <= 0 || h <= 0) {
            return;
        }
        GLES20.glViewport(0, 0, w, h);
        GLES20.glUniform1f(uOn, 0f);
        GLES20.glUniform1f(uMode, 0f);
        GLES20.glUniform1f(uZebra, 0f);
        GLES20.glUniform1f(uPeak, 0f);
        GLES20.glUniform1f(uFalse, 0f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
        int[] bins = new int[64];
        for (int i = 0; i < w * h; i++) {
            int y = (54 * (pixels.get(i * 4) & 0xFF) + 183 * (pixels.get(i * 4 + 1) & 0xFF)
                    + 19 * (pixels.get(i * 4 + 2) & 0xFF)) >> 8;
            bins[Math.min(63, y >> 2)]++;
        }
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
        GLES20.glUniform1f(uOn, lutOn ? 1f : 0f);
        GLES20.glUniform1f(uMode, compareMode);
        main.post(() -> done.accept(bins));
    }

    private void uploadLut() {
        CubeLut lut;
        synchronized (lock) {
            if (!pendingChanged) {
                return;
            }
            pendingChanged = false;
            lut = pending;
        }
        if (lut == null) {
            haveLut = false;
            return;
        }
        ByteBuffer bytes = ByteBuffer.allocateDirect(lut.size * lut.size * lut.size * 3);
        bytes.put(lut.toRgb8()).position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8, lut.size, lut.size, lut.size, 0,
                GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, bytes);
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES20.GL_CLAMP_TO_EDGE);
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            Log.w(TAG, "LUT upload failed: 0x" + Integer.toHexString(error));
            haveLut = false;
            return;
        }
        uploadedSize = lut.size;
        haveLut = true;
    }

    private void release() {
        if (texture != null) {
            texture.setOnFrameAvailableListener(null);
            texture.release();
            texture = null;
        }
        Surface old = videoSurface;
        videoSurface = null;
        if (old != null) {
            old.release();
        }
        java.util.Arrays.fill(matrix, 0f);
    }

    private static int link(String vertex, String fragment) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vertex);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fragment);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(p);
            throw new IllegalStateException("shader link failed: " + log);
        }
        return p;
    }

    private static int compile(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            throw new IllegalStateException("shader failed: " + GLES20.glGetShaderInfoLog(s));
        }
        return s;
    }
}
