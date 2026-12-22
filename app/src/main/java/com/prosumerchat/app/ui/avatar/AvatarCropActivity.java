package com.prosumerchat.app.ui.avatar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.exifinterface.media.ExifInterface;

import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityAvatarCropBinding;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.ui.hub.DevDHubActivity;
import com.prosumerchat.app.util.AppExecutors;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Màn hình cắt tròn & xoay 90° ảnh đại diện (Đợt 8).
 * - Khi mở bằng {@link #createCropIntent(Context, Uri)}: trả về RESULT_OK + {@link #EXTRA_CROPPED_URI} (512x512).
 * - Khi mở không có EXTRA_SOURCE_URI (DevDHubActivity): giữ chế độ chọn và upload demo.
 */
public class AvatarCropActivity extends AppCompatActivity {

    public static final String EXTRA_UID = "extra_uid";
    public static final String EXTRA_AVATAR_URL = "extra_avatar_url";
    public static final String EXTRA_SOURCE_URI = "extra_source_uri";
    public static final String EXTRA_CROPPED_URI = "extra_cropped_uri";

    private static final String STATE_OFFSET_X = "state_offset_x";
    private static final String STATE_OFFSET_Y = "state_offset_y";
    private static final String STATE_ZOOM = "state_zoom";
    private static final String STATE_ROTATION = "state_rotation";
    private static final int MAX_DECODE_DIMENSION = 2048;

    private ActivityAvatarCropBinding binding;
    private AvatarUploadManager avatarUploadManager;
    @Nullable
    private Bitmap loadedBitmap;
    private String uid;
    private boolean cropOnlyMode = false;

    private float offsetX = 0f;
    private float offsetY = 0f;
    private float zoomMultiplier = 1.0f;
    private int rotationDeg = 0;

    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private boolean isDragging = false;
    private ScaleGestureDetector scaleDetector;

    @NonNull
    public static Intent createCropIntent(@NonNull Context context, @NonNull Uri sourceUri) {
        Intent intent = new Intent(context, AvatarCropActivity.class);
        intent.putExtra(EXTRA_SOURCE_URI, sourceUri);
        return intent;
    }

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null) {
                            resetTransformState();
                            loadSelectedBitmap(uri);
                        }
                    }
            );

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAvatarCropBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (savedInstanceState != null) {
            offsetX = savedInstanceState.getFloat(STATE_OFFSET_X, 0f);
            offsetY = savedInstanceState.getFloat(STATE_OFFSET_Y, 0f);
            zoomMultiplier = savedInstanceState.getFloat(STATE_ZOOM, 1.0f);
            rotationDeg = CropTransformPolicy.normalizeRotation(
                    savedInstanceState.getInt(STATE_ROTATION, 0));
        }

        Uri sourceUri = getIntent().getParcelableExtra(EXTRA_SOURCE_URI);
        cropOnlyMode = sourceUri != null;

        uid = getIntent().getStringExtra(EXTRA_UID);
        if (uid == null || uid.isEmpty()) {
            uid = DevDHubActivity.DEMO_UID;
        }

        avatarUploadManager = new AvatarUploadManager(this);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        if (cropOnlyMode) {
            binding.layoutCropConfirmActions.setVisibility(View.VISIBLE);
            binding.layoutLegacyUploadActions.setVisibility(View.GONE);
            binding.tvAvatarUploadResult.setVisibility(View.GONE);
        } else {
            binding.layoutCropConfirmActions.setVisibility(View.GONE);
            binding.layoutLegacyUploadActions.setVisibility(View.VISIBLE);
        }

        setupGestureInteractions();

        binding.btnRotate90.setOnClickListener(v -> {
            if (loadedBitmap == null) return;
            rotationDeg = CropTransformPolicy.rotate90(rotationDeg);
            applyMatrixTransform();
        });

        binding.btnResetCrop.setOnClickListener(v -> {
            if (loadedBitmap == null) return;
            resetTransformState();
            applyMatrixTransform();
        });

        binding.btnCancelCrop.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        binding.btnConfirmCrop.setOnClickListener(v -> confirmAndReturnCroppedUri());

        binding.btnPickAvatar.setOnClickListener(v ->
                pickAvatarLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build())
        );

        binding.btnCropAndUploadAvatar.setOnClickListener(v -> cropAndUpload());

        binding.cropContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (loadedBitmap != null) {
                applyMatrixTransform();
            }
        });

        if (sourceUri != null) {
            loadSelectedBitmap(sourceUri);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putFloat(STATE_OFFSET_X, offsetX);
        outState.putFloat(STATE_OFFSET_Y, offsetY);
        outState.putFloat(STATE_ZOOM, zoomMultiplier);
        outState.putInt(STATE_ROTATION, rotationDeg);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupGestureInteractions() {
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                if (loadedBitmap == null) return false;
                zoomMultiplier = CropTransformPolicy.clampZoomMultiplier(
                        zoomMultiplier * detector.getScaleFactor());
                applyMatrixTransform();
                return true;
            }
        });

        binding.cropContainer.setOnTouchListener((v, event) -> {
            if (loadedBitmap == null) {
                return false;
            }
            scaleDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    isDragging = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!scaleDetector.isInProgress() && isDragging && event.getPointerCount() == 1) {
                        float dx = event.getX() - lastTouchX;
                        float dy = event.getY() - lastTouchY;
                        offsetX += dx;
                        offsetY += dy;
                        lastTouchX = event.getX();
                        lastTouchY = event.getY();
                        applyMatrixTransform();
                    } else {
                        lastTouchX = event.getX();
                        lastTouchY = event.getY();
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    break;
            }
            return true;
        });
    }

    private void resetTransformState() {
        offsetX = 0f;
        offsetY = 0f;
        zoomMultiplier = 1.0f;
        rotationDeg = 0;
    }

    private void applyMatrixTransform() {
        if (binding == null || loadedBitmap == null) {
            return;
        }
        int viewW = binding.ivAvatarSource.getWidth();
        int viewH = binding.ivAvatarSource.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        RectF cropRect = binding.cropOverlay.getCropRect();
        float cropSide = cropRect.width();
        if (cropSide <= 0f) {
            return;
        }

        float bmpW = loadedBitmap.getWidth();
        float bmpH = loadedBitmap.getHeight();
        float minScale = CropTransformPolicy.computeMinScale(bmpW, bmpH, cropSide, rotationDeg);
        zoomMultiplier = CropTransformPolicy.clampZoomMultiplier(zoomMultiplier);
        float scale = minScale * zoomMultiplier;

        float[] clamped = CropTransformPolicy.clampOffset(
                offsetX, offsetY, bmpW, bmpH, rotationDeg, scale, cropSide);
        offsetX = clamped[0];
        offsetY = clamped[1];

        Matrix matrix = new Matrix();
        matrix.postTranslate(-bmpW / 2f, -bmpH / 2f);
        matrix.postRotate(rotationDeg);
        matrix.postScale(scale, scale);
        matrix.postTranslate(cropRect.centerX() + offsetX, cropRect.centerY() + offsetY);
        binding.ivAvatarSource.setImageMatrix(matrix);
    }

    private void loadSelectedBitmap(@NonNull Uri uri) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            Bitmap decoded = decodeExifAwareSampledBitmap(uri);
            runOnUiThread(() -> {
                if (binding == null) {
                    return;
                }
                if (decoded != null) {
                    loadedBitmap = decoded;
                    binding.ivAvatarSource.setImageBitmap(decoded);
                    binding.btnConfirmCrop.setEnabled(true);
                    binding.btnCropAndUploadAvatar.setEnabled(true);
                    binding.ivAvatarSource.post(this::applyMatrixTransform);
                } else {
                    Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
                    if (cropOnlyMode) {
                        finish();
                    }
                }
            });
        });
    }

    @Nullable
    private Bitmap decodeExifAwareSampledBitmap(@NonNull Uri uri) {
        try {
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream exifIn = getContentResolver().openInputStream(uri)) {
                if (exifIn != null) {
                    ExifInterface exif = new ExifInterface(exifIn);
                    exifOrientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Exception ignored) {
            }

            BitmapFactory.Options boundsOpts = new BitmapFactory.Options();
            boundsOpts.inJustDecodeBounds = true;
            try (InputStream is1 = getContentResolver().openInputStream(uri)) {
                if (is1 == null) return null;
                BitmapFactory.decodeStream(is1, null, boundsOpts);
            }

            int sampleSize = 1;
            int maxDim = Math.max(boundsOpts.outWidth, boundsOpts.outHeight);
            while (maxDim / sampleSize > MAX_DECODE_DIMENSION) {
                sampleSize *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sampleSize;
            Bitmap raw;
            try (InputStream is2 = getContentResolver().openInputStream(uri)) {
                if (is2 == null) return null;
                raw = BitmapFactory.decodeStream(is2, null, decodeOpts);
            }
            if (raw == null) {
                return null;
            }

            int exifDegrees = 0;
            if (exifOrientation == ExifInterface.ORIENTATION_ROTATE_90) exifDegrees = 90;
            else if (exifOrientation == ExifInterface.ORIENTATION_ROTATE_180) exifDegrees = 180;
            else if (exifOrientation == ExifInterface.ORIENTATION_ROTATE_270) exifDegrees = 270;

            if (exifDegrees == 0) {
                return raw;
            }
            Matrix m = new Matrix();
            m.postRotate(exifDegrees);
            Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            if (rotated != raw) {
                raw.recycle();
            }
            return rotated;
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private Bitmap renderCroppedAvatar512() {
        if (loadedBitmap == null || binding == null) {
            return null;
        }
        RectF cropRect = binding.cropOverlay.getCropRect();
        float cropSide = cropRect.width();
        if (cropSide <= 0f) {
            return null;
        }

        Bitmap rotatedBmp = loadedBitmap;
        if (rotationDeg != 0) {
            Matrix rotMatrix = new Matrix();
            rotMatrix.postRotate(rotationDeg);
            rotatedBmp = Bitmap.createBitmap(
                    loadedBitmap, 0, 0, loadedBitmap.getWidth(), loadedBitmap.getHeight(), rotMatrix, true);
        }

        float minScale = CropTransformPolicy.computeMinScale(
                loadedBitmap.getWidth(), loadedBitmap.getHeight(), cropSide, rotationDeg);
        float scale = minScale * zoomMultiplier;
        float[] rect = CropTransformPolicy.computeCropRectInRotatedImage(
                rotatedBmp.getWidth(), rotatedBmp.getHeight(), scale, offsetX, offsetY, cropSide);

        int left = Math.max(0, Math.min(rotatedBmp.getWidth() - 1, Math.round(rect[0])));
        int top = Math.max(0, Math.min(rotatedBmp.getHeight() - 1, Math.round(rect[1])));
        int size = Math.max(1, Math.min(
                Math.min(rotatedBmp.getWidth() - left, rotatedBmp.getHeight() - top),
                Math.round(rect[2])));

        Bitmap cropped = Bitmap.createBitmap(rotatedBmp, left, top, size, size);
        // createBitmap/createScaledBitmap có thể trả lại CHÍNH ảnh nguồn (vùng cắt = cả ảnh, hoặc đã đúng 512px):
        // chỉ giải phóng ảnh tạm khác với ảnh đang dùng, không bao giờ giải phóng loadedBitmap đang hiện trên màn.
        Bitmap scaled = cropped.getWidth() == CropTransformPolicy.OUTPUT_AVATAR_SIZE_PX
                ? cropped
                : Bitmap.createScaledBitmap(
                        cropped,
                        CropTransformPolicy.OUTPUT_AVATAR_SIZE_PX,
                        CropTransformPolicy.OUTPUT_AVATAR_SIZE_PX,
                        true);
        if (cropped != scaled && cropped != loadedBitmap) {
            cropped.recycle();
        }
        if (rotatedBmp != loadedBitmap && rotatedBmp != cropped && rotatedBmp != scaled) {
            rotatedBmp.recycle();
        }
        if (scaled == loadedBitmap) {
            // Ảnh trả về sẽ bị giải phóng sau khi ghi file -> đưa bản sao để không đụng ảnh đang hiển thị
            scaled = loadedBitmap.copy(loadedBitmap.getConfig() != null ? loadedBitmap.getConfig() : Bitmap.Config.ARGB_8888, false);
        }
        return scaled;
    }

    private void confirmAndReturnCroppedUri() {
        if (loadedBitmap == null) {
            return;
        }
        binding.btnConfirmCrop.setEnabled(false);
        binding.progressAvatarUpload.setVisibility(View.VISIBLE);
        AppExecutors.getInstance().diskIO().execute(() -> {
            Bitmap out = renderCroppedAvatar512();
            Uri outUri = null;
            if (out != null) {
                File outFile = new File(getCacheDir(), "cropped_avatar_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    out.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                    outUri = Uri.fromFile(outFile);
                } catch (Exception ignored) {
                } finally {
                    out.recycle();
                }
            }
            Uri finalUri = outUri;
            runOnUiThread(() -> {
                if (binding != null) {
                    binding.progressAvatarUpload.setVisibility(View.GONE);
                    binding.btnConfirmCrop.setEnabled(true);
                }
                if (finalUri != null) {
                    Intent result = new Intent();
                    result.putExtra(EXTRA_CROPPED_URI, finalUri);
                    setResult(RESULT_OK, result);
                    finish();
                } else {
                    Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void cropAndUpload() {
        Bitmap square = renderCroppedAvatar512();
        if (square == null) {
            return;
        }
        binding.progressAvatarUpload.setVisibility(View.VISIBLE);
        binding.progressAvatarUpload.setProgressCompat(0, false);
        binding.btnCropAndUploadAvatar.setEnabled(false);

        avatarUploadManager.uploadCroppedAvatar(uid, square, new AvatarUploadManager.AvatarUploadCallback() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> binding.progressAvatarUpload.setProgressCompat(percent, true));
            }

            @Override
            public void onSuccess(@NonNull String secureUrl, @NonNull String publicId) {
                runOnUiThread(() -> {
                    binding.progressAvatarUpload.setVisibility(View.GONE);
                    binding.btnCropAndUploadAvatar.setEnabled(true);
                    binding.tvAvatarUploadResult.setText("Upload thành công:\n" + secureUrl);

                    Intent data = new Intent();
                    data.putExtra(EXTRA_AVATAR_URL, secureUrl);
                    setResult(RESULT_OK, data);
                    Toast.makeText(AvatarCropActivity.this, "Đã cập nhật Avatar Cloudinary", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(@NonNull String errorMessage) {
                runOnUiThread(() -> {
                    binding.progressAvatarUpload.setVisibility(View.GONE);
                    binding.btnCropAndUploadAvatar.setEnabled(true);
                    binding.tvAvatarUploadResult.setText("Lỗi upload: " + errorMessage);
                });
            }
        });
    }
}
