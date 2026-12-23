package com.prosumerchat.app.ui.profile;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.snackbar.Snackbar;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityMyQrBinding;
import com.prosumerchat.app.util.AppExecutors;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * MyQrActivity — Hiển thị mã QR cá nhân (otter://user/{uid}) trên nền trắng cố định,
 * hỗ trợ Lưu ảnh vào thư viện và Chia sẻ (Đợt 11). Không hiển thị UID thô.
 */
public class MyQrActivity extends AppCompatActivity {

    public static final String EXTRA_UID = "extra_uid";
    public static final String EXTRA_DISPLAY_NAME = "extra_display_name";
    public static final String EXTRA_USERNAME = "extra_username";
    public static final String EXTRA_AVATAR_URL = "extra_avatar_url";

    private ActivityMyQrBinding binding;
    @Nullable
    private Bitmap qrBitmap;
    private String displayName = "";
    private String usernameHandle = "";

    @NonNull
    public static Intent createIntent(@NonNull Context context,
                                      @NonNull String uid,
                                      @Nullable String displayName,
                                      @Nullable String username,
                                      @Nullable String avatarUrl) {
        Intent intent = new Intent(context, MyQrActivity.class);
        intent.putExtra(EXTRA_UID, uid);
        intent.putExtra(EXTRA_DISPLAY_NAME, displayName);
        intent.putExtra(EXTRA_USERNAME, username);
        intent.putExtra(EXTRA_AVATAR_URL, avatarUrl);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMyQrBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootMyQr, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        String uid = getIntent().getStringExtra(EXTRA_UID);
        if (TextUtils.isEmpty(uid)) {
            finish();
            return;
        }
        String rawName = getIntent().getStringExtra(EXTRA_DISPLAY_NAME);
        String rawUser = getIntent().getStringExtra(EXTRA_USERNAME);
        String avatarUrl = getIntent().getStringExtra(EXTRA_AVATAR_URL);

        displayName = !TextUtils.isEmpty(rawName) ? rawName.trim() : getString(R.string.app_name);
        if (!TextUtils.isEmpty(rawUser)) {
            String clean = rawUser.trim();
            usernameHandle = clean.startsWith("@") ? clean : ("@" + clean);
        } else {
            usernameHandle = "";
        }

        binding.tvDisplayNameQr.setText(displayName);
        if (!TextUtils.isEmpty(usernameHandle)) {
            binding.tvUsernameQr.setText(usernameHandle);
            binding.tvUsernameQr.setVisibility(View.VISIBLE);
        } else {
            binding.tvUsernameQr.setVisibility(View.GONE);
        }

        if (!TextUtils.isEmpty(avatarUrl)) {
            Glide.with(this)
                    .load(avatarUrl)
                    .placeholder(R.drawable.ic_person_placeholder)
                    .circleCrop()
                    .into(binding.ivAvatarQr);
        }

        generateQrAsync(QrPayloadPolicy.buildPayload(uid));
        binding.btnSaveQr.setOnClickListener(v -> saveQrToGallery());
        binding.btnShareQr.setOnClickListener(v -> shareQrCard());
    }

    private void generateQrAsync(@NonNull String payload) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
                hints.put(EncodeHintType.MARGIN, 1);
                BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 512, 512, hints);
                int w = matrix.getWidth();
                int h = matrix.getHeight();
                int[] pixels = new int[w * h];
                for (int y = 0; y < h; y++) {
                    int offset = y * w;
                    for (int x = 0; x < w; x++) {
                        pixels[offset + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
                    }
                }
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.setPixels(pixels, 0, w, 0, 0, w, h);
                runOnUiThread(() -> {
                    qrBitmap = bmp;
                    if (binding != null) {
                        binding.ivQrBitmap.setImageBitmap(bmp);
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    private void saveQrToGallery() {
        Bitmap bmp = qrBitmap;
        if (bmp == null || binding == null) {
            return;
        }
        AppExecutors.getInstance().diskIO().execute(() -> {
            boolean saved = false;
            String fileName = "otter_qr_" + System.currentTimeMillis() + ".png";
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/ProsumerChat");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                saved = bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                            }
                        }
                    }
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "ProsumerChat");
                    if (!dir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                    }
                    File out = new File(dir, fileName);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        saved = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    }
                }
            } catch (Exception ignored) {
            }
            boolean ok = saved;
            runOnUiThread(() -> {
                if (binding != null) {
                    Snackbar.make(binding.getRoot(),
                            ok ? R.string.qr_saved_success : R.string.error_generic,
                            Snackbar.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void shareQrCard() {
        Bitmap bmp = qrBitmap;
        if (bmp == null) {
            return;
        }
        AppExecutors.getInstance().diskIO().execute(() -> {
            Uri shareUri = null;
            try {
                File out = new File(getCacheDir(), "share_qr_" + System.currentTimeMillis() + ".png");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
                shareUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", out);
            } catch (Exception ignored) {
            }
            Uri finalUri = shareUri;
            runOnUiThread(() -> {
                if (finalUri == null) return;
                String handleText = !TextUtils.isEmpty(usernameHandle) ? usernameHandle : displayName;
                String shareBody = getString(R.string.profile_share_text_format, displayName, handleText);
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("image/png");
                intent.putExtra(Intent.EXTRA_STREAM, finalUri);
                intent.putExtra(Intent.EXTRA_TEXT, shareBody);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(intent, getString(R.string.profile_menu_share)));
            });
        });
    }
}
