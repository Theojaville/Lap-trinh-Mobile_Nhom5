package com.prosumerchat.app.media.image;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;

import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.media.file.FileValidator;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * Nén ảnh phía Client theo chuẩn SRS FR-05.01:
 * - Chế độ Tiêu chuẩn (Mặc định): Resize cạnh dài tối đa 1600px, nén WebP chất lượng 80%.
 * - Chế độ Ảnh gốc (HD): Giữ nguyên độ phân giải gốc (vẫn xoay đúng EXIF & chống OOM).
 * - Tương thích minSdk 25 -> targetSdk 37: dùng WEBP_LOSSY (API 30+) hoặc WEBP (API 25-29).
 * - Sinh micro-thumbnail inline <= 2KB (thumbnailBase64) để hiển thị preview tức thì không nhấp nháy.
 */
public final class ImageCompressor {
    public static final int MAX_STANDARD_LONG_EDGE_PX = 1600;
    public static final long MAX_HD_DECODE_PIXELS = 24_000_000L; // ~24 MP (~96 MB RAM)
    public static final int STANDARD_WEBP_QUALITY = 80;
    public static final int HD_WEBP_QUALITY = 95;
    public static final int AVATAR_SIZE_PX = 512;
    public static final int AVATAR_WEBP_QUALITY = 85;
    public static final int MICRO_THUMB_MAX_EDGE_PX = 40;
    public static final int MICRO_THUMB_MAX_BASE64_BYTES = 2048;

    public static final class CompressedImageResult {
        @NonNull
        public final File outputFile;
        @NonNull
        public final String thumbnailBase64;
        public final int width;
        public final int height;
        public final long fileSize;

        public CompressedImageResult(@NonNull File outputFile,
                                     @NonNull String thumbnailBase64,
                                     int width,
                                     int height,
                                     long fileSize) {
            this.outputFile = outputFile;
            this.thumbnailBase64 = thumbnailBase64;
            this.width = width;
            this.height = height;
            this.fileSize = fileSize;
        }
    }

    public static final class Dimensions {
        public final int width;
        public final int height;

        public Dimensions(int width, int height) {
            this.width = width;
            this.height = height;
        }
    }

    private ImageCompressor() {
    }

    /**
     * Chọn CompressFormat tương thích từ API 25 đến API 37 (SRS FR-05.01 mục 2).
     */
    @NonNull
    @android.annotation.SuppressLint("NewApi") // đã kiểm tra qua tham số sdkInt
    @SuppressWarnings("deprecation")
    public static Bitmap.CompressFormat selectWebpFormat(int sdkInt) {
        return sdkInt >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSY
                : Bitmap.CompressFormat.WEBP;
    }

    /**
     * Tính kích thước mới giữ đúng tỷ lệ với cạnh dài tối đa maxLongEdge.
     */
    @NonNull
    public static Dimensions calculateTargetDimensions(int srcWidth, int srcHeight, int maxLongEdge) {
        if (srcWidth <= 0 || srcHeight <= 0 || maxLongEdge <= 0) {
            return new Dimensions(Math.max(1, srcWidth), Math.max(1, srcHeight));
        }
        int longest = Math.max(srcWidth, srcHeight);
        if (longest <= maxLongEdge) {
            return new Dimensions(srcWidth, srcHeight);
        }
        double scale = (double) maxLongEdge / (double) longest;
        int targetW = Math.max(1, (int) Math.round(srcWidth * scale));
        int targetH = Math.max(1, (int) Math.round(srcHeight * scale));
        return new Dimensions(targetW, targetH);
    }

