package protect.card_locker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.yalantis.ucrop.UCrop;
import com.yalantis.ucrop.model.AspectRatio;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import protect.card_locker.databinding.TypedCardEditActivityBinding;
import protect.card_locker.shared.ForegroundColorHelper;

public class CardPhotoHelper {
    private static final String TAG = "CardPhotoHelper";
    private static final String TEMP_CAMERA_IMAGE_NAME = "card_photo_camera.jpg";
    private static final String TEMP_CROP_IMAGE_NAME = "card_photo_crop.png";
    private static final String STATE_PENDING_TYPE = "cardPhotoPendingType";
    private static final String STATE_SELECTED_ICON = "cardPhotoSelectedIcon";

    private final ComponentActivity activity;
    private final TypedCardEditActivityBinding binding;
    private final Runnable selectColorAction;
    private final int thumbnailPlaceholderPadding;
    private final CardKind cardKind;
    private @Nullable final LoyaltyCard existingCard;

    private final ActivityResultLauncher<Uri> cameraLauncher;
    private final ActivityResultLauncher<Intent> galleryLauncher;
    private final ActivityResultLauncher<Intent> cropperLauncher;
    private final ActivityResultLauncher<String> cameraPermissionLauncher;
    private final ActivityResultLauncher<String> storagePermissionLauncher;

    private @Nullable Bitmap thumbnail;
    private @Nullable Bitmap front;
    private @Nullable Bitmap back;
    private boolean thumbnailChanged;
    private boolean frontChanged;
    private boolean backChanged;
    private @Nullable ImageLocationType pendingType;
    private @Nullable String selectedIcon;

