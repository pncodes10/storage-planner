package com.storageplanner.app;

import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.FaceNet;
import com.storageplanner.core.SceneNet;
import com.storageplanner.core.Faces;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Platform;
import com.storageplanner.core.Scanner;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Android implementation of the core's Platform. Read-only: it never modifies anything. */
public final class AndroidPlatform implements Platform {
    private final Context ctx;
    public boolean appStatsAvailable = true;   // false when usage access is not granted

    public AndroidPlatform(Context c) { this.ctx = c.getApplicationContext(); }

    public String storageRoot() { return TestMode.storageRoot(); }
    public int sdkInt() { return Build.VERSION.SDK_INT; }

    /**
     * Favourites from the gallery index (MediaStore IS_FAVORITE, Android 11+): the paths of pictures and videos marked with
     * the heart or star in the phone's gallery. Read-only query; null on older Android or when the index cannot be read.
     */
    public java.util.Set<String> favourites() {
        if (Build.VERSION.SDK_INT < 30) return null;
        java.util.Set<String> out = new java.util.HashSet<String>();
        android.database.Cursor c = null;
        try {
            android.net.Uri uri = android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL);
            String data = android.provider.MediaStore.MediaColumns.DATA;
            c = ctx.getContentResolver().query(uri, new String[]{data}, android.provider.MediaStore.MediaColumns.IS_FAVORITE + "=1", null, null);
            if (c == null) return null;
            while (c.moveToNext()) { String p = c.getString(0); if (p != null) out.add(new java.io.File(p).getAbsolutePath()); }
            return out;
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
    }
    public long now() { return System.currentTimeMillis(); }

    public long totalBytes() {
        try {
            StorageStatsManager ssm = (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE);
            return ssm.getTotalBytes(StorageManager.UUID_DEFAULT);
        } catch (Throwable t) {
            StatFs s = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            return s.getTotalBytes();
        }
    }

    public long freeBytes() {
        try {
            StorageStatsManager ssm = (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE);
            return ssm.getFreeBytes(StorageManager.UUID_DEFAULT);
        } catch (Throwable t) {
            StatFs s = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            return s.getAvailableBytes();
        }
    }

