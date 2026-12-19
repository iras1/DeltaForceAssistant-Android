package local.delta.collector;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Owns the game surface independently of the activity's visible preview. */
final class GameFrames implements AutoCloseable {
    private static final String TAG = "GameFrames";
    private static final long SNAPSHOT_MAX_AGE_MS = 10_000;
    private static final String VERTEX_SHADER =
            "attribute vec2 position;\n"
            + "uniform mat4 sourceTransform;\n"
            + "uniform float flipped;\n"
            + "varying SAMPLE_PRECISION vec2 sampleAt;\n"
            + "void main() {\n"
            + "  vec2 uv = position * 0.5 + 0.5;\n"
            + "  uv.y = mix(uv.y, 1.0 - uv.y, flipped);\n"
            + "  sampleAt = (sourceTransform * vec4(uv, 0.0, 1.0)).xy;\n"
            + "  gl_Position = vec4(position, 0.0, 1.0);\n"
            + "}\n";
    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float;\n"
            + "uniform samplerExternalOES source;\n"
            + "varying SAMPLE_PRECISION vec2 sampleAt;\n"
            + "void main() { gl_FragColor = texture2D(source, sampleAt); }\n";

    private final HandlerThread thread = new HandlerThread("DeltaGameFrames");
    private final Handler handler;
    private final Surface gameSurface;
    private boolean closed;

    // The remaining state is accessed only on the renderer thread.
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface offscreen = EGL14.EGL_NO_SURFACE;
    private EGLSurface preview = EGL14.EGL_NO_SURFACE;
    private EGLSurface active = EGL14.EGL_NO_SURFACE;
    private EGLConfig config;
    private SurfaceTexture source;
    private SurfaceTexture previewTarget;
    private int texture;
    private int program;
    private int positionLocation;
    private int transformLocation;
    private int flippedLocation;
    private final float[] transform = new float[16];
    private final int[] size = new int[1];
    private final FloatBuffer vertices = ByteBuffer.allocateDirect(8 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private ByteBuffer pixels;
    private Bitmap latest;
    private volatile long frame,swaps;
    private long lastStats,lastError;
    private volatile int previewWidth,previewHeight;
    private long readFrame;
    private volatile long received;

    String diagnosticState(){
        long time=received;
        return "frames="+frame+" ageMs="+(time==0?-1:SystemClock.elapsedRealtime()-time)
                +" swaps="+swaps+" preview="+previewWidth+"x"+previewHeight;
    }

    // Only brightness statistics leave this thread.
    private void sample(){
        lastStats=received;
        Bitmap image=readCurrent();
        if(image==null){Diagnostics.event("frame.read.failed");return;}
        int sum=0,max=0,dark=0,count=0;
        for(int y=20;y<image.getHeight();y+=40)for(int x=20;x<image.getWidth();x+=40){
            int c=image.getPixel(x,y);
            int luma=(77*((c>>16)&255)+150*((c>>8)&255)+29*(c&255))>>8;
            sum+=luma;max=Math.max(max,luma);if(luma<12)dark++;count++;
        }
        if(count>0)Diagnostics.event("frame.sample "+diagnosticState()+" lumaMean="+sum/count
                +" max="+max+" darkPercent="+dark*100/count);
    }

    GameFrames() {
        vertices.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).rewind();
        thread.start();
        handler = new Handler(thread.getLooper());
        try {
            gameSurface = call(() -> {
                try {
                    return init();
                } catch (RuntimeException | Error failure) {
                    releaseRenderer();
                    throw failure;
                }
            });
        } catch (RuntimeException | Error failure) {
            thread.quit();
            throw failure;
        }
    }

    Surface surface() {
        return gameSurface;
    }

