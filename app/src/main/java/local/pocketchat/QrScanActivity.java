package local.pocketchat;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Native Camera2 + ZXing QR/barcode scanner with animated obsidian viewfinder,
 * flashlight control, dark-mode inverted-QR decoding, and gallery photo import.
 */
@SuppressWarnings("deprecation")
public final class QrScanActivity extends Activity {
  static final int REQUEST_CODE = 0x2841;
  static final String EXTRA_RESULT = "qr.scan.result";
  private static final int REQUEST_CAMERA_PERMISSION = 0x2842;
  private static final int REQUEST_PICK_IMAGE = 0x2843;
  private static final long DECODE_INTERVAL_MS = 140L;

  private final Handler main = new Handler(Looper.getMainLooper());
  private final AtomicBoolean delivered = new AtomicBoolean(false);
  private final AtomicBoolean decodingGallery = new AtomicBoolean(false);

  private FrameLayout root;
  private TextureView previewView;
  private ScanOverlayView overlayView;
  private LinearLayout topBar;
  private LinearLayout bottomControls;
  private LinearLayout fallbackCard;
  private TextView fallbackReason;
  private Button fallbackGrantBtn;
  private TextView hintBanner;
  private LinearLayout torchPill;
  private ImageView torchIcon;
  private TextView torchLabel;