    /** Usage access (PACKAGE_USAGE_STATS) is granted from Settings, not by a runtime dialog. */
    public static boolean hasUsageAccess(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode;
            if (Build.VERSION.SDK_INT >= 29)
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            else
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) { return false; }
    }

    public static boolean hasFilesAccess(Context c) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    public List<AppItem> apps() {
        List<AppItem> out = new ArrayList<AppItem>();
        PackageManager pm = ctx.getPackageManager();
        long now = System.currentTimeMillis();
        Map<String, UsageStats> usage = null;
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            usage = usm.queryAndAggregateUsageStats(now - 2L * 365 * 86400000L, now);
        } catch (Throwable ignored) {}
        StorageStatsManager ssm = (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE);
        Set<String> essential = essentialPackages();

        List<ApplicationInfo> infos = pm.getInstalledApplications(0);
        for (ApplicationInfo ai : infos) {
            try {
                AppItem a = new AppItem(ai.packageName, String.valueOf(ai.loadLabel(pm)));
                a.isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                a.isGame = ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
                a.hasLauncher = pm.getLaunchIntentForPackage(ai.packageName) != null;
                a.isEssential = essential.contains(ai.packageName);
                try {
                    PackageInfo pi = pm.getPackageInfo(ai.packageName, 0);
                    a.firstInstall = pi.firstInstallTime;
                    a.versionCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                } catch (Throwable ignored) {}
                if (usage != null) {
                    UsageStats us = usage.get(ai.packageName);
                    if (us != null) {
                        long last = us.getLastTimeUsed();
                        if (Build.VERSION.SDK_INT >= 29) last = Math.max(last, us.getLastTimeVisible());
                        if (last > 0) a.lastUsed = last;
                    }
                }
                try {
                    StorageStats st = ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, Process.myUserHandle());
                    a.codeBytes = st.getAppBytes();
                    a.cacheBytes = st.getCacheBytes();
                    a.dataBytes = Math.max(0, st.getDataBytes() - st.getCacheBytes());
                } catch (SecurityException se) {
                    appStatsAvailable = false;
                }
                // without usage access we cannot tell idle apps from active ones: never suggest removing
                if (usage == null || usage.isEmpty()) a.isEssential = true;
                out.add(a);
            } catch (Throwable ignored) {}
        }
        return out;
    }

    /** Apps the planner must never suggest removing: this app, keyboard, home screen, SMS, dialer. */
    private Set<String> essentialPackages() {
        Set<String> s = new HashSet<String>();
        s.add(ctx.getPackageName());
        try {
            String ime = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) s.add(ime.substring(0, ime.indexOf('/')));
        } catch (Throwable ignored) {}
        try {
            Intent home = new Intent(Intent.ACTION_MAIN); home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) s.add(ri.activityInfo.packageName);
        } catch (Throwable ignored) {}
        try { String sms = Telephony.Sms.getDefaultSmsPackage(ctx); if (sms != null) s.add(sms); } catch (Throwable ignored) {}
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && tm.getDefaultDialerPackage() != null) s.add(tm.getDefaultDialerPackage());
        } catch (Throwable ignored) {}
        return s;
    }

    public boolean imageSize(String path, int[] dims) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return false;
        dims[0] = o.outWidth; dims[1] = o.outHeight;
        return true;
    }

    /** Whether a picture shows at all: two decoders, a small copy, a picture cut off halfway counts as showing. */
    public int opens(com.storageplanner.core.FileItem f) { return com.storageplanner.core.BrokenCheck.look(f, SHOWS); }

    private static final com.storageplanner.core.BrokenCheck.Decoder SHOWS = new com.storageplanner.core.BrokenCheck.Decoder() {
        public boolean works(String type) {
            Bitmap b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFF3366CC);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            b.compress("png".equals(type) ? Bitmap.CompressFormat.PNG : "webp".equals(type) ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG, 90, o);
            b.recycle();
            Bitmap d = BitmapFactory.decodeByteArray(o.toByteArray(), 0, o.size());
            if (d == null) return false;
            d.recycle();
            return true;
        }

        public boolean shows(String path) throws Throwable {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            if (o.outWidth > 0 && o.outHeight > 0) {
                int sample = 1;
                while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 256) sample *= 2;
                if ((long) (o.outWidth / sample) * (o.outHeight / sample) > 4000000) throw new Exception("odd size");       // 100,000 x 100: not judged
                BitmapFactory.Options p = new BitmapFactory.Options();
                p.inSampleSize = sample;
                Bitmap b = BitmapFactory.decodeFile(path, p);
                if (b != null) { b.recycle(); return true; }
            }
            if (Build.VERSION.SDK_INT < 28) return false;
            try {
                Bitmap b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(new java.io.File(path)), new android.graphics.ImageDecoder.OnHeaderDecodedListener() {
                    public void onHeaderDecoded(android.graphics.ImageDecoder d, android.graphics.ImageDecoder.ImageInfo info, android.graphics.ImageDecoder.Source s) {
                        d.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                        double k = 256.0 / Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                        if (k < 1) d.setTargetSize(Math.max(1, (int) (info.getSize().getWidth() * k)), Math.max(1, (int) (info.getSize().getHeight() * k)));
                        d.setOnPartialImageListener(new android.graphics.ImageDecoder.OnPartialImageListener() {
                            public boolean onPartialImage(android.graphics.ImageDecoder.DecodeException e) { return true; }       // part of it is enough
                        });
                    }
                });
                if (b != null) b.recycle();
                return b != null;
            } catch (android.graphics.ImageDecoder.DecodeException e) {
                if (e.getError() == android.graphics.ImageDecoder.DecodeException.SOURCE_EXCEPTION) throw e;                   // reading failed, not the picture
                return false;
            }
        }
    };

    /** Decode at ~1024 px long edge (power-of-two subsampling, then exact scale), honour EXIF rotation. */
    public int[] luma(String path, int[] dims) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int W = o.outWidth, H = o.outHeight;
        if (W <= 0 || H <= 0) return lumaFallback(path, dims);
        int sample = 1;
        while (Math.max(W, H) / (sample * 2) >= 1024) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bm = BitmapFactory.decodeFile(path, o);
        if (bm == null) return lumaFallback(path, dims);
        try {
            int rot = 0;
            try {
                int ori = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (ori == ExifInterface.ORIENTATION_ROTATE_90) rot = 90;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_180) rot = 180;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_270) rot = 270;
            } catch (Throwable ignored) {}
            double s = 1024.0 / Math.max(bm.getWidth(), bm.getHeight());
            Matrix m = new Matrix();
            m.postScale((float) s, (float) s);
            if (rot != 0) m.postRotate(rot);
            Bitmap sc = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            int w = sc.getWidth(), h = sc.getHeight();
            int[] px = new int[w * h];
            sc.getPixels(px, 0, w, 0, 0, w, h);
            if (sc != bm) sc.recycle();
            int[] l = new int[w * h];
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                l[i] = (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
            }
            boolean swap = rot == 90 || rot == 270;
            dims[0] = swap ? H : W; dims[1] = swap ? W : H; dims[2] = w; dims[3] = h;
            return l;
        } finally {
            bm.recycle();
        }
    }

    /** The picture's luma through ImageDecoder (API 28+) when BitmapFactory cannot decode it; null if that fails too. */
    private int[] lumaFallback(String path, int[] dims) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            int[] px = imageDecoderArgb(path, 1024, dims);
            if (px == null) return null;
            int[] l = new int[px.length];
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                l[i] = (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
            }
            return l;
        } catch (Throwable t) { return null; }
    }

    private volatile String note;

    /** What the last argb() call fell back on or why it failed (for the Algorithm Lab log). */
    public String decodeNote() { return note; }

    /**
     * Upright ARGB at long edge ~longEdge (never enlarged). BitmapFactory first (power-of-two subsampling, then exact
     * scale); when it cannot decode the file, ImageDecoder (API 28+) is tried, and decodeNote() says which one worked.
     */
    public int[] argb(String path, int longEdge, int[] dims) {
        note = null;
        Throwable err = null;
        int[] px = null;
        try { px = bitmapFactoryArgb(path, longEdge, dims); }
        catch (Throwable t) { err = t; note = "BitmapFactory threw " + t; }
        if (px != null) return px;
        if (Build.VERSION.SDK_INT >= 28 && new java.io.File(path).length() > 0) {
            String why = note == null ? "BitmapFactory could not decode it" : note;
            try {
                px = imageDecoderArgb(path, longEdge, dims);
                if (px != null) { note = why + "; decoded with ImageDecoder instead"; return px; }
                note = why + "; ImageDecoder gave nothing either";
            } catch (Throwable t) { note = why + "; ImageDecoder failed too: " + t; }
        }
        if (err instanceof RuntimeException) throw (RuntimeException) err;
        if (err instanceof Error) throw (Error) err;
        return null;
    }

    /** A page of a PDF on white, long edge ~longEdge px (PdfRenderer; null for a damaged or password-protected PDF). */
    public int[] pdfPage(String path, int page, int longEdge, int[] dims) {
        android.os.ParcelFileDescriptor pfd = null;
        android.graphics.pdf.PdfRenderer r = null;
        try {
            pfd = android.os.ParcelFileDescriptor.open(new java.io.File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY);
            r = new android.graphics.pdf.PdfRenderer(pfd);
            pfd = null;                                         // closed by the renderer from here
            if (dims.length > 4) dims[4] = r.getPageCount();
            if (page < 0 || r.getPageCount() <= page) return null;
            android.graphics.pdf.PdfRenderer.Page p = r.openPage(page);
            try {
                int pw = Math.max(1, p.getWidth()), ph = Math.max(1, p.getHeight());
                double s = longEdge / (double) Math.max(pw, ph);
                int w = Math.max(1, (int) Math.round(pw * s)), h = Math.max(1, (int) Math.round(ph * s));
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                b.eraseColor(0xFFFFFFFF);
                p.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                int[] px = new int[w * h];
                b.getPixels(px, 0, w, 0, 0, w, h);
                b.recycle();
                dims[0] = pw; dims[1] = ph; dims[2] = w; dims[3] = h;
                return px;
            } finally { p.close(); }
        } catch (Throwable t) {
            return null;
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private int[] bitmapFactoryArgb(String path, int longEdge, int[] dims) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int W = o.outWidth, H = o.outHeight;
        if (W <= 0 || H <= 0) { note = "BitmapFactory could not read the picture's size (it reported " + W + " x " + H + ")"; return null; }
        int sample = 1;
        while (Math.max(W, H) / (sample * 2) >= longEdge) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bm = BitmapFactory.decodeFile(path, o);
        if (bm == null) { note = "BitmapFactory read the size (" + W + " x " + H + ") but could not decode the pixels"; return null; }
        try {
            int rot = rotation(path);
            double s = Math.min(1.0, (double) longEdge / Math.max(bm.getWidth(), bm.getHeight()));
            Matrix m = new Matrix();
            m.postScale((float) s, (float) s);
            if (rot != 0) m.postRotate(rot);
            Bitmap sc = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            int w = sc.getWidth(), h = sc.getHeight();
            int[] px = new int[w * h];
            sc.getPixels(px, 0, w, 0, 0, w, h);
            if (sc != bm) sc.recycle();
            boolean swap = rot == 90 || rot == 270;
            dims[0] = swap ? H : W; dims[1] = swap ? W : H; dims[2] = w; dims[3] = h;
            return px;
        } finally {
            bm.recycle();
        }
    }

    /** The same through android.graphics.ImageDecoder (API 28+), which applies the EXIF rotation itself and reads some files BitmapFactory cannot. */
    private int[] imageDecoderArgb(String path, final int longEdge, int[] dims) throws Exception {
        final int[] size = new int[2];
        android.graphics.ImageDecoder.Source src = android.graphics.ImageDecoder.createSource(new java.io.File(path));
        Bitmap bm = android.graphics.ImageDecoder.decodeBitmap(src, new android.graphics.ImageDecoder.OnHeaderDecodedListener() {
            public void onHeaderDecoded(android.graphics.ImageDecoder d, android.graphics.ImageDecoder.ImageInfo info, android.graphics.ImageDecoder.Source s) {
                size[0] = info.getSize().getWidth(); size[1] = info.getSize().getHeight();
                d.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);      // pixels we can read back
                double sc = Math.min(1.0, (double) longEdge / Math.max(size[0], size[1]));
                if (sc < 1.0) d.setTargetSize(Math.max(1, (int) Math.round(size[0] * sc)), Math.max(1, (int) Math.round(size[1] * sc)));
            }
        });
        if (bm == null) return null;
        try {
            int w = bm.getWidth(), h = bm.getHeight();
            Bitmap use = bm;
            if (Math.max(w, h) > longEdge * 1.1) {                                  // the decoder did not scale as asked
                double sc = (double) longEdge / Math.max(w, h);
                use = Bitmap.createScaledBitmap(bm, Math.max(1, (int) Math.round(w * sc)), Math.max(1, (int) Math.round(h * sc)), true);
                w = use.getWidth(); h = use.getHeight();
            }
            int[] px = new int[w * h];
            use.getPixels(px, 0, w, 0, 0, w, h);
            if (use != bm) use.recycle();
            boolean turned = size[0] != size[1] && (size[0] >= size[1]) != (bm.getWidth() >= bm.getHeight());     // rotated by the EXIF orientation
            dims[0] = turned ? size[1] : size[0]; dims[1] = turned ? size[0] : size[1]; dims[2] = w; dims[3] = h;
            return px;
        } finally {
            bm.recycle();
        }
    }

    private static int rotation(String path) {
        try {
            int ori = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (ori == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (ori == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (ori == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Throwable ignored) {}
        return 0;
    }

    // ---- face detector: YuNet in plain Java (assets/faces/yunet.bin), loaded on first use
    private FaceNet faceNet;
    private boolean faceNetFailed;

    private synchronized FaceNet faceNet() {
        if (faceNet != null || faceNetFailed) return faceNet;
        java.io.InputStream in = null;
        try {
            in = ctx.getAssets().open("faces/yunet.bin");
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(1 << 18);
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            faceNet = FaceNet.load(bo.toByteArray());
        } catch (Throwable t) {
            faceNetFailed = true;
            android.util.Log.w("StoragePlanner", "face model unavailable: " + t);
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        return faceNet;
    }

    // ---- scene network: MobileNetV3-Small in plain Java (assets/scene/scene.bin), loaded on first use
    private SceneNet sceneNet;
    private boolean sceneNetFailed;

    public synchronized SceneNet sceneNet() {
        if (sceneNet != null || sceneNetFailed) return sceneNet;
        java.io.InputStream in = null;
        try {
            in = ctx.getAssets().open("scene/scene.bin");
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(1 << 23);
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            sceneNet = SceneNet.load(bo.toByteArray());
        } catch (Throwable t) {
            sceneNetFailed = true;
            android.util.Log.w("StoragePlanner", "scene model unavailable: " + t);
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        return sceneNet;
    }

    /** Faces with the bundled YuNet detector (on the phone; nothing leaves it). Falls back to Android's own detector. */
    public float[] faces(String path, int[] argb, int w, int h) {
        FaceNet net = faceNet();
        if (net == null) return otherFaces(path, argb, w, h);
        try { return Faces.detect(net, argb, w, h); } catch (Throwable t) { return otherFaces(path, argb, w, h); }
    }

    public String otherFacesName() { return "android.media.FaceDetector (built into Android)"; }

    /**
     * Android's built-in detector (android.media.FaceDetector), the one used up to version 1.7. It needs an RGB_565
     * bitmap of even width, reports only the point between the eyes and the eye distance, and its confidence is
     * nearly always 0.51 - hence the switch to YuNet.
     */
    public float[] otherFaces(String path, int[] argb, int w, int h) {
        int ew = w & ~1;
        if (ew < 32 || h < 32) return new float[0];
        Bitmap b = null;
        try {
            b = Bitmap.createBitmap(ew, h, Bitmap.Config.RGB_565);
            b.setPixels(argb, 0, w, 0, 0, ew, h);
            android.media.FaceDetector fd = new android.media.FaceDetector(ew, h, MAX_FACES);
            android.media.FaceDetector.Face[] fs = new android.media.FaceDetector.Face[MAX_FACES];
            int n = fd.findFaces(b, fs);
            float[] out = new float[n * 4];
            android.graphics.PointF p = new android.graphics.PointF();
            for (int i = 0; i < n; i++) {
                fs[i].getMidPoint(p);
                out[i * 4] = p.x; out[i * 4 + 1] = p.y; out[i * 4 + 2] = fs[i].eyesDistance(); out[i * 4 + 3] = fs[i].confidence();
            }
            return Faces.fromMidpoints(out);
        } catch (Throwable t) {
            return null;
        } finally {
            if (b != null) b.recycle();
        }
    }

    private static final int MAX_FACES = 10;

    // ---- text reader (started on first use, closed by close())
    private OcrEngine ocr;
    private boolean ocrFailed;

    /** Reads the words in a picture with the bundled Tesseract (offline). */
    public com.storageplanner.core.TextRules.Words readText(String path, int[] argb, int w, int h) {
        OcrEngine ocr;
        synchronized (this) {                                       // several pictures may be sent at once
            if (ocrFailed) return null;
            if (this.ocr == null) {
                OcrEngine e = new OcrEngine(ctx);
                if (!e.start(90000)) { ocrFailed = true; android.util.Log.w("StoragePlanner", "text reader unavailable: " + e.error()); e.close(); return null; }
                this.ocr = e;
            }
            ocr = this.ocr;
        }
        Bitmap b = null;
        try {
            b = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(w * h / 4);
            b.compress(Bitmap.CompressFormat.JPEG, 92, bo);
            return ocr.read(bo.toByteArray(), 60000);
        } catch (Throwable t) {
            return null;
        } finally {
            if (b != null) b.recycle();
        }
    }

    public String mirage(int[] argb, int w, int h, String options) {
        try { return MirageEngine.describe(ctx, argb, w, h, options); } catch (Throwable t) { return null; }
    }

    public String mirageNote() { return MirageEngine.why(); }

    /** Before the analysis's Mirage pass: downloads the model the first time (progress in the analysis's own bar). */
    public String prepareMirage(final Scanner.Progress pr) {
        if (MirageModel.installed(ctx)) return null;
        if (!MirageEngine.supported()) return "Mirage does not run on this phone (only 64-bit ARM phones)";
        String err = MirageModel.downloadNow(ctx, new MirageModel.Sink() {
            int lastMb = -1;
            public void progress(long done, long total) {
                int mb = (int) (done / 1000000);
                if (mb == lastMb) return;
                lastMb = mb;
                pr.update("Downloading the Mirage model, MB (one time)", mb, (int) Math.max(1, (total + 999999) / 1000000));
            }
            public boolean cancelled() { return pr.cancelled(); }
        });
        if (err == null) return null;
        return pr.cancelled() ? "cancelled" : "the Mirage model could not be downloaded: " + err;
    }

    /** Stops the text reader, if it was started. */
    public void close() { if (ocr != null) { ocr.close(); ocr = null; } }

    public int[][] videoFrames(String path, long[] timesUs, int longEdge, int[] dims) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(path);
            int[][] out = new int[timesUs.length][];
            int w = 0, h = 0;
            for (int i = 0; i < timesUs.length; i++) {
                android.graphics.Bitmap b = null;
                try {
                    b = mmr.getFrameAtTime(timesUs[i], MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (b == null) continue;
                    if (w == 0) {                                   // every frame gets the first frame's size
                        double s = Math.min(1.0, longEdge / (double) Math.max(b.getWidth(), b.getHeight()));
                        w = Math.max(1, (int) Math.round(b.getWidth() * s)); h = Math.max(1, (int) Math.round(b.getHeight() * s));
                    }
                    android.graphics.Bitmap sc = b.getWidth() == w && b.getHeight() == h ? b : android.graphics.Bitmap.createScaledBitmap(b, w, h, true);
                    int[] px = new int[w * h];
                    sc.getPixels(px, 0, w, 0, 0, w, h);
                    out[i] = px;
                    if (sc != b) sc.recycle();
                } catch (Throwable ignored) {
                } finally { if (b != null) b.recycle(); }
            }
            if (w == 0) return null;
            dims[0] = w; dims[1] = h;
            return out;
        } catch (Throwable t) {
            return null;
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
    }

    public boolean video(FileItem f) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(f.abs);
            f.bitrate = parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE));
            f.width = (int) parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            f.height = (int) parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            f.durationMs = parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            long rot = parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            if (rot == 90 || rot == 270) { int w = f.width; f.width = f.height; f.height = w; }    // as shown on screen
        } catch (Throwable t) {
            return false;
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.abs);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    f.vcodec = mime;
                    MediaFormat fm = ex.getTrackFormat(i);
                    if (fm.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        try { f.fps = fm.getInteger(MediaFormat.KEY_FRAME_RATE); }
                        catch (ClassCastException e) { try { f.fps = fm.getFloat(MediaFormat.KEY_FRAME_RATE); } catch (Throwable ignored) {} }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { ex.release(); } catch (Throwable ignored) {}
        }
        return f.vcodec != null;
    }

    public long audioBitrate(String path) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(path);
            return parse(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE));
        } catch (Throwable t) {
            return 0;
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
    }

    @SuppressWarnings("deprecation")
    public String[] apkInfo(String path) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageArchiveInfo(path, 0);
            if (pi == null) return null;
            long v = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return new String[]{pi.packageName, Long.toString(v)};
        } catch (Throwable t) { return null; }
    }

    private static long parse(String s) {
        if (s == null) return 0;
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { return 0; }
    }
}