    void setPreview(SurfaceTexture target) {
        if(Diagnostics.enabled())Diagnostics.event("preview.attach="+(target!=null));
        if (closed) return;
        call(() -> {
            if (target == previewTarget) return null;
            detachPreview();
            if (target == null) return null;
            try {
                preview = EGL14.eglCreateWindowSurface(display, config, target,
                        new int[]{EGL14.EGL_NONE}, 0);
                require(!preview.equals(EGL14.EGL_NO_SURFACE), "Create preview surface");
                makeCurrent(preview);
                // The UI can consume preview buffers at its own pace.
                EGL14.eglSwapInterval(display, 0);
                previewTarget = target;
                if (frame != 0) renderPreview();
            } catch (RuntimeException failure) {
                Log.w(TAG, "Could not attach the game preview", failure);
            if(Diagnostics.enabled() && (lastError==0||SystemClock.elapsedRealtime()-lastError>2000)){
                lastError=SystemClock.elapsedRealtime();Diagnostics.error("Could not attach the game preview",failure);
            }
                detachPreview();
            }
            return null;
        });
    }

    /** Returns a separate bitmap owned by the caller. */
    // Only the newly created display during a picker launch may use a static image.
    // No relaxation of snapshot freshness for gameplay or transactions.
    Bitmap pickerSnapshot(){
        if(closed)return null;
        return call(()->{
            if(frame==0 || SystemClock.elapsedRealtime()-received>10000)return null;
            Bitmap b=readCurrent();
            return b==null?null:b.copy(Bitmap.Config.ARGB_8888,false);
        });
    }
    Bitmap snapshot() {return snapshot(null);}
    Bitmap snapshot(long[] stamp) {
        if (closed) return null;
        return call(() -> copyOnRenderer(stamp));
    }
    private Bitmap copyOnRenderer(long[] stamp){
        if(frame==0 || SystemClock.elapsedRealtime()-received>SNAPSHOT_MAX_AGE_MS)return null;
        Bitmap image=readCurrent();
        if(stamp!=null){stamp[0]=frame;stamp[1]=received;}
        return image==null?null:image.copy(Bitmap.Config.ARGB_8888,false);
    }
    // Queue the read before a disconnect tears down EGL. Never wait for the GPU on the UI thread.
    java.util.concurrent.CompletableFuture<Bitmap> incidentFrame(){
        java.util.concurrent.CompletableFuture<Bitmap> result=new java.util.concurrent.CompletableFuture<>();
        if(closed || !handler.post(()->{
            if(result.isDone())return;
            try{
                Bitmap b=copyOnRenderer(null);
                if(!result.complete(b) && b!=null)b.recycle();
            }catch(RuntimeException unavailable){result.complete(null);}
        }))result.complete(null);
        return result;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            call(() -> {
                gameSurface.release();
                releaseRenderer();
                return null;
            });
        } finally {
            thread.quit();
        }
    }

    private Surface init() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        require(!display.equals(EGL14.EGL_NO_DISPLAY), "Get EGL display");
        int[] version = new int[2];
        require(EGL14.eglInitialize(display, version, 0, version, 1), "Initialize EGL");
        int[] attributes = {
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, size, 0)
                && size[0] > 0, "Choose EGL config");
        config = configs[0];
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        require(!context.equals(EGL14.EGL_NO_CONTEXT), "Create GL context");
        offscreen = EGL14.eglCreatePbufferSurface(display, config,
                new int[]{EGL14.EGL_WIDTH, Main.W, EGL14.EGL_HEIGHT, Main.H, EGL14.EGL_NONE}, 0);
        require(!offscreen.equals(EGL14.EGL_NO_SURFACE), "Create capture surface");
        makeCurrent(offscreen);

        GLES20.glGenTextures(1, size, 0);
        texture = size[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        createProgram();
        source = new SurfaceTexture(texture);
        source.setDefaultBufferSize(Main.W, Main.H);
        source.setOnFrameAvailableListener(this::onFrame, handler);
        if(Diagnostics.enabled())Diagnostics.event("renderer.init gl="+GLES20.glGetString(GLES20.GL_VERSION)
                +" renderer="+GLES20.glGetString(GLES20.GL_RENDERER));
        return new Surface(source);
    }

    private volatile boolean opening,hasPicture;
    private long lastProbe,firstPicture;
    void startProbe(){hasPicture=false;firstPicture=0;opening=true;}
    void stopProbe(){opening=false;}
    boolean hasPicture(){return hasPicture;}
    private void probePicture(){
        if(!opening || received-lastProbe<500)return;
        lastProbe=received;
        Bitmap b=readCurrent();
        if(b==null)return;
        if(!picture(b))firstPicture=0;
        else if(firstPicture==0 || received-firstPicture>2500)firstPicture=received;
        else if(received-firstPicture>=800){hasPicture=true;opening=false;}
    }
    static boolean picture(Bitmap b){
        int visible=0,total=0;
        for(int y=10;y<b.getHeight();y+=20)for(int x=10;x<b.getWidth();x+=20){
            int c=b.getPixel(x,y);
            if(((c>>16)&255)>20 || ((c>>8)&255)>20 || (c&255)>20)visible++;
            total++;
        }
        return VirtualStart.content(visible,total);
    }
    private void onFrame(SurfaceTexture sender) {
        if (source != sender) return;
        try {
            if (active.equals(EGL14.EGL_NO_SURFACE)) makeCurrent(offscreen);
            sender.updateTexImage();
            sender.getTransformMatrix(transform);
            frame++;
            received = SystemClock.elapsedRealtime();
        } catch (RuntimeException failure) {
            Log.w(TAG, "Could not acquire game frame", failure);
            if(Diagnostics.enabled() && (lastError==0||SystemClock.elapsedRealtime()-lastError>2000)){
                lastError=SystemClock.elapsedRealtime();Diagnostics.error("Could not acquire game frame",failure);
            }
            return;
        }
        if(opening)try{probePicture();}catch(RuntimeException unavailable){firstPicture=0;}
        if(Diagnostics.enabled() && (lastStats==0 || received-lastStats>=5000)){
            try{sample();}catch(RuntimeException error){Diagnostics.error("frame.sample",error);}
        }
        if (preview.equals(EGL14.EGL_NO_SURFACE)) return;
        try {
            renderPreview();
        } catch (RuntimeException failure) {
            Log.w(TAG, "Preview surface became unavailable", failure);
            if(Diagnostics.enabled() && (lastError==0||SystemClock.elapsedRealtime()-lastError>2000)){
                lastError=SystemClock.elapsedRealtime();Diagnostics.error("Preview surface became unavailable",failure);
            }
            detachPreview();
        }
    }

    private void renderPreview() {
        makeCurrent(preview);
        require(EGL14.eglQuerySurface(display, preview, EGL14.EGL_WIDTH, size, 0),
                "Get preview width");
        int width = size[0];
        require(EGL14.eglQuerySurface(display, preview, EGL14.EGL_HEIGHT, size, 0),
                "Get preview height");
        if (width < 1 || size[0] < 1) return;
        previewWidth=width;previewHeight=size[0];
        render(width, size[0], false);
        require(EGL14.eglSwapBuffers(display, preview), "Present preview");
        swaps++;
    }

    private Bitmap readCurrent() {
        if (frame == 0 || frame == readFrame) return latest;
        try {
            makeCurrent(offscreen);
            // glReadPixels starts at the bottom while Android bitmaps start at the top.
            render(Main.W, Main.H, true);
            if (pixels == null) {
                pixels = ByteBuffer.allocateDirect(Main.W * Main.H * 4)
                        .order(ByteOrder.nativeOrder());
            }
            pixels.rewind();
            GLES20.glReadPixels(0, 0, Main.W, Main.H,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
            int error = GLES20.glGetError();
            if (error != GLES20.GL_NO_ERROR) {
                throw new IllegalStateException("Read game pixels failed: 0x"
                        + Integer.toHexString(error));
            }
            pixels.rewind();
            if (latest == null) {
                latest = Bitmap.createBitmap(Main.W, Main.H, Bitmap.Config.ARGB_8888);
            }
            latest.copyPixelsFromBuffer(pixels);
            readFrame = frame;
            return latest;
        } catch (RuntimeException failure) {
            Log.w(TAG, "Could not read the game frame", failure);
            if(Diagnostics.enabled() && (lastError==0||SystemClock.elapsedRealtime()-lastError>2000)){
                lastError=SystemClock.elapsedRealtime();Diagnostics.error("Could not read the game frame",failure);
            }
            return null;
        }
    }

    private void render(int width, int height, boolean flip) {
        GLES20.glViewport(0, 0, width, height);
        GLES20.glUseProgram(program);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glUniformMatrix4fv(transformLocation, 1, false, transform, 0);
        GLES20.glUniform1f(flippedLocation, flip ? 1 : 0);
        GLES20.glVertexAttribPointer(positionLocation, 2, GLES20.GL_FLOAT, false, 0, vertices);
        GLES20.glEnableVertexAttribArray(positionLocation);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void createProgram() {
        int[] range = new int[2];
        GLES20.glGetShaderPrecisionFormat(GLES20.GL_FRAGMENT_SHADER, GLES20.GL_HIGH_FLOAT,
                range, 0, size, 0);
        String precision = size[0] > 0 ? "highp" : "mediump";
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER,
                VERTEX_SHADER.replace("SAMPLE_PRECISION", precision));
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER,
                FRAGMENT_SHADER.replace("SAMPLE_PRECISION", precision));
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, size, 0);
        if (size[0] != GLES20.GL_TRUE) {
            throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
        }
        positionLocation = GLES20.glGetAttribLocation(program, "position");
        transformLocation = GLES20.glGetUniformLocation(program, "sourceTransform");
        flippedLocation = GLES20.glGetUniformLocation(program, "flipped");
    }

    private int compileShader(int type, String code) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, code);
        GLES20.glCompileShader(shader);
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, size, 0);
        if (size[0] != GLES20.GL_TRUE) {
            String error = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException(error);
        }
        return shader;
    }

    private void makeCurrent(EGLSurface surface) {
        if (surface.equals(active)) return;
        require(EGL14.eglMakeCurrent(display, surface, surface, context),
                "Switch GL surface");
        active = surface;
    }

    private void detachPreview() {
        previewTarget = null;
        if (preview.equals(EGL14.EGL_NO_SURFACE)) return;
        if (preview.equals(active)) {
            try {
                makeCurrent(offscreen);
            } catch (RuntimeException failure) {
                Log.w(TAG, "Could not restore capture surface", failure);
            if(Diagnostics.enabled() && (lastError==0||SystemClock.elapsedRealtime()-lastError>2000)){
                lastError=SystemClock.elapsedRealtime();Diagnostics.error("Could not restore capture surface",failure);
            }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                active = EGL14.EGL_NO_SURFACE;
            }
        }
        EGL14.eglDestroySurface(display, preview);
        preview = EGL14.EGL_NO_SURFACE;
    }

    private void releaseRenderer() {
        if (source != null) {
            source.setOnFrameAvailableListener(null);
            source.release();
            source = null;
        }
        if (latest != null) latest.recycle();
        latest = null;
        pixels = null;
        if (display.equals(EGL14.EGL_NO_DISPLAY)) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (!preview.equals(EGL14.EGL_NO_SURFACE)) EGL14.eglDestroySurface(display, preview);
        if (!offscreen.equals(EGL14.EGL_NO_SURFACE)) EGL14.eglDestroySurface(display, offscreen);
        if (!context.equals(EGL14.EGL_NO_CONTEXT)) EGL14.eglDestroyContext(display, context);
        EGL14.eglTerminate(display);
        EGL14.eglReleaseThread();
    }

    private static void require(boolean success, String operation) {
        if (!success) {
            String code=Integer.toHexString(EGL14.eglGetError());
            if(Diagnostics.enabled())Diagnostics.event("ERROR egl "+operation+" code=0x"+code);
            throw new IllegalStateException(operation+" failed: 0x"+code);
        }
    }

    private <T> T call(Callable<T> action) {
        FutureTask<T> task = new FutureTask<>(action);
        if (!handler.post(task)) throw new IllegalStateException("Game renderer has stopped");
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return task.get();
                } catch (InterruptedException ignored) {
                    interrupted = true;
                } catch (ExecutionException failure) {
                    Throwable cause = failure.getCause();
                    if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                    if (cause instanceof Error) throw (Error) cause;
                    throw new IllegalStateException(cause);
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
