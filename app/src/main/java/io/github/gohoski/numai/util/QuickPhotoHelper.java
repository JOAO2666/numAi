package io.github.gohoski.numai.util;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.gohoski.numai.MainActivity;

/**
 * Loads recent gallery photos directly via MediaStore for the DeepSeek-style
 * inline attachment strip while keeping API 1+ and Java 1.5 compatibility.
 */
public final class QuickPhotoHelper {
    public static final class PhotoItem {
        public final long id;
        public final Uri uri;
        public final String uriKey;

        public PhotoItem(long id, Uri uri) {
            this.id = id;
            this.uri = uri;
            this.uriKey = uri == null ? "" : uri.toString();
        }
    }

    private QuickPhotoHelper() {}

    public static boolean hasPhotoPermission(Context context) {
        if (context == null) return false;
        int sdk = Integer.parseInt(Build.VERSION.SDK);
        if (sdk < 23) return true;
        if (sdk >= 33) {
            if (checkPermissionCompat(context, "android.permission.READ_MEDIA_IMAGES")) {
                return true;
            }
            if (sdk >= 34 && checkPermissionCompat(context, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")) {
                return true;
            }
            return false;
        }
        return checkPermissionCompat(context, "android.permission.READ_EXTERNAL_STORAGE");
    }

    public static boolean requestPhotoPermission(Activity activity, int requestCode) {
        if (activity == null) return false;
        int sdk = Integer.parseInt(Build.VERSION.SDK);
        if (sdk < 23) return false;
        String perm = sdk >= 33 ?
                "android.permission.READ_MEDIA_IMAGES" :
                "android.permission.READ_EXTERNAL_STORAGE";
        try {
            Method m = Activity.class.getMethod("requestPermissions", String[].class, Integer.TYPE);
            m.invoke(activity, new String[]{perm}, Integer.valueOf(requestCode));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean checkPermissionCompat(Context context, String permission) {
        try {
            Method m = Context.class.getMethod("checkSelfPermission", String.class);
            Object res = m.invoke(context, permission);
            return (res instanceof Integer) && ((Integer) res).intValue() == PackageManager.PERMISSION_GRANTED;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static List<PhotoItem> queryRecentPhotos(Context context, int maxCount) {
        List<PhotoItem> items = new ArrayList<PhotoItem>();
        if (context == null || maxCount <= 0) return items;
        ContentResolver cr = context.getContentResolver();
        if (cr == null) return items;
        Cursor cursor = null;
        try {
            String[] projection = new String[]{MediaStore.Images.Media._ID};
            String sortOrder = MediaStore.Images.Media.DATE_ADDED + " DESC, "
                    + MediaStore.Images.Media._ID + " DESC";
            cursor = cr.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection, null, null, sortOrder);
            if (cursor != null) {
                int idCol = cursor.getColumnIndex(MediaStore.Images.Media._ID);
                if (idCol < 0) idCol = 0;
                while (cursor.moveToNext() && items.size() < maxCount) {
                    long id = cursor.getLong(idCol);
                    Uri uri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                    items.add(new PhotoItem(id, uri));
                }
            }
        } catch (SecurityException ignored) {
            items.clear();
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {}
            }
        }
        return items;
    }

    public static Bitmap loadThumbnail(Context context, PhotoItem item, int sizePx) {
        if (context == null || item == null || item.uri == null) return null;
        Bitmap bmp = null;
        if (Integer.parseInt(Build.VERSION.SDK) >= 5) {
            bmp = ThumbnailsApi5.loadMicroThumbnail(context, item.id);
        }
        if (bmp != null) return bmp;
        try {
            int req = sizePx > 0 ? sizePx : 128;
            return MainActivity.decodeSampledBitmap(context, item.uri, req, req, true);
        } catch (Exception ignored) {
            return null;
        } catch (OutOfMemoryError oom) {
            return null;
        }
    }

    private static final class ThumbnailsApi5 {
        static Bitmap loadMicroThumbnail(Context context, long imageId) {
            try {
                ContentResolver cr = context.getContentResolver();
                if (cr == null) return null;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                opts.inSampleSize = 1;
                return MediaStore.Images.Thumbnails.getThumbnail(
                        cr, imageId, MediaStore.Images.Thumbnails.MICRO_KIND, opts);
            } catch (Exception ignored) {
                return null;
            } catch (OutOfMemoryError oom) {
                return null;
            }
        }
    }
}
