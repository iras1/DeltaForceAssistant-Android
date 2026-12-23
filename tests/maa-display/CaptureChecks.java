package local.delta.collector;

import android.graphics.Bitmap;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// Package-local stand-in for java.lang.ProcessBuilder. These tests never start screencap.
final class ProcessBuilder {
    static int raw, png;
    private final boolean compressed;
    ProcessBuilder(String... args) {
        assert args[0].equals("/system/bin/screencap");
        compressed = args.length == 2 && args[1].equals("-p");
        if (compressed) png++; else raw++;
    }
    Process start() {
        // A valid size but unsupported raw format, then a fake encoded response.
        byte[] data = compressed ? new byte[]{7} : new byte[]{0,5,0,0, -48,2,0,0, 2,0,0,0, 1,0,0,0};
        return new Process() {
            public InputStream getInputStream() { return new ByteArrayInputStream(data); }
            public InputStream getErrorStream() { throw new AssertionError(); }
            public OutputStream getOutputStream() { throw new AssertionError(); }
            public void destroy() {}
            public int exitValue() { return 0; }
            public int waitFor() { return 0; }
        };
    }
}

public class CaptureChecks {
    public static void main(String[] args) throws Exception {
        AtomicInteger requests = new AtomicInteger(), releases = new AtomicInteger();
        Bitmap mirror = Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
        NativeCapture capture = new NativeCapture(() -> requests.incrementAndGet() == 1 ? null : mirror,
                releases::incrementAndGet);
        assert capture.take(0,0) == null && ProcessBuilder.raw == 1;
        assert capture.take(0,0).getWidth() == 1280 && ProcessBuilder.png == 1;
        assert requests.get() == 1 && capture.take(0,0) == mirror;
        assert capture.take(1280,720) != mirror && requests.get() == 2 && ProcessBuilder.png == 2;
        capture.cancel();
        assert releases.get() == 1;
        AtomicReference<NativeCapture> active = new AtomicReference<>();
        active.set(new NativeCapture(() -> { active.get().cancel(); return mirror; }, releases::incrementAndGet));
        try {
            active.get().take(0,0);
            throw new AssertionError("continued after cancel");
        } catch (InterruptedIOException expected) {
            assert ProcessBuilder.raw == 1 && ProcessBuilder.png == 2 && releases.get() == 2;
        }
        System.out.println("PASS native mirror fallback, PNG retry, picker dimensions and cancellation");
    }
}