  private HandlerThread bgThread;
  private Handler bgHandler;
  private CameraDevice cameraDevice;
  private CameraCaptureSession captureSession;
  private CaptureRequest.Builder previewBuilder;
  private ImageReader imageReader;
  private Size previewSize = new Size(1280, 720);
  private String cameraId;
  private boolean flashSupported;
  private boolean torchOn;
  private boolean cameraPermissionRequested;
  private boolean resumed;
  private long lastDecodeMono;
  private int frameCounter;
  private MultiFormatReader qrReader;
  private byte[] yScratch;
  private byte[] rotScratch;

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    AppLockManager.applyPrivacyWindowFlag(this);
    qrReader = createReader();
    buildUi();
    setupFullscreenWindow();
  }

  private void setupFullscreenWindow() {
    Window w = getWindow();
    if (w == null) return;
    View decor = w.getDecorView();
    if (decor == null) return;
    w.setStatusBarColor(Color.TRANSPARENT);
    w.setNavigationBarColor(Color.TRANSPARENT);
    if (Build.VERSION.SDK_INT >= 30) {
      w.setDecorFitsSystemWindows(false);
      try {
        WindowInsetsController ctrl = decor.getWindowInsetsController();
        if (ctrl == null) ctrl = w.getInsetsController();
        if (ctrl != null) {
          ctrl.setSystemBarsAppearance(0,
              WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
      } catch (RuntimeException ignored) {}
    } else {
      decor.setSystemUiVisibility(
          View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
  }

  private static MultiFormatReader createReader() {
    MultiFormatReader reader = new MultiFormatReader();
    Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    List<BarcodeFormat> formats = Arrays.asList(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.AZTEC,
        BarcodeFormat.PDF_417,
        BarcodeFormat.CODE_128,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A);
    hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
    hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
    hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
    reader.setHints(hints);
    return reader;
  }

  private int dp(int value) { return ReferenceUi.dp(this, value); }

  private void buildUi() {
    root = new FrameLayout(this);
    root.setBackgroundColor(0xff090b10);

    previewView = new TextureView(this);
    previewView.setSurfaceTextureListener(surfaceListener);
    root.addView(previewView, new FrameLayout.LayoutParams(-1, -1));

    overlayView = new ScanOverlayView(this);
    root.addView(overlayView, new FrameLayout.LayoutParams(-1, -1));

    // Floating Top Header
    topBar = DesignUi.row(this);
    topBar.setGravity(Gravity.CENTER_VERTICAL);
    topBar.setPadding(dp(14), dp(12), dp(14), dp(10));
    FrameLayout backWrap = buildCircleGlassButton("back", "返回浏览器", () -> {
      ReferenceUi.hapticTick(root);
      finish();
    });
    topBar.addView(backWrap, new LinearLayout.LayoutParams(dp(44), dp(44)));

    TextView title = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "扫一扫", 17, Color.WHITE, true));
    title.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    title.setGravity(Gravity.CENTER);
    topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

    View balanceSpacer = new View(this);
    topBar.addView(balanceSpacer, new LinearLayout.LayoutParams(dp(44), dp(44)));
    root.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

    // Hint caption positioned cleanly below the viewfinder window
    hintBanner = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "将网址、登录或 2FA 二维码放入框内自动识别", 12, 0xe8ffffff, false));
    hintBanner.setTypeface(ReferenceUi.TYPE_MEDIUM);
    hintBanner.setGravity(Gravity.CENTER);
    hintBanner.setPadding(dp(14), dp(7), dp(14), dp(7));
    hintBanner.setBackground(darkGlassSurface(999, 0x8810141c, 0x26ffffff));
    FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
    hintLp.bottomMargin = dp(136);
    hintLp.leftMargin = dp(24);
    hintLp.rightMargin = dp(24);
    root.addView(hintBanner, hintLp);

    // Fallback card (shown when camera permission denied or camera unavailable)
    fallbackCard = DesignUi.column(this);
    fallbackCard.setGravity(Gravity.CENTER_HORIZONTAL);
    fallbackCard.setPadding(dp(22), dp(22), dp(22), dp(20));
    fallbackCard.setBackground(darkGlassSurface(22, 0xe8151923, 0x2cffffff));
    fallbackCard.setVisibility(View.GONE);

    ImageView fbIcon = new ImageView(this);
    fbIcon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(this, "scan", 44, false, true));
    fbIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    fallbackCard.addView(fbIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));

    TextView fbTitle = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "相机扫码暂不可用", 16, Color.WHITE, true));
    fbTitle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    fbTitle.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams fbtLp = new LinearLayout.LayoutParams(-1, -2);
    fbtLp.topMargin = dp(12);
    fallbackCard.addView(fbTitle, fbtLp);

    fallbackReason = ReferenceUi.prose(ReferenceUi.workspaceText(this, "授予相机权限即可实时扫码，或直接从相册选取二维码图片识别。", 13, 0xb8ffffff, false));
    fallbackReason.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams fbrLp = new LinearLayout.LayoutParams(-1, -2);
    fbrLp.topMargin = dp(6);
    fallbackCard.addView(fallbackReason, fbrLp);

    fallbackGrantBtn = DesignUi.button(this, "授予相机权限", true, () -> {
      ReferenceUi.hapticClick(fallbackGrantBtn);
      requestCameraPermissionNow();
    });
    fallbackGrantBtn.setTextColor(0xff111318);
    fallbackGrantBtn.setBackground(new RippleDrawable(
        ColorStateList.valueOf(0x20000000),
        darkGlassSurface(999, 0xfff6f7f9, 0x00000000),
        darkGlassSurface(999, Color.WHITE, 0)));
    fallbackGrantBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    fallbackGrantBtn.setTextSize(14f);
    ReferenceUi.attachPressScale(fallbackGrantBtn, 0.96f);
    LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(-1, dp(46));
    gLp.topMargin = dp(16);
    fallbackCard.addView(fallbackGrantBtn, gLp);

    Button fbAlbumBtn = DesignUi.button(this, "从相册识别二维码", false, () -> {
      ReferenceUi.hapticTick(root);
      openGalleryPicker();
    });
    fbAlbumBtn.setTextColor(Color.WHITE);
    fbAlbumBtn.setBackground(new RippleDrawable(
        ColorStateList.valueOf(0x28ffffff),
        darkGlassSurface(999, 0x26ffffff, 0x30ffffff),
        darkGlassSurface(999, Color.WHITE, 0)));
    fbAlbumBtn.setTypeface(ReferenceUi.TYPE_MEDIUM);
    fbAlbumBtn.setTextSize(14f);
    ReferenceUi.attachPressScale(fbAlbumBtn, 0.96f);
    LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(-1, dp(44));
    aLp.topMargin = dp(10);
    fallbackCard.addView(fbAlbumBtn, aLp);

    FrameLayout.LayoutParams fbLp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
    fbLp.leftMargin = dp(28);
    fbLp.rightMargin = dp(28);
    root.addView(fallbackCard, fbLp);

    // Floating Bottom Controls (Torch + Gallery)
    bottomControls = DesignUi.row(this);
    bottomControls.setGravity(Gravity.CENTER);
    bottomControls.setPadding(dp(20), dp(12), dp(20), dp(22));

    torchIcon = new ImageView(this);
    torchLabel = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "手电筒", 13, Color.WHITE, true));
    torchPill = buildActionPill(torchIcon, torchLabel, "torch", "切换手电筒", this::toggleTorch);
    LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(dp(134), dp(48));
    tpLp.setMarginEnd(dp(14));
    bottomControls.addView(torchPill, tpLp);

    ImageView albumIcon = new ImageView(this);
    TextView albumLabel = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "相册识别", 13, Color.WHITE, true));
    LinearLayout albumPill = buildActionPill(albumIcon, albumLabel, "image", "从相册选择二维码图片", this::openGalleryPicker);
    bottomControls.addView(albumPill, new LinearLayout.LayoutParams(dp(134), dp(48)));

    root.addView(bottomControls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

    root.setOnApplyWindowInsetsListener((v, insets) -> {
      int top = insets.getSystemWindowInsetTop();
      int bottom = insets.getSystemWindowInsetBottom();
      topBar.setPadding(dp(14), top + dp(10), dp(14), dp(10));
      bottomControls.setPadding(dp(20), dp(12), dp(20), bottom + dp(22));
      FrameLayout.LayoutParams hlp = (FrameLayout.LayoutParams) hintBanner.getLayoutParams();
      hlp.bottomMargin = bottom + dp(102);
      hintBanner.setLayoutParams(hlp);
      return insets;
    });

    setContentView(root);
    syncTorchUi();
  }

  private FrameLayout buildCircleGlassButton(String glyph, String desc, Runnable onClick) {
    FrameLayout box = new FrameLayout(this);
    box.setBackground(new RippleDrawable(
        ColorStateList.valueOf(0x32ffffff),
        darkGlassSurface(999, 0x80121620, 0x2cffffff),
        darkGlassSurface(999, Color.WHITE, 0)));
    ImageView iv = new ImageView(this);
    iv.setImageDrawable(new Ui.Icon(glyph, Color.WHITE));
    iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    box.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
    box.setClickable(true);
    box.setFocusable(true);
    box.setContentDescription(desc);
    ReferenceUi.attachPressScale(box, 0.92f);
    box.setOnClickListener(v -> onClick.run());
    return box;
  }

  private LinearLayout buildActionPill(ImageView iconView, TextView labelView, String glyph, String desc, Runnable onClick) {
    LinearLayout pill = DesignUi.row(this);
    pill.setGravity(Gravity.CENTER);
    pill.setPadding(dp(16), dp(10), dp(18), dp(10));
    pill.setBackground(new RippleDrawable(
        ColorStateList.valueOf(0x30ffffff),
        darkGlassSurface(999, 0x99141822, 0x2effffff),
        darkGlassSurface(999, Color.WHITE, 0)));
    iconView.setImageDrawable(new Ui.Icon(glyph, Color.WHITE));
    iconView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
    ilp.setMarginEnd(dp(8));
    pill.addView(iconView, ilp);
    labelView.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    labelView.setSingleLine(true);
    labelView.setEllipsize(TextUtils.TruncateAt.END);
    pill.addView(labelView, new LinearLayout.LayoutParams(-2, -2));
    pill.setClickable(true);
    pill.setFocusable(true);
    pill.setContentDescription(desc);
    ReferenceUi.attachPressScale(pill, 0.94f);
    pill.setOnClickListener(v -> {
      ReferenceUi.hapticTick(v);
      onClick.run();
    });
    return pill;
  }

  private GradientDrawable darkGlassSurface(int radiusDp, int fillColor, int strokeColor) {
    GradientDrawable d = new GradientDrawable();
    d.setCornerRadius(dp(radiusDp));
    d.setColor(fillColor);
    if (strokeColor != 0) d.setStroke(Math.max(1, dp(1)), strokeColor);
    return d;
  }

  private void syncTorchUi() {
    if (torchPill == null || torchIcon == null || torchLabel == null) return;
    torchPill.setAlpha(flashSupported ? 1f : 0.45f);
    torchPill.setEnabled(flashSupported);
    if (torchOn && flashSupported) {
      torchPill.setBackground(new RippleDrawable(
          ColorStateList.valueOf(0x30ffba66),
          darkGlassSurface(999, 0xcc3b2a10, 0x80ffba66),
          darkGlassSurface(999, Color.WHITE, 0)));
      torchIcon.setImageDrawable(new Ui.Icon("torch", 0xffffba66));
      torchLabel.setTextColor(0xffffd194);
      torchLabel.setText("关闭手电");
    } else {
      torchPill.setBackground(new RippleDrawable(
          ColorStateList.valueOf(0x30ffffff),
          darkGlassSurface(999, 0x99141822, 0x2effffff),
          darkGlassSurface(999, Color.WHITE, 0)));
      torchIcon.setImageDrawable(new Ui.Icon("torch", Color.WHITE));
      torchLabel.setTextColor(Color.WHITE);
      torchLabel.setText("手电筒");
    }
  }

  private void toggleTorch() {
    if (!flashSupported || captureSession == null || previewBuilder == null || bgHandler == null) return;
    torchOn = !torchOn;
    syncTorchUi();
    bgHandler.post(() -> {
      if (captureSession == null || previewBuilder == null) return;
      try {
        previewBuilder.set(CaptureRequest.FLASH_MODE,
            torchOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        captureSession.setRepeatingRequest(previewBuilder.build(), null, bgHandler);
      } catch (CameraAccessException | IllegalStateException ignored) {}
    });
  }

  private void openGalleryPicker() {
    if (delivered.get()) return;
    try {
      Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
          .addCategory(Intent.CATEGORY_OPENABLE)
          .setType("image/*");
      startActivityForResult(pick, REQUEST_PICK_IMAGE);
    } catch (RuntimeException unavailable) {
      showTransientHint("当前设备无法打开相册");
    }
  }

  private void showTransientHint(String text) {
    main.post(() -> {
      if (isFinishing() || isDestroyed() || hintBanner == null) return;
      hintBanner.setText(text);
    });
  }

  private void showFallback(String reason, boolean allowGrantButton) {
    main.post(() -> {
      if (isFinishing() || isDestroyed()) return;
      if (fallbackReason != null) fallbackReason.setText(reason);
      if (fallbackGrantBtn != null) fallbackGrantBtn.setVisibility(allowGrantButton ? View.VISIBLE : View.GONE);
      if (fallbackCard != null) fallbackCard.setVisibility(View.VISIBLE);
      if (overlayView != null) overlayView.setLaserActive(false);
    });
  }

  private void hideFallback() {
    main.post(() -> {
      if (isFinishing() || isDestroyed()) return;
      if (fallbackCard != null) fallbackCard.setVisibility(View.GONE);
      if (overlayView != null) overlayView.setLaserActive(true);
    });
  }

  private void requestCameraPermissionNow() {
    cameraPermissionRequested = true;
    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA_PERMISSION);
  }

  @Override protected void onResume() {
    super.onResume();
    resumed = true;
    AppLockManager.enforceOnResume(this);
    startBackgroundThread();
    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
      hideFallback();
      if (previewView.isAvailable()) {
        openCamera(previewView.getWidth(), previewView.getHeight());
      }
    } else if (!cameraPermissionRequested) {
      requestCameraPermissionNow();
    } else {
      showFallback("尚未获得相机权限，可重新授权或直接从相册识别二维码图片。", true);
    }
  }

  @Override protected void onPause() {
    resumed = false;
    closeCamera();
    stopBackgroundThread();
    super.onPause();
  }

  @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    if (requestCode == REQUEST_CAMERA_PERMISSION) {
      if (grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
        hideFallback();
        if (previewView.isAvailable()) openCamera(previewView.getWidth(), previewView.getHeight());
      } else {
        showFallback("已拒绝相机权限，仍可直接从相册选择二维码截图进行识别。", true);
      }
    }
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    if (AppLockManager.handleActivityResult(requestCode, resultCode)) return;
    if (requestCode == REQUEST_PICK_IMAGE) {
      if (resultCode == RESULT_OK && data != null && data.getData() != null) {
        decodeGalleryUri(data.getData());
      }
      return;
    }
    super.onActivityResult(requestCode, resultCode, data);
  }

  private void decodeGalleryUri(Uri uri) {
    if (uri == null || delivered.get() || !decodingGallery.compareAndSet(false, true)) return;
    showTransientHint("正在识别图片中的二维码…");
    new Thread(() -> {
      String found = null;
      try {
        found = decodeQrFromUri(uri);
      } catch (Exception | OutOfMemoryError ignored) {
      } finally {
        decodingGallery.set(false);
      }
      if (found != null && !found.trim().isEmpty()) {
        deliverScanResult(found);
      } else {
        showTransientHint("未在所选图片中识别到二维码，请换一张清晰截图");
      }
    }, "qr-gallery-decode").start();
  }

  private String decodeQrFromUri(Uri uri) throws Exception {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) return null;
      BitmapFactory.decodeStream(in, null, bounds);
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
    int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
    int sample = 1;
    while (maxDim / (sample * 2) >= 1200) sample *= 2;

    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inSampleSize = sample;
    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
    Bitmap bmp;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) return null;
      bmp = BitmapFactory.decodeStream(in, null, opts);
    }
    if (bmp == null) return null;
    try {
      int w = bmp.getWidth(), h = bmp.getHeight();
      int[] pixels = new int[w * h];
      bmp.getPixels(pixels, 0, w, 0, 0, w, h);
      MultiFormatReader localReader = createReader();
      LuminanceSource src = new RGBLuminanceSource(w, h, pixels);
      String decoded = tryDecodeSource(localReader, src);
      if (decoded != null) return decoded;
      return tryDecodeSource(localReader, src.invert());
    } finally {
      bmp.recycle();
    }
  }

  private static String tryDecodeSource(MultiFormatReader reader, LuminanceSource source) {
    try {
      Result r = reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(source)));
      if (r != null && r.getText() != null && !r.getText().trim().isEmpty()) return r.getText();
    } catch (NotFoundException | RuntimeException ignored) {
    } finally {
      reader.reset();
    }
    try {
      Result r = reader.decodeWithState(new BinaryBitmap(new GlobalHistogramBinarizer(source)));
      if (r != null && r.getText() != null && !r.getText().trim().isEmpty()) return r.getText();
    } catch (NotFoundException | RuntimeException ignored) {
    } finally {
      reader.reset();
    }
    return null;
  }

  private void deliverScanResult(String raw) {
    if (raw == null || raw.trim().isEmpty()) return;
    if (!delivered.compareAndSet(false, true)) return;
    final String value = raw.trim();
    main.post(() -> {
      if (isFinishing() || isDestroyed()) return;
      ReferenceUi.hapticConfirm(root);
      setResult(RESULT_OK, new Intent().putExtra(EXTRA_RESULT, value));
      finish();
    });
  }

  private void startBackgroundThread() {
    if (bgThread != null) return;
    bgThread = new HandlerThread("qr-camera-bg");
    bgThread.start();
    bgHandler = new Handler(bgThread.getLooper());
  }

  private void stopBackgroundThread() {
    if (bgThread == null) return;
    bgThread.quitSafely();
    try {
      bgThread.join(400L);
    } catch (InterruptedException ignored) {
      Thread.currentThread().interrupt();
    }
    bgThread = null;
    bgHandler = null;
  }

  private final TextureView.SurfaceTextureListener surfaceListener = new TextureView.SurfaceTextureListener() {
    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
      if (resumed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
        openCamera(width, height);
      }
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
      configurePreviewTransform(width, height);
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
  };

  @SuppressLint("MissingPermission")
  private void openCamera(int viewWidth, int viewHeight) {
    if (cameraDevice != null || bgHandler == null) return;
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
    CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
    if (manager == null) {
      showFallback("当前设备不支持相机服务，请从相册选择二维码图片识别。", false);
      return;
    }
    try {
      cameraId = selectCameraId(manager);
      if (cameraId == null) {
        showFallback("未检测到可用摄像头，可直接从相册选择二维码截图识别。", false);
        return;
      }
      CameraCharacteristics chars = manager.getCameraCharacteristics(cameraId);
      Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
      flashSupported = Boolean.TRUE.equals(hasFlash);
      main.post(this::syncTorchUi);

      StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      if (map != null) {
        previewSize = chooseOptimalSize(map.getOutputSizes(ImageFormat.YUV_420_888));
      }
      configurePreviewTransform(viewWidth, viewHeight);

      imageReader = ImageReader.newInstance(previewSize.getWidth(), previewSize.getHeight(), ImageFormat.YUV_420_888, 2);
      imageReader.setOnImageAvailableListener(this::onCameraFrameAvailable, bgHandler);

      manager.openCamera(cameraId, new CameraDevice.StateCallback() {
        @Override public void onOpened(CameraDevice camera) {
          if (!resumed || isFinishing()) {
            camera.close();
            return;
          }
          cameraDevice = camera;
          startPreviewSession();
        }
        @Override public void onDisconnected(CameraDevice camera) {
          camera.close();
          if (cameraDevice == camera) cameraDevice = null;
        }
        @Override public void onError(CameraDevice camera, int error) {
          camera.close();
          if (cameraDevice == camera) cameraDevice = null;
          showFallback("相机初始化异常，仍可直接从相册识别二维码图片。", false);
        }
      }, bgHandler);
    } catch (CameraAccessException | SecurityException | IllegalArgumentException unavailable) {
      showFallback("无法打开相机，仍可直接从相册识别二维码图片。", false);
    }
  }

  private String selectCameraId(CameraManager manager) throws CameraAccessException {
    String fallback = null;
    for (String id : manager.getCameraIdList()) {
      CameraCharacteristics c = manager.getCameraCharacteristics(id);
      Integer facing = c.get(CameraCharacteristics.LENS_FACING);
      if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
      if (fallback == null) fallback = id;
    }
    return fallback;
  }

  private static Size chooseOptimalSize(Size[] choices) {
    if (choices == null || choices.length == 0) return new Size(1280, 720);
    Size best = choices[0];
    int bestScore = Integer.MAX_VALUE;
    for (Size s : choices) {
      int w = s.getWidth(), h = s.getHeight();
      if (w < 640 || h < 480 || w > 1920 || h > 1440) continue;
      int score = Math.abs(w - 1280) + Math.abs(h - 720);
      if (score < bestScore) {
        bestScore = score;
        best = s;
      }
    }
    return best;
  }

  private void configurePreviewTransform(int viewW, int viewH) {
    if (previewView == null || viewW <= 0 || viewH <= 0 || previewSize == null) return;
    // Sensor delivers landscape buffers on portrait phones; center-crop so preview never looks stretched.
    float bufW = previewSize.getHeight();
    float bufH = previewSize.getWidth();
    float scaleX = viewW / bufW;
    float scaleY = viewH / bufH;
    float scale = Math.max(scaleX, scaleY);
    Matrix m = new Matrix();
    float scaledW = bufW * scale;
    float scaledH = bufH * scale;
    m.setScale(scaledW / viewW, scaledH / viewH, viewW * 0.5f, viewH * 0.5f);
    main.post(() -> {
      if (previewView != null) previewView.setTransform(m);
    });
  }

  private void startPreviewSession() {
    if (cameraDevice == null || imageReader == null || previewView == null) return;
    SurfaceTexture texture = previewView.getSurfaceTexture();
    if (texture == null) return;
    texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
    Surface previewSurface = new Surface(texture);
    Surface readerSurface = imageReader.getSurface();
    try {
      previewBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
      previewBuilder.addTarget(previewSurface);
      previewBuilder.addTarget(readerSurface);
      previewBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
      previewBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
      if (torchOn && flashSupported) {
        previewBuilder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
      }
      cameraDevice.createCaptureSession(Arrays.asList(previewSurface, readerSurface),
          new CameraCaptureSession.StateCallback() {
            @Override public void onConfigured(CameraCaptureSession session) {
              if (cameraDevice == null || !resumed) return;
              captureSession = session;
              try {
                captureSession.setRepeatingRequest(previewBuilder.build(), null, bgHandler);
              } catch (CameraAccessException | IllegalStateException ignored) {}
            }
            @Override public void onConfigureFailed(CameraCaptureSession session) {
              showFallback("相机预览启动失败，仍可直接从相册识别二维码。", false);
            }
          }, bgHandler);
    } catch (CameraAccessException | IllegalStateException ignored) {
      showFallback("相机预览启动失败，仍可直接从相册识别二维码。", false);
    }
  }

  private void onCameraFrameAvailable(ImageReader reader) {
    Image image = null;
    try {
      image = reader.acquireLatestImage();
      if (image == null || delivered.get()) return;
      long now = SystemClock.elapsedRealtime();
      if (now - lastDecodeMono < DECODE_INTERVAL_MS) return;
      lastDecodeMono = now;

      int width = image.getWidth();
      int height = image.getHeight();
      Image.Plane yPlane = image.getPlanes()[0];
      ByteBuffer buf = yPlane.getBuffer();
      int rowStride = yPlane.getRowStride();
      int pixelStride = yPlane.getPixelStride();
      int needed = width * height;
      if (yScratch == null || yScratch.length != needed) yScratch = new byte[needed];
      if (pixelStride == 1 && rowStride == width) {
        buf.get(yScratch, 0, needed);
      } else {
        int dst = 0;
        for (int row = 0; row < height; row++) {
          int rowStart = row * rowStride;
          for (int col = 0; col < width; col++) {
            yScratch[dst++] = buf.get(rowStart + col * pixelStride);
          }
        }
      }

      // Crop generous central viewfinder window (72% square) for fast lock, with inverted fallback for dark-mode QRs.
      int side = Math.min(width, height) * 72 / 100;
      int left = Math.max(0, (width - side) / 2);
      int top = Math.max(0, (height - side) / 2);
      PlanarYUVLuminanceSource crop = new PlanarYUVLuminanceSource(yScratch, width, height, left, top, side, side, false);
      String found = tryDecodeSource(qrReader, crop);
      if (found == null && (frameCounter & 1) == 1) {
        found = tryDecodeSource(qrReader, crop.invert());
      }
      if (found == null && (frameCounter % 4) == 2) {
        // Alternate full-frame rotated 90 degrees to handle vertical 1D barcodes & edge QRs.
        if (rotScratch == null || rotScratch.length != needed) rotScratch = new byte[needed];
        for (int y = 0; y < height; y++) {
          int yRow = y * width;
          int dstCol = height - 1 - y;
          for (int x = 0; x < width; x++) {
            rotScratch[x * height + dstCol] = yScratch[yRow + x];
          }
        }
        PlanarYUVLuminanceSource rot = new PlanarYUVLuminanceSource(rotScratch, height, width, 0, 0, height, width, false);
        found = tryDecodeSource(qrReader, rot);
      }
      frameCounter++;
      if (found != null) {
        deliverScanResult(found);
      }
    } catch (RuntimeException ignored) {
    } finally {
      if (image != null) {
        try { image.close(); } catch (RuntimeException ignored) {}
      }
    }
  }

  private void closeCamera() {
    torchOn = false;
    if (captureSession != null) {
      try { captureSession.close(); } catch (RuntimeException ignored) {}
      captureSession = null;
    }
    if (cameraDevice != null) {
      try { cameraDevice.close(); } catch (RuntimeException ignored) {}
      cameraDevice = null;
    }
    if (imageReader != null) {
      try { imageReader.close(); } catch (RuntimeException ignored) {}
      imageReader = null;
    }
    previewBuilder = null;
  }

  /** Fullscreen dark scrim with precision rounded viewfinder cutout and smooth cobalt optical scan beam. */
  private static final class ScanOverlayView extends View {
    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frameRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final RectF glowRect = new RectF();
    private final float d;
    private float laserFrac = 0.15f;
    private boolean laserActive = true;
    private android.animation.ValueAnimator anim;

    ScanOverlayView(Context c) {
      super(c);
      d = c.getResources().getDisplayMetrics().density;
      setLayerType(LAYER_TYPE_SOFTWARE, null);
      scrimPaint.setColor(0x9a06080e);
      scrimPaint.setStyle(Paint.Style.FILL);
      clearPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
      frameRimPaint.setStyle(Paint.Style.STROKE);
      frameRimPaint.setStrokeWidth(Math.max(1f, 0.85f * d));
      frameRimPaint.setColor(0x3affffff);
      cornerPaint.setStyle(Paint.Style.STROKE);
      cornerPaint.setStrokeWidth(3.2f * d);
      cornerPaint.setStrokeCap(Paint.Cap.ROUND);
      cornerPaint.setStrokeJoin(Paint.Join.ROUND);
      cornerPaint.setColor(0xff7ec0ff);
      laserCorePaint.setStyle(Paint.Style.STROKE);
      laserCorePaint.setStrokeWidth(2.0f * d);
      laserCorePaint.setStrokeCap(Paint.Cap.ROUND);
      laserGlowPaint.setStyle(Paint.Style.FILL);
    }

    void setLaserActive(boolean active) {
      laserActive = active;
      syncAnim();
      invalidate();
    }

    private void syncAnim() {
      if (laserActive && isAttachedToWindow() && ReferenceUi.animationsEnabled()) {
        if (anim != null && anim.isRunning()) return;
        anim = android.animation.ValueAnimator.ofFloat(0.06f, 0.94f);
        anim.setDuration(2200L);
        anim.setRepeatMode(android.animation.ValueAnimator.RESTART);
        anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        anim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        anim.addUpdateListener(v -> {
          laserFrac = (float) v.getAnimatedValue();
          invalidate();
        });
        anim.start();
      } else if (anim != null) {
        anim.cancel();
        anim = null;
      }
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); syncAnim(); }
    @Override protected void onDetachedFromWindow() {
      if (anim != null) { anim.cancel(); anim = null; }
      super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
      float w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return;
      float size = Math.min(w * 0.68f, 252f * d);
      float cx = w * 0.5f;
      float cy = h * 0.44f;
      box.set(cx - size * 0.5f, cy - size * 0.5f, cx + size * 0.5f, cy + size * 0.5f);
      float r = 20f * d;

      canvas.drawRect(0, 0, w, h, scrimPaint);
      canvas.drawRoundRect(box, r, r, clearPaint);
      canvas.drawRoundRect(box, r, r, frameRimPaint);

      // Draw 4 precision rounded viewfinder corner accents
      float arm = 24f * d;
      float cr = 18f * d;
      // Top-left
      canvas.drawLine(box.left, box.top + cr, box.left, box.top + arm, cornerPaint);
      canvas.drawLine(box.left + cr, box.top, box.left + arm, box.top, cornerPaint);
      canvas.drawArc(box.left, box.top, box.left + cr * 2f, box.top + cr * 2f, 180f, 90f, false, cornerPaint);
      // Top-right
      canvas.drawLine(box.right - arm, box.top, box.right - cr, box.top, cornerPaint);
      canvas.drawLine(box.right, box.top + cr, box.right, box.top + arm, cornerPaint);
      canvas.drawArc(box.right - cr * 2f, box.top, box.right, box.top + cr * 2f, 270f, 90f, false, cornerPaint);
      // Bottom-right
      canvas.drawLine(box.right, box.bottom - arm, box.right, box.bottom - cr, cornerPaint);
      canvas.drawLine(box.right - arm, box.bottom, box.right - cr, box.bottom, cornerPaint);
      canvas.drawArc(box.right - cr * 2f, box.bottom - cr * 2f, box.right, box.bottom, 0f, 90f, false, cornerPaint);
      // Bottom-left
      canvas.drawLine(box.left + cr, box.bottom, box.left + arm, box.bottom, cornerPaint);
      canvas.drawLine(box.left, box.bottom - arm, box.left, box.bottom - cr, cornerPaint);
      canvas.drawArc(box.left, box.bottom - cr * 2f, box.left + cr * 2f, box.bottom, 90f, 90f, false, cornerPaint);

      if (laserActive) {
        float ly = box.top + size * laserFrac;
        float trailH = Math.min(34f * d, ly - box.top);
        if (trailH > 2f) {
          glowRect.set(box.left + 12f * d, ly - trailH, box.right - 12f * d, ly);
          laserGlowPaint.setShader(new LinearGradient(0, ly - trailH, 0, ly,
              0x004da3ff, 0x444da3ff, Shader.TileMode.CLAMP));
          canvas.drawRect(glowRect, laserGlowPaint);
          laserGlowPaint.setShader(null);
        }
        laserCorePaint.setShader(new LinearGradient(box.left + 10f * d, ly, box.right - 10f * d, ly,
            new int[]{0x004da3ff, 0xff84c5ff, 0xffffffff, 0xff84c5ff, 0x004da3ff},
            new float[]{0f, 0.22f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawLine(box.left + 12f * d, ly, box.right - 12f * d, ly, laserCorePaint);
        laserCorePaint.setShader(null);
      }
    }
  }
}