    public CardPhotoHelper(ComponentActivity activity, TypedCardEditActivityBinding binding,
                           @Nullable LoyaltyCard existingCard, CardKind cardKind,
                           Runnable selectColorAction) {
        this.activity = activity;
        this.binding = binding;
        this.selectColorAction = selectColorAction;
        this.cardKind = cardKind;
        this.existingCard = existingCard;
        this.thumbnailPlaceholderPadding = binding.thumbnail.getPaddingLeft();
        if (existingCard != null) {
            selectedIcon = existingCard.icon;
            thumbnail = existingCard.getImageThumbnail(activity);
            front = existingCard.getImageFront(activity);
            back = existingCard.getImageBack(activity);
        }

        cameraLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.TakePicture(), success -> {
                    if (success) {
                        startCropper(Uri.fromFile(Utils.createTempFile(activity, TEMP_CAMERA_IMAGE_NAME)),
                                pendingType);
                    }
                });
        galleryLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                        return;
                    }
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        startCropper(uri, pendingType);
                    }
                });
        cropperLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    Intent data = result.getData();
                    if (data == null) {
                        return;
                    }
                    if (result.getResultCode() == Activity.RESULT_OK) {
                        if (UCrop.getOutput(data) == null || pendingType == null) {
                            Toast.makeText(activity, R.string.generic_error_please_retry,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        Bitmap bitmap = BitmapFactory.decodeFile(
                                Utils.createTempFile(activity, TEMP_CROP_IMAGE_NAME).getAbsolutePath());
                        if (bitmap == null) {
                            Toast.makeText(activity, R.string.errorReadingImage,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        double maxSize = pendingType == ImageLocationType.icon
                                ? Utils.BITMAP_SIZE_SMALL : Utils.BITMAP_SIZE_BIG;
                        setImage(pendingType, Utils.resizeBitmap(bitmap, maxSize));
                    } else if (result.getResultCode() == UCrop.RESULT_ERROR) {
                        Throwable error = UCrop.getError(data);
                        if (error != null) {
                            Log.e(TAG, "Crop failed", error);
                        }
                    }
                });
        cameraPermissionLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted && pendingType != null) {
                        launchCamera(pendingType);
                    } else if (!granted) {
                        Toast.makeText(activity, R.string.cameraPermissionRequired,
                                Toast.LENGTH_LONG).show();
                    }
                });
        storagePermissionLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted && pendingType != null) {
                        launchGallery(pendingType);
                    } else if (!granted) {
                        Toast.makeText(activity, R.string.storageReadPermissionRequired,
                                Toast.LENGTH_LONG).show();
                    }
                });

        binding.thumbnailHolder.setOnClickListener(v -> showImageOptions(ImageLocationType.icon));
        binding.thumbnail.setOnClickListener(v -> showImageOptions(ImageLocationType.icon));
        binding.thumbnailEditIcon.setOnClickListener(v -> showImageOptions(ImageLocationType.icon));
        binding.photoEditor.frontImageHolder.setOnClickListener(
                v -> showImageOptions(ImageLocationType.front));
        binding.photoEditor.backImageHolder.setOnClickListener(
                v -> showImageOptions(ImageLocationType.back));
        binding.storeNameEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(android.text.Editable s) {
                updatePreview(ImageLocationType.icon, thumbnail);
            }
        });
        updatePreview(ImageLocationType.icon, thumbnail);
        updatePreview(ImageLocationType.front, front);
        updatePreview(ImageLocationType.back, back);
    }

    public void restoreInstanceState(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            return;
        }
        String pending = savedInstanceState.getString(STATE_PENDING_TYPE);
        if (pending != null) {
            try {
                pendingType = ImageLocationType.valueOf(pending);
            } catch (IllegalArgumentException ignored) {
                pendingType = null;
            }
        }
        if (savedInstanceState.containsKey(STATE_SELECTED_ICON)) {
            selectedIcon = savedInstanceState.getString(STATE_SELECTED_ICON);
            updatePreview(ImageLocationType.icon, thumbnail);
        }
    }

    public void onSaveInstanceState(Bundle outState) {
        if (pendingType != null) {
            outState.putString(STATE_PENDING_TYPE, pendingType.name());
        }
        if (selectedIcon != null) {
            outState.putString(STATE_SELECTED_ICON, selectedIcon);
        }
    }

    @Nullable
    public String getIcon() {
        return selectedIcon;
    }

    private void showImageOptions(ImageLocationType type) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (type == ImageLocationType.icon) {
            labels.add(activity.getString(R.string.selectColor));
            actions.add(selectColorAction);
            labels.add(activity.getString(R.string.choose_icon));
            actions.add(() -> {
                int headerColor = binding.thumbnailHolder.getCardBackgroundColor().getDefaultColor();
                CardIconPicker.show(activity, selectedIcon, headerColor, iconId -> {
                    selectedIcon = iconId;
                    thumbnail = null;
                    thumbnailChanged = true;
                    updatePreview(ImageLocationType.icon, null);
                });
            });
            if (selectedIcon != null || thumbnail != null) {
                labels.add(activity.getString(R.string.icon_letter));
                actions.add(() -> {
                    selectedIcon = null;
                    thumbnail = null;
                    thumbnailChanged = true;
                    updatePreview(ImageLocationType.icon, null);
                });
            }
        } else if (imageFor(type) != null) {
            labels.add(activity.getString(R.string.removeImage));
            actions.add(() -> setImage(type, null));
        }
        labels.add(activity.getString(R.string.takePhoto));
        actions.add(() -> requestCamera(type));
        labels.add(activity.getString(R.string.addFromImage));
        actions.add(() -> requestGallery(type));
        if (type == ImageLocationType.icon) {
            if (front != null) {
                labels.add(activity.getString(R.string.useFrontImage));
                actions.add(() -> setImage(ImageLocationType.icon,
                        Utils.resizeBitmap(front, Utils.BITMAP_SIZE_SMALL)));
            }
            if (back != null) {
                labels.add(activity.getString(R.string.useBackImage));
                actions.add(() -> setImage(ImageLocationType.icon,
                        Utils.resizeBitmap(back, Utils.BITMAP_SIZE_SMALL)));
            }
        }
        int titleRes;
        if (type == ImageLocationType.front) {
            titleRes = R.string.setFrontImage;
        } else if (type == ImageLocationType.back) {
            titleRes = R.string.setBackImage;
        } else {
            titleRes = R.string.setIcon;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(titleRes)
                .setItems(labels.toArray(new CharSequence[0]),
                        (dialog, which) -> actions.get(which).run())
                .show();
    }

    private void requestCamera(ImageLocationType type) {
        pendingType = type;
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchCamera(type);
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void requestGallery(ImageLocationType type) {
        pendingType = type;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                || ContextCompat.checkSelfPermission(activity,
                Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            launchGallery(type);
        } else {
            storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
    }

    private void launchCamera(ImageLocationType type) {
        pendingType = type;
        try {
            Uri photoUri = FileProvider.getUriForFile(activity, BuildConfig.APPLICATION_ID,
                    Utils.createTempFile(activity, TEMP_CAMERA_IMAGE_NAME));
            cameraLauncher.launch(photoUri);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            Log.e(TAG, "No activity found to take photo", e);
            Toast.makeText(activity, R.string.cameraPermissionDeniedTitle,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void launchGallery(ImageLocationType type) {
        pendingType = type;
        Intent photoPickerIntent = new Intent(Intent.ACTION_PICK);
        photoPickerIntent.setType("image/*");
        Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
        contentIntent.setType("image/*");
        Intent chooserIntent = Intent.createChooser(photoPickerIntent,
                activity.getString(R.string.addFromImage));
        chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{contentIntent});
        try {
            galleryLauncher.launch(chooserIntent);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "No activity found to pick image", e);
            Toast.makeText(activity, R.string.failedLaunchingPhotoPicker,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void startCropper(Uri sourceUri, @Nullable ImageLocationType type) {
        if (type == null) {
            Toast.makeText(activity, R.string.generic_error_please_retry, Toast.LENGTH_LONG).show();
            return;
        }
        pendingType = type;
        UCrop.Options options = new UCrop.Options();
        if (type == ImageLocationType.front) {
            options.setToolbarTitle(activity.getString(R.string.setFrontImage));
        } else if (type == ImageLocationType.back) {
            options.setToolbarTitle(activity.getString(R.string.setBackImage));
        } else {
            options.setToolbarTitle(activity.getString(R.string.setIcon));
        }

        boolean cardShapeDefault = type == ImageLocationType.icon;
        float sourceWidth = 0f;
        float sourceHeight = 0f;
        if (!cardShapeDefault) {
            Bitmap image = null;
            try (InputStream input = activity.getContentResolver().openInputStream(sourceUri)) {
                if (input != null) {
                    image = BitmapFactory.decodeStream(input);
                }
            } catch (IOException | RuntimeException e) {
                Log.d(TAG, "Failed reading crop source dimensions", e);
            }
            if (image == null) {
                cardShapeDefault = true;
            } else {
                try (InputStream input = activity.getContentResolver().openInputStream(sourceUri)) {
                    if (input != null) {
                        Bitmap rotated = Utils.rotateBitmap(image, new ExifInterface(input));
                        sourceWidth = rotated.getWidth();
                        sourceHeight = rotated.getHeight();
                    } else {
                        sourceWidth = image.getWidth();
                        sourceHeight = image.getHeight();
                    }
                } catch (IOException | RuntimeException e) {
                    sourceWidth = image.getWidth();
                    sourceHeight = image.getHeight();
                }
            }
        }
        configureCropperOptions(options, cardShapeDefault, sourceWidth, sourceHeight);

        File cropOutput = Utils.createTempFile(activity, TEMP_CROP_IMAGE_NAME);
        if (cropOutput.exists()) {
            cropOutput.delete();
        }
        Intent ucropIntent = UCrop.of(sourceUri, Uri.parse("file://" + cropOutput.getAbsolutePath()))
                .withOptions(options)
                .getIntent(activity);
        ucropIntent.setClass(activity, UCropWrapper.class);
        for (int i = 0; i < binding.toolbar.getChildCount(); i++) {
            View child = binding.toolbar.getChildAt(i);
            if (child instanceof AppCompatTextView) {
                ucropIntent.putExtra(UCropWrapper.UCROP_TOOLBAR_TYPEFACE_STYLE,
                        ((AppCompatTextView) child).getTypeface().getStyle());
                break;
            }
        }
        cropperLauncher.launch(ucropIntent);
    }

    @SuppressLint("PrivateResource")
    private void configureCropperOptions(UCrop.Options options, boolean cardShapeDefault,
                                         float sourceWidth, float sourceHeight) {
        options.setCompressionFormat(Bitmap.CompressFormat.PNG);
        options.setFreeStyleCropEnabled(true);
        options.setHideBottomControls(false);
        options.setAspectRatioOptions(cardShapeDefault ? 2 : 1,
                new AspectRatio(null, 1, 1),
                new AspectRatio(activity.getString(com.yalantis.ucrop.R.string.ucrop_label_original)
                        .toUpperCase(Locale.getDefault()), sourceWidth, sourceHeight),
                new AspectRatio(activity.getString(R.string.card).toUpperCase(Locale.getDefault()), 85.6f, 53.98f));

        int colorPrimary = MaterialColors.getColor(activity,
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(activity, R.color.md_theme_light_primary));
        int colorOnPrimary = MaterialColors.getColor(activity,
                com.google.android.material.R.attr.colorOnPrimary,
                ContextCompat.getColor(activity, R.color.md_theme_light_onPrimary));
        int colorSurface = MaterialColors.getColor(activity,
                com.google.android.material.R.attr.colorSurface,
                ContextCompat.getColor(activity, R.color.md_theme_light_surface));
        int colorOnSurface = MaterialColors.getColor(activity,
                com.google.android.material.R.attr.colorOnSurface,
                ContextCompat.getColor(activity, R.color.md_theme_light_onSurface));
        int colorBackground = MaterialColors.getColor(activity,
                android.R.attr.colorBackground,
                ContextCompat.getColor(activity, R.color.md_theme_light_surface));
        options.setToolbarColor(colorSurface);
        options.setToolbarWidgetColor(colorOnSurface);
        options.setRootViewBackgroundColor(colorBackground);
        options.setActiveControlsWidgetColor(Utils.isDarkModeEnabled(activity)
                ? colorOnPrimary : colorPrimary);
    }

    @Nullable
    private Bitmap imageFor(ImageLocationType type) {
        if (type == ImageLocationType.front) {
            return front;
        }
        if (type == ImageLocationType.back) {
            return back;
        }
        return thumbnail;
    }

    private void setImage(ImageLocationType type, @Nullable Bitmap bitmap) {
        if (type == ImageLocationType.front) {
            front = bitmap;
            frontChanged = true;
        } else if (type == ImageLocationType.back) {
            back = bitmap;
            backChanged = true;
        } else {
            if (bitmap != null) {
                selectedIcon = null;
            }
            thumbnail = bitmap;
            thumbnailChanged = true;
        }
        updatePreview(type, bitmap);
    }

    private void updatePreview(ImageLocationType type, @Nullable Bitmap bitmap) {
        ImageView view;
        if (type == ImageLocationType.front) {
            view = binding.photoEditor.frontImage;
        } else if (type == ImageLocationType.back) {
            view = binding.photoEditor.backImage;
        } else {
            view = binding.thumbnail;
        }
        if (type == ImageLocationType.icon) {
            updateIconPreview(view, bitmap);
            return;
        }
        if (bitmap != null) {
            view.setImageBitmap(bitmap);
        } else {
            view.setImageResource(R.drawable.ic_camera_white);
        }
    }

    private void updateIconPreview(ImageView view, @Nullable Bitmap bitmap) {
        int headerColor = binding.thumbnailHolder.getCardBackgroundColor().getDefaultColor();
        int foreground = ForegroundColorHelper.Companion.needsDarkForeground(headerColor) ? Color.BLACK : Color.WHITE;
        Drawable template = CardTemplates.getDrawable(activity, selectedIcon, foreground);
        if (template != null) {
            view.setPadding(thumbnailPlaceholderPadding, thumbnailPlaceholderPadding,
                    thumbnailPlaceholderPadding, thumbnailPlaceholderPadding);
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            view.setImageDrawable(template);
            return;
        }
        if (bitmap != null) {
            view.setPadding(0, 0, 0, 0);
            view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            view.setImageBitmap(bitmap);
            return;
        }
        if (cardKind == CardKind.APP && existingCard != null) {
            Bitmap appIcon = CardIconLoader.getCachedIcon(activity, existingCard);
            if (appIcon != null) {
                view.setPadding(thumbnailPlaceholderPadding, thumbnailPlaceholderPadding,
                        thumbnailPlaceholderPadding, thumbnailPlaceholderPadding);
                view.setScaleType(ImageView.ScaleType.FIT_CENTER);
                view.setImageBitmap(appIcon);
                return;
            }
            CardIconLoader.requestIcon(activity, existingCard, loaded -> {
                if (loaded != null && !activity.isFinishing()) {
                    updatePreview(ImageLocationType.icon, loaded);
                }
            });
        }
        LetterBitmap letter = Utils.generateIcon(activity,
                binding.storeNameEdit.getText().toString().trim(), headerColor);
        if (letter != null) {
            view.setPadding(0, 0, 0, 0);
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            view.setImageBitmap(letter.getLetterTile());
        } else {
            view.setPadding(thumbnailPlaceholderPadding, thumbnailPlaceholderPadding,
                    thumbnailPlaceholderPadding, thumbnailPlaceholderPadding);
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            view.setImageResource(R.drawable.ic_camera_white);
        }
    }

    public void refreshIconPreview() {
        updatePreview(ImageLocationType.icon, thumbnail);
    }

    public boolean hasPhoto() {
        return thumbnail != null || front != null || back != null;
    }

    public boolean saveIfChanged(Context context, int cardId) {
        try {
            if (thumbnailChanged) {
                Utils.saveCardImage(context, thumbnail, cardId, ImageLocationType.icon);
                thumbnailChanged = false;
            }
            if (frontChanged) {
                Utils.saveCardImage(context, front, cardId, ImageLocationType.front);
                frontChanged = false;
            }
            if (backChanged) {
                Utils.saveCardImage(context, back, cardId, ImageLocationType.back);
                backChanged = false;
            }
            return true;
        } catch (FileNotFoundException e) {
            return false;
        }
    }
}