    /**
     * Tính inSampleSize là lũy thừa của 2 để tránh OOM khi decode ảnh độ phân giải cao.
     */
    public static int calculateInSampleSize(int rawWidth, int rawHeight, int reqMaxEdge) {
        int inSampleSize = 1;
        if (rawWidth <= 0 || rawHeight <= 0 || reqMaxEdge <= 0) {
            return 1;
        }
        while ((rawWidth / inSampleSize) > reqMaxEdge * 2
                || (rawHeight / inSampleSize) > reqMaxEdge * 2) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    public static int calculateInSampleSizeForMaxPixels(int rawWidth, int rawHeight, long maxPixels) {
        int inSampleSize = 1;
        if (rawWidth <= 0 || rawHeight <= 0 || maxPixels <= 0L) {
            return 1;
        }
        while (true) {
            long w = Math.max(1, rawWidth / inSampleSize);
            long h = Math.max(1, rawHeight / inSampleSize);
            if (w * h <= maxPixels) {
                break;
            }
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    @NonNull
    public static CompressedImageResult compressForChat(@NonNull Context context,
                                                        @NonNull Uri sourceUri,
                                                        boolean isHdMode) throws IOException {
        FileValidator.ValidationResult validation = FileValidator.validateImageSource(context, sourceUri);
        if (!validation.isValid) {
            throw new IOException(validation.message);
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = context.getContentResolver().openInputStream(sourceUri)) {
            if (is == null) {
                throw new IOException("Không thể đọc ảnh từ Uri: " + sourceUri);
            }
            BitmapFactory.decodeStream(is, null, bounds);
        }

        int inSampleSize = isHdMode
                ? calculateInSampleSizeForMaxPixels(bounds.outWidth, bounds.outHeight, MAX_HD_DECODE_PIXELS)
                : calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_STANDARD_LONG_EDGE_PX);

        Bitmap oriented = decodeAndOrientWithOomRetry(context, sourceUri, inSampleSize);

        Bitmap finalBitmap = oriented;
        if (!isHdMode) {
            Dimensions target = calculateTargetDimensions(
                    oriented.getWidth(),
                    oriented.getHeight(),
                    MAX_STANDARD_LONG_EDGE_PX
            );
            if (target.width != oriented.getWidth() || target.height != oriented.getHeight()) {
                finalBitmap = Bitmap.createScaledBitmap(oriented, target.width, target.height, true);
                if (finalBitmap != oriented) {
                    oriented.recycle();
                }
            }
        }

        File outDir = new File(context.getCacheDir(), "compressed_images");
        if (!outDir.exists() && !outDir.mkdirs()) {
            finalBitmap.recycle();
            throw new IOException("Không tạo được thư mục lưu ảnh nén");
        }
        File outFile = new File(outDir, "img_" + UUID.randomUUID() + ".webp");

        Bitmap.CompressFormat webpFormat = selectWebpFormat(Build.VERSION.SDK_INT);
        int[] qualities = isHdMode ? new int[]{95, 85, 75, 65} : new int[]{80, 70, 60};
        boolean fitsLimit = false;

        for (int quality : qualities) {
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                if (!finalBitmap.compress(webpFormat, quality, fos)) {
                    throw new IOException("Nén WebP thất bại");
                }
            }
            if (outFile.length() <= CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES) {
                fitsLimit = true;
                break;
            }
        }

        if (!fitsLimit) {
            int scaledW = Math.max(1, (int) Math.round(finalBitmap.getWidth() * 0.75));
            int scaledH = Math.max(1, (int) Math.round(finalBitmap.getHeight() * 0.75));
            Bitmap smaller = Bitmap.createScaledBitmap(finalBitmap, scaledW, scaledH, true);
            if (smaller != finalBitmap) {
                finalBitmap.recycle();
                finalBitmap = smaller;
            }
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                if (!finalBitmap.compress(webpFormat, 75, fos)) {
                    throw new IOException("Nén WebP thất bại");
                }
            }
            if (outFile.length() > CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES) {
                finalBitmap.recycle();
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
                throw new IOException("Ảnh sau nén vẫn vượt quá giới hạn 10 MB");
            }
        }

        String microThumbBase64 = createMicroThumbnailBase64(finalBitmap);
        int finalW = finalBitmap.getWidth();
        int finalH = finalBitmap.getHeight();
        finalBitmap.recycle();

        return new CompressedImageResult(
                outFile,
                microThumbBase64,
                finalW,
                finalH,
                outFile.length()
        );
    }

