/* SPDX-License-Identifier: GPL-3.0-or-later */
package dev.lbng.companion;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.PixelCopy;
import android.view.WindowManager;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import net.jpountz.lz4.LZ4Compressor;
import net.jpountz.lz4.LZ4Factory;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/** A private, visible Android display keeps Chromium compositing when Minecraft is in front. */
final class MenuDisplay implements AutoCloseable {
    private static final int FRAME_INTERVAL_MS = 16;
    private static final int LEGACY_FRAME_INTERVAL_MS = 33;
    private static final int CAPTURE_RETRY_MS = 100;
    private static final int UPLOAD_RETRY_MS = 250;
    private final String selector;
    private final ArrayDeque<JSONObject> pending = new ArrayDeque<>();

    final int width;
    final int height;
    private final FrameUpload upload;
    private final boolean lz4Frames;
    private final HandlerThread encoder = new HandlerThread("LiquidBounce frames");
    private final HandlerThread uploader = new HandlerThread("LiquidBounce uploads");
    private final Handler worker;
    private final Handler network;
    private final ImageReader reader;
    private Bitmap bitmap;
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private boolean copying;
    private boolean dirty;
    private boolean capturedFrame;
    private final Object frameLock = new Object();
    private FrameBuffer pendingFrame;
    private FrameBuffer spareFrame;
    private boolean uploadScheduled;
    private ByteBuffer pixels;
    private LZ4Compressor compressor;
    private VirtualDisplay virtualDisplay;
    private Presentation presentation;
    private WebView page;
    private volatile boolean ready;
    private volatile boolean closed;
    private volatile boolean opaqueWallpaper;
    private boolean scheduled;
    private long nextFrameAt;
    private long downTime;

    MenuDisplay(Context context, String url, String route, int width, int height, boolean lz4Frames,
                FrameUpload upload, Runnable failure) {
        selector = switch (route) {
            case "title" -> ".title-screen";
            case "clickgui" -> ".tabbed-clickgui .panel, .tabbed-clickgui .card-ui, .tabbed-clickgui .hud-editor";
            case "hud" -> ".hud[data-loaded=true]";
            case "music" -> ".player";
            case "altmanager", "proxymanager" -> ".menu-list";
            case "bongocat-hud" -> "canvas";
            default -> throw new IllegalArgumentException("Unknown Companion page");
        };
        this.width = width;
        this.height = height;
        this.upload = upload;
        this.lz4Frames = lz4Frames;
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        encoder.start();
        uploader.start();
        worker = new Handler(encoder.getLooper());
        network = new Handler(uploader.getLooper());
        try {
            DisplayManager manager = context.getSystemService(DisplayManager.class);
            int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION;
            if (lz4Frames && Build.VERSION.SDK_INT >= 34) {
                virtualDisplay = manager.createVirtualDisplay(new VirtualDisplayConfig.Builder("LiquidBounce Menu", width, height, 160)
                    .setSurface(reader.getSurface()).setFlags(flags).setRequestedRefreshRate(60).build());
            } else {
                virtualDisplay = manager.createVirtualDisplay("LiquidBounce Menu", width, height, 160, reader.getSurface(), flags);
            }
            if (virtualDisplay == null) throw new IllegalStateException("No virtual display");
            presentation = new Presentation(context, virtualDisplay.getDisplay());
            var window = presentation.getWindow();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setFormat(PixelFormat.TRANSLUCENT);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            page = new WebView(presentation.getContext());
            page.setBackgroundColor(Color.TRANSPARENT);
            page.setVerticalScrollBarEnabled(false);
            page.setHorizontalScrollBarEnabled(false);
            configure(url, failure);
            presentation.setContentView(page);
            presentation.show();
            reader.setOnImageAvailableListener(source -> {
                if (closed) return;
                if (ready && opaqueWallpaper) {
                    schedule();
                    return;
                }
                // The virtual display flattens alpha. Its images only signal damage for transparent pages.
                try (Image image = source.acquireLatestImage()) {
                    if (image != null && ready) schedule();
                }
            }, worker);
            page.loadUrl(url);
        } catch (RuntimeException error) {
            close();
            throw error;
        }
    }

