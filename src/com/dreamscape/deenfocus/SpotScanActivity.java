package com.dreamscape.deenfocus;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.LuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.PlanarYUVLuminanceSource;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Prayer-spot QR code for Proof Mode.
 *
 * The app generates one unique QR code on this device (see "show" mode).
 * The user prints it and sticks it at the prayer spot. At unlock time the
 * camera scans that exact code — an exact text match is required, so a
 * photo of any similar-looking wall cannot unlock the app.
 *
 * Honor Mode ("Namaz parh li") is always available on this screen as the
 * other unlock option. If the camera is missing, denied, or the scan
 * fails, the screen falls back to Honor Mode for that device.
 *
 * The scan window is short (60 seconds): while it runs the watch service
 * pauses the lock, and the moment this screen closes the lock re-engages.
 */
public class SpotScanActivity extends Activity {

    private static final int REQ_CAMERA_PERM = 2;
    private static final long SCAN_WINDOW_MS = 60000;
    private static final int PREVIEW_W = 640;
    private static final int PREVIEW_H = 480;

    private String mode = "verify"; // "verify" or "show"
    private String dateKey = "";
    private int prayerPos = -1;
    private String windowKey = "";
    private boolean isTest = false;

    private TextView statusView;
    private TextureView textureView;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private String cameraId;
    private long lastDecodeAttempt = 0;
    private boolean finished = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent i = getIntent();
        mode = i.getStringExtra("mode");
        if (mode == null) mode = "verify";
        dateKey = i.getStringExtra("date");
        if (dateKey == null) dateKey = "";
        prayerPos = i.getIntExtra("prayer_pos", -1);
        windowKey = i.getStringExtra("window_key");
        if (windowKey == null) windowKey = "";
        isTest = i.getBooleanExtra("test", false);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.parseColor("#0B3D2E"));
        col.setPadding(dp(24), dp(28), dp(24), dp(24));
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("DEEN FOCUS");
        title.setTextColor(Color.parseColor("#D4AF37"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        col.addView(title);

        statusView = new TextView(this);
        statusView.setTextColor(Color.WHITE);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(0, dp(16), 0, dp(12));
        col.addView(statusView);

        if (mode.equals("show")) {
            buildShowMode(col);
        } else {
            buildVerifyMode(col);
        }

        Button honorBtn = goldButton("Namaz parh li — unlock (Honor Mode)");
        honorBtn.setOnClickListener(v -> markDoneAndFinish());
        col.addView(honorBtn, btnParams());

        Button cancelBtn = new Button(this);
        cancelBtn.setText("Cancel");
        cancelBtn.setTextColor(Color.parseColor("#D4AF37"));
        cancelBtn.setBackgroundColor(Color.TRANSPARENT);
        cancelBtn.setAllCaps(false);
        cancelBtn.setOnClickListener(v -> finish());
        col.addView(cancelBtn, btnParams());

        setContentView(col);
    }

    // ---- "show" mode: display the prayer-spot QR ----

    private void buildShowMode(LinearLayout col) {
        statusView.setText("Your prayer-spot QR code");
        TextView note = new TextView(this);
        note.setText("Print this code and stick it where you pray. At prayer time, "
                + "point the camera at it to unlock. Only this exact code opens the lock.");
        note.setTextColor(Color.parseColor("#B9CFC2"));
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, 0, 0, dp(14));
        col.addView(note);

        final ImageView qrView = new ImageView(this);
        qrView.setBackgroundColor(Color.WHITE);
        qrView.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(260), dp(260));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, 0, 0, dp(8));
        col.addView(qrView, lp);
        refreshQrImage(qrView);

        TextView codeView = new TextView(this);
        codeView.setText(Prefs.getSpotCode(this));
        codeView.setTextColor(Color.parseColor("#D4AF37"));
        codeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        codeView.setGravity(Gravity.CENTER);
        codeView.setPadding(0, 0, 0, dp(12));
        col.addView(codeView);

        Button regen = goldButton("Generate a new QR code");
        regen.setOnClickListener(v -> {
            Prefs.regenerateSpotCode(this);
            refreshQrImage(qrView);
            codeView.setText(Prefs.getSpotCode(this));
            Toast.makeText(this, "New code made — print the new one; the old one will no longer work.",
                    Toast.LENGTH_LONG).show();
        });
        col.addView(regen, btnParams());
    }

    private void refreshQrImage(ImageView view) {
        Bitmap bmp = makeQrBitmap(Prefs.getSpotCode(this), 512);
        if (bmp != null) view.setImageBitmap(bmp);
    }

    /** Render a QR bitmap from text using the bundled ZXing library. */
    static Bitmap makeQrBitmap(String text, int size) {
        try {
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bmp.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- "verify" mode: live camera QR scan ----

    private void buildVerifyMode(LinearLayout col) {
        statusView.setText("Point the camera at your prayer-spot QR code.");
        textureView = new TextureView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        lp.setMargins(0, dp(4), 0, dp(8));
        col.addView(textureView, lp);
        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { startCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        // Keep the lock paused only for a short scan window.
        Prefs.setScanUntil(this, System.currentTimeMillis() + SCAN_WINDOW_MS);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mode.equals("verify")) {
            startBgThread();
            if (textureView != null && textureView.isAvailable()) startCamera();
        }
    }

    @Override
    protected void onPause() {
        closeCamera();
        stopBgThread();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // Never leave the scan window open behind us: the lock re-engages
        // on the watch service's next poll (about 2 seconds).
        Prefs.setScanUntil(this, 0);
        super.onDestroy();
    }

    private void startBgThread() {
        if (bgThread != null) return;
        bgThread = new HandlerThread("qr-scan");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
    }

    private void stopBgThread() {
        if (bgThread == null) return;
        try {
            bgThread.quitSafely();
            bgThread.join(1000);
        } catch (Exception ignored) {}
        bgThread = null;
        bgHandler = null;
    }

    private void startCamera() {
        if (cameraDevice != null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_PERM);
            return;
        }
        try {
            CameraManager mgr = (CameraManager) getSystemService(CAMERA_SERVICE);
            String backId = null;
            for (String id : mgr.getCameraIdList()) {
                CameraCharacteristics ch = mgr.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backId = id;
                    break;
                }
            }
            cameraId = backId != null ? backId : mgr.getCameraIdList()[0];
            mgr.openCamera(cameraId, deviceCallback, bgHandler);
        } catch (Exception e) {
            statusView.setText("The camera could not be opened. Use Honor Mode instead.");
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_CAMERA_PERM) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                statusView.setText("Camera permission was not given. Use Honor Mode instead.");
            }
        }
    }

    private final CameraDevice.StateCallback deviceCallback = new CameraDevice.StateCallback() {
        @Override public void onOpened(CameraDevice camera) {
            cameraDevice = camera;
            startPreview();
        }
        @Override public void onDisconnected(CameraDevice camera) { closeCamera(); }
        @Override public void onError(CameraDevice camera, int error) {
            closeCamera();
            runOnUiThread(() -> statusView.setText("Camera error. Use Honor Mode instead."));
        }
    };

    private void startPreview() {
        try {
            SurfaceTexture st = textureView.getSurfaceTexture();
            if (st == null) return;
            st.setDefaultBufferSize(PREVIEW_W, PREVIEW_H);
            Surface previewSurface = new Surface(st);
            imageReader = ImageReader.newInstance(PREVIEW_W, PREVIEW_H,
                    ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image img = reader.acquireLatestImage();
                if (img == null) return;
                long now = System.currentTimeMillis();
                if (now - lastDecodeAttempt >= 300) {
                    lastDecodeAttempt = now;
                    String text = tryDecodeQr(img);
                    img.close();
                    if (text != null) handleScanned(text);
                } else {
                    img.close();
                }
            }, bgHandler);
            CaptureRequest.Builder builder =
                    cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(previewSurface);
            builder.addTarget(imageReader.getSurface());
            builder.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            cameraDevice.createCaptureSession(
                    Arrays.asList(previewSurface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession session) {
                            captureSession = session;
                            try {
                                session.setRepeatingRequest(builder.build(), null, bgHandler);
                            } catch (CameraAccessException ignored) {}
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession session) {
                            runOnUiThread(() -> statusView.setText(
                                    "Camera preview failed. Use Honor Mode instead."));
                        }
                    }, bgHandler);
        } catch (Exception e) {
            runOnUiThread(() -> statusView.setText("The camera could not be opened. Use Honor Mode instead."));
        }
    }

    private void closeCamera() {
        try {
            if (captureSession != null) { captureSession.close(); captureSession = null; }
        } catch (Exception ignored) {}
        try {
            if (cameraDevice != null) { cameraDevice.close(); cameraDevice = null; }
        } catch (Exception ignored) {}
        try {
            if (imageReader != null) { imageReader.close(); imageReader = null; }
        } catch (Exception ignored) {}
    }

    /** Decode a QR code from one camera frame; returns the text or null. */
    private String tryDecodeQr(Image img) {
        try {
            Image.Plane yPlane = img.getPlanes()[0];
            ByteBuffer buf = yPlane.getBuffer();
            int w = img.getWidth();
            int h = img.getHeight();
            int rowStride = yPlane.getRowStride();
            byte[] y;
            if (rowStride == w) {
                y = new byte[buf.remaining()];
                buf.get(y);
            } else {
                y = new byte[w * h];
                byte[] row = new byte[rowStride];
                for (int r = 0; r < h; r++) {
                    buf.get(row);
                    System.arraycopy(row, 0, y, r * w, w);
                }
            }
            LuminanceSource src = new PlanarYUVLuminanceSource(y, w, h, 0, 0, w, h, false);
            BinaryBitmap bmp = new BinaryBitmap(new HybridBinarizer(src));
            Result res = new QRCodeReader().decode(bmp);
            return res.getText();
        } catch (Exception e) {
            return null;
        }
    }

    private void handleScanned(String text) {
        if (finished) return;
        if (text != null && text.equals(Prefs.getSpotCode(this))) {
            finished = true;
            runOnUiThread(() -> {
                markDoneAndFinish();
                Toast.makeText(this, "QR matched — apps unlocked.", Toast.LENGTH_LONG).show();
            });
        } else {
            runOnUiThread(() -> statusView.setText(
                    "That is not your prayer-spot QR. Point at the printed code."));
        }
    }

    private void markDoneAndFinish() {
        if (finished && mode.equals("verify")) {
            // already finishing from a scan; still mark done below.
        }
        if (!isTest && prayerPos >= 0 && !dateKey.isEmpty()) {
            Prefs.markPrayerDone(this, dateKey, prayerPos);
        }
        if (!windowKey.isEmpty()) {
            Prefs.setUnlockedWindowKey(this, windowKey);
        }
        Prefs.setScanUntil(this, 0);
        finished = true;
        finish();
    }

    private Button goldButton(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextColor(Color.parseColor("#0B3D2E"));
        b.setBackgroundColor(Color.parseColor("#D4AF37"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams btnParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        return lp;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