    @NonNull
    public static Bitmap decodeAndCropSquareAvatar(@NonNull Context context,
                                                   @NonNull Uri sourceUri) throws IOException {
        FileValidator.ValidationResult validation = FileValidator.validateImageSource(context, sourceUri);
        if (!validation.isValid) {
            throw new IOException(validation.message);
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = context.getContentResolver().openInputStream(sourceUri)) {
            if (is == null) {
                throw new IOException("Không thể mở ảnh đại diện");
            }
            BitmapFactory.decodeStream(is, null, bounds);
        }
        int sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, AVATAR_SIZE_PX * 2);
        Bitmap oriented = decodeAndOrientWithOomRetry(context, sourceUri, sample);
        int size = Math.min(oriented.getWidth(), oriented.getHeight());
        int x = Math.max(0, (oriented.getWidth() - size) / 2);
        int y = Math.max(0, (oriented.getHeight() - size) / 2);
        Bitmap square = Bitmap.createBitmap(oriented, x, y, size, size);
        if (square != oriented) {
            oriented.recycle();
        }
        return square;
    }

    @NonNull
    private static Bitmap decodeAndOrientWithOomRetry(@NonNull Context context,
                                                      @NonNull Uri sourceUri,
                                                      int initialSampleSize) throws IOException {
        int sample = Math.max(1, initialSampleSize);
        for (int attempt = 0; attempt < 2; attempt++) {
            Bitmap decoded = null;
            try {
                BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
                decodeOpts.inSampleSize = sample;
                decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                try (InputStream is = context.getContentResolver().openInputStream(sourceUri)) {
                    if (is == null) {
                        throw new IOException("Không thể mở ảnh để giải mã");
                    }
                    decoded = BitmapFactory.decodeStream(is, null, decodeOpts);
                }
                if (decoded == null) {
                    throw new IOException("Tệp không phải hình ảnh hợp lệ");
                }
                Bitmap oriented = applyExifOrientation(context, sourceUri, decoded);
                if (oriented != decoded) {
                    decoded.recycle();
                }
                return oriented;
            } catch (OutOfMemoryError oom) {
                if (decoded != null && !decoded.isRecycled()) {
                    decoded.recycle();
                }
                System.gc();
                sample *= 2;
            }
        }
        throw new IOException("Ảnh quá lớn so với bộ nhớ khả dụng");
    }

    /**
     * Nén avatar đã cắt vuông (1:1) thành WebP 512x512 cho Dev A upload Cloudinary avatars/{uid}.
     */
    @NonNull
    public static File compressAvatarSquare(@NonNull Context context,
                                            @NonNull Bitmap squareBitmap) throws IOException {
        Bitmap scaled = squareBitmap;
        if (squareBitmap.getWidth() != AVATAR_SIZE_PX || squareBitmap.getHeight() != AVATAR_SIZE_PX) {
            scaled = Bitmap.createScaledBitmap(squareBitmap, AVATAR_SIZE_PX, AVATAR_SIZE_PX, true);
        }
        File outDir = new File(context.getCacheDir(), "avatar_uploads");
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("Không tạo được thư mục tạm avatar");
        }
        File outFile = new File(outDir, "avatar_" + System.currentTimeMillis() + ".webp");
        Bitmap.CompressFormat webpFormat = selectWebpFormat(Build.VERSION.SDK_INT);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            scaled.compress(webpFormat, AVATAR_WEBP_QUALITY, fos);
        } finally {
            if (scaled != squareBitmap) {
                scaled.recycle();
            }
        }
        return outFile;
    }

    /**
     * Sinh micro-thumbnail inline <= 2KB (2048 bytes Base64) theo SRS FR-05.01 mục 3.
     */
    @NonNull
    public static String createMicroThumbnailBase64(@NonNull Bitmap source) {
        Dimensions dims = calculateTargetDimensions(
                source.getWidth(),
                source.getHeight(),
                MICRO_THUMB_MAX_EDGE_PX
        );
        Bitmap thumb = Bitmap.createScaledBitmap(source, dims.width, dims.height, true);
        try {
            Bitmap.CompressFormat format = selectWebpFormat(Build.VERSION.SDK_INT);
            int[] qualities = new int[]{60, 40, 25, 10};
            String bestBase64 = "";
            for (int q : qualities) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                thumb.compress(format, q, baos);
                String encoded = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                bestBase64 = encoded;
                if (encoded.length() <= MICRO_THUMB_MAX_BASE64_BYTES) {
                    return encoded;
                }
            }
            return bestBase64.length() > MICRO_THUMB_MAX_BASE64_BYTES
                    ? bestBase64.substring(0, MICRO_THUMB_MAX_BASE64_BYTES)
                    : bestBase64;
        } finally {
            if (thumb != source) {
                thumb.recycle();
            }
        }
    }

    @Nullable
    public static Bitmap decodeMicroThumbnail(@Nullable String base64) {
        if (base64 == null || base64.isEmpty()) {
            return null;
        }
        try {
            byte[] bytes = Base64.decode(base64, Base64.NO_WRAP);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @NonNull
    private static Bitmap applyExifOrientation(@NonNull Context context,
                                               @NonNull Uri uri,
                                               @NonNull Bitmap bitmap) {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                return bitmap;
            }
            ExifInterface exif = new ExifInterface(is);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
            );
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270f);
                    break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    matrix.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    matrix.postScale(1f, -1f);
                    break;
                default:
                    return bitmap;
            }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        } catch (IOException e) {
            return bitmap;
        }
    }
}