    private void configure(String url, Runnable failure) {
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setDomStorageEnabled(true);
        page.getSettings().setAllowFileAccess(false);
        page.getSettings().setAllowContentAccess(false);
        page.getSettings().setMediaPlaybackRequiresUserGesture(true);
        if (lz4Frames) page.addJavascriptInterface(new WallpaperState(), "CompanionWallpaper");
        Uri origin = Uri.parse(url);
        page.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri target = request.getUrl();
                return !origin.getScheme().equals(target.getScheme()) || !origin.getHost().equals(target.getHost()) ||
                    origin.getPort() != target.getPort() || target.getUserInfo() != null;
            }

            @Override public void onPageFinished(WebView view, String finishedUrl) {
                if (!ready) waitForContent(SystemClock.uptimeMillis() + 10_000, failure);
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    android.util.Log.w("LiquidBounceCompanion", "WebView page load error " + error.getErrorCode());
                    failure.run();
                }
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse error) {
                if (request.isForMainFrame()) {
                    android.util.Log.w("LiquidBounceCompanion", "WebView page returned HTTP " + error.getStatusCode());
                    failure.run();
                }
            }

            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                failure.run();
                return true;
            }
        });
    }

    private void waitForContent(long deadline, Runnable failure) {
        if (closed || ready) return;
        page.evaluateJavascript("document.querySelector(" + JSONObject.quote(selector) + ") !== null", exists -> {
            if (closed || ready) return;
            if ("true".equals(exists)) {
                if (lz4Frames) observeWallpaper();
                page.postVisualStateCallback(0, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long id) {
                        if (closed) return;
                        ready = true;
                        try {
                            while (!pending.isEmpty()) input(pending.removeFirst());
                        } catch (JSONException error) {
                            failure.run();
                            return;
                        }
                        redraw();
                    }
                });
            } else if (SystemClock.uptimeMillis() < deadline) {
                page.postDelayed(() -> waitForContent(deadline, failure), 50);
            } else {
                failure.run();
            }
        });
    }

    private void observeWallpaper() {
        page.evaluateJavascript("""
            (() => {
                const background = document.querySelector('main > .menu');
                if (!background) return;
                const report = () => CompanionWallpaper.setOpaque(background.classList.contains('wallpaper'));
                new MutationObserver(report).observe(background, {attributes: true, attributeFilter: ['class']});
                report();
            })()
            """, null);
    }

    private final class WallpaperState {
        @JavascriptInterface public void setOpaque(boolean opaque) {
            opaqueWallpaper = opaque;
            if (!closed && ready) main.post(MenuDisplay.this::redraw);
        }
    }

    void redraw() {
        if (closed) return;
        page.postInvalidateOnAnimation();
        worker.post(this::schedule);
    }

    private void schedule() {
        if (closed || scheduled) return;
        if (copying) {
            dirty = true;
            return;
        }
        scheduled = true;
        worker.postAtTime(this::capture, nextFrameAt);
    }

    private void capture() {
        scheduled = false;
        if (closed || !ready) return;
        nextFrameAt = SystemClock.uptimeMillis() + (lz4Frames ? FRAME_INTERVAL_MS : LEGACY_FRAME_INTERVAL_MS);
        if (opaqueWallpaper) {
            try (Image image = reader.acquireLatestImage()) {
                if (image != null) {
                    encodeFrame(image);
                    return;
                }
            }
            if (capturedFrame) return;
        }
        if (bitmap == null) bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        copying = true;
        main.post(() -> {
            if (closed) return;
            try {
                PixelCopy.request(presentation.getWindow(), bitmap, this::encode, worker);
            } catch (IllegalArgumentException unavailable) {
                worker.post(() -> encode(PixelCopy.ERROR_SOURCE_NO_DATA));
            }
        });
    }

    private void encode(int result) {
        if (closed) return;
        copying = false;
        if (result != PixelCopy.SUCCESS) {
            // Some WebView providers need a fresh draw before the virtual window has a buffer.
            main.postDelayed(this::redraw, CAPTURE_RETRY_MS);
            return;
        }
        encodeFrame(null);
        if (dirty) {
            dirty = false;
            schedule();
        }
    }

    private void encodeFrame(Image displayImage) {
        FrameBuffer frame;
        synchronized (frameLock) {
            // Reclaim a queued frame before allocating. The uploader owns its frame until the request ends.
            if (pendingFrame != null) {
                frame = pendingFrame;
                pendingFrame = null;
            } else {
                frame = spareFrame;
                spareFrame = null;
            }
        }
        int pixelBytes = width * height * 4;
        if (lz4Frames && compressor == null) compressor = LZ4Factory.fastestJavaInstance().fastCompressor();
        if (frame == null) {
            frame = new FrameBuffer(lz4Frames ? compressor.maxCompressedLength(pixelBytes) : 256 * 1024);
        }
        frame.reset();
        if (lz4Frames) {
            frame.compress(compressor, readPixels(displayImage), pixelBytes);
        } else {
            // Keep the premultiplied channels when writing PNG for older clients.
            bitmap.setPremultiplied(false);
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, frame)) frame.reset();
            } finally {
                bitmap.setPremultiplied(true);
            }
        }
        synchronized (frameLock) {
            if (closed) return;
            if (frame.size() == 0) {
                spareFrame = frame;
                return;
            }
            if (pendingFrame != null) spareFrame = pendingFrame;
            pendingFrame = frame;
            capturedFrame = true;
            if (!uploadScheduled) {
                uploadScheduled = true;
                network.post(this::uploadFrame);
            }
        }
    }

    private byte[] readPixels(Image displayImage) {
        int rowBytes = width * 4;
        int required = displayImage == null ? bitmap.getByteCount() : rowBytes * height;
        if (pixels == null || pixels.capacity() < required) pixels = ByteBuffer.allocate(required);
        byte[] packed = pixels.array();
        if (displayImage == null) {
            pixels.clear();
            // PixelCopy gives us premultiplied RGBA in the bitmap's native byte order.
            bitmap.copyPixelsToBuffer(pixels);
            int stride = bitmap.getRowBytes();
            if (stride != rowBytes) {
                for (int y = 1; y < height; y++) {
                    System.arraycopy(packed, y * stride, packed, y * rowBytes, rowBytes);
                }
            }
        } else {
            Image.Plane plane = displayImage.getPlanes()[0];
            ByteBuffer rgba = plane.getBuffer();
            int stride = plane.getRowStride();
            if (stride == rowBytes) {
                rgba.get(packed, 0, required);
            } else {
                for (int y = 0; y < height; y++) {
                    rgba.position(y * stride);
                    rgba.get(packed, y * rowBytes, rowBytes);
                }
            }
        }
        return packed;
    }

    private void uploadFrame() {
        FrameBuffer frame;
        synchronized (frameLock) {
            frame = pendingFrame;
            pendingFrame = null;
            if (closed || frame == null) {
                uploadScheduled = false;
                return;
            }
        }
        boolean sent = frame.send(upload);
        synchronized (frameLock) {
            if (closed) return;
            if (!sent && pendingFrame == null) {
                pendingFrame = frame;
            } else {
                spareFrame = frame;
            }
            uploadScheduled = pendingFrame != null;
            if (uploadScheduled) network.postDelayed(this::uploadFrame, sent ? 0 : UPLOAD_RETRY_MS);
        }
    }

    interface FrameUpload {
        boolean send(byte[] bytes, int length);
    }

    private static final class FrameBuffer extends ByteArrayOutputStream {
        FrameBuffer(int capacity) { super(capacity); }

        void compress(LZ4Compressor compressor, byte[] pixels, int length) {
            count = compressor.compress(pixels, 0, length, buf, 0, buf.length);
        }

        boolean send(FrameUpload upload) { return upload.send(buf, count); }
    }

    void input(JSONObject event) throws JSONException {
        if (closed) return;
        if (!ready) {
            if (pending.size() >= 128) pending.removeFirst();
            pending.addLast(event);
            return;
        }
        String type = event.getString("type");
        switch (type) {
            case "DOWN" -> pointer(event, MotionEvent.ACTION_DOWN);
            case "UP" -> pointer(event, MotionEvent.ACTION_UP);
            case "MOVE" -> pointer(event, MotionEvent.ACTION_MOVE);
            case "HOVER" -> pointer(event, MotionEvent.ACTION_HOVER_MOVE);
            case "CONTEXT", "SCROLL" -> auxiliary(event, "CONTEXT".equals(type));
            case "KEY_DOWN", "KEY_UP" -> key(event.getInt("key"), "KEY_DOWN".equals(type));
            case "TEXT" -> page.evaluateJavascript("document.execCommand('insertText', false, " +
                JSONObject.quote(event.getString("text")) + ")", null);
        }
    }

    private void auxiliary(JSONObject event, boolean context) throws JSONException {
        float x = (float) (event.getDouble("x") * (page.getWidth() - 1));
        float y = (float) (event.getDouble("y") * (page.getHeight() - 1));
        if (context) {
            page.evaluateJavascript("((x,y)=>document.elementFromPoint(x,y)?.dispatchEvent(new MouseEvent(" +
                "'contextmenu',{bubbles:true,cancelable:true,button:2,clientX:x,clientY:y})))(" + x + "," + y + ")", null);
            return;
        }
        long now = SystemClock.uptimeMillis();
        var coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.setAxisValue(MotionEvent.AXIS_VSCROLL, event.getInt("key") / 120f);
        var properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent wheel = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
            new MotionEvent.PointerProperties[]{properties}, new MotionEvent.PointerCoords[]{coords},
            0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        try { page.dispatchGenericMotionEvent(wheel); } finally { wheel.recycle(); }
    }

    private void pointer(JSONObject event, int action) throws JSONException {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downTime = now;
        boolean hover = action == MotionEvent.ACTION_HOVER_MOVE;
        if (!hover && downTime == 0) return;
        float x = (float) (event.getDouble("x") * (page.getWidth() - 1));
        float y = (float) (event.getDouble("y") * (page.getHeight() - 1));
        MotionEvent motion = MotionEvent.obtain(hover ? now : downTime, now, action, x, y, 0);
        motion.setSource(hover ? InputDevice.SOURCE_MOUSE : InputDevice.SOURCE_TOUCHSCREEN);
        try {
            if (hover) page.dispatchGenericMotionEvent(motion);
            else page.dispatchTouchEvent(motion);
        } finally {
            motion.recycle();
        }
        if (action == MotionEvent.ACTION_UP) downTime = 0;
    }

    private void key(int key, boolean pressed) {
        int translated = switch (key) {
            case 27, 256 -> KeyEvent.KEYCODE_ESCAPE;
            case 13, 257 -> KeyEvent.KEYCODE_ENTER;
            case 9, 258 -> KeyEvent.KEYCODE_TAB;
            case 8, 259 -> KeyEvent.KEYCODE_DEL;
            case 127, 261 -> KeyEvent.KEYCODE_FORWARD_DEL;
            case 262, 1073741903 -> KeyEvent.KEYCODE_DPAD_RIGHT;
            case 263, 1073741904 -> KeyEvent.KEYCODE_DPAD_LEFT;
            case 264, 1073741905 -> KeyEvent.KEYCODE_DPAD_DOWN;
            case 265, 1073741906 -> KeyEvent.KEYCODE_DPAD_UP;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
        if (translated != KeyEvent.KEYCODE_UNKNOWN) {
            page.dispatchKeyEvent(new KeyEvent(pressed ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, translated));
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        synchronized (frameLock) {
            pendingFrame = null;
            spareFrame = null;
        }
        network.removeCallbacksAndMessages(null);
        uploader.quitSafely();
        main.removeCallbacksAndMessages(null);
        pending.clear();
        if (presentation != null) presentation.dismiss();
        if (page != null) {
            if (page.getParent() instanceof android.view.ViewGroup parent) parent.removeView(page);
            page.destroy();
        }
        if (virtualDisplay != null) virtualDisplay.release();
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            reader.close();
            // PixelCopy may still own the target bitmap when a page closes.
            encoder.quitSafely();
        });
    }
}
