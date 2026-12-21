package com.videosearch.android;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 极简的异步图片加载器（封面用）。只依赖系统自带类。
 * 带内存缓存，避免列表滑动时重复下载。
 */
public final class ImageLoader {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(64) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount() / 1024;
        }
    };

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private ImageLoader() {
    }

    public static void load(final ImageView iv, final String url, final int placeholder) {
        iv.setTag(url);
        if (url == null || url.isEmpty()) {
            iv.setImageResource(placeholder);
            return;
        }
        Bitmap hit = CACHE.get(url);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        iv.setImageResource(placeholder);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    byte[] data = Http.getBytes(url, 12000);
                    if (data.length > 0) {
                        BitmapFactory.Options op = new BitmapFactory.Options();
                        op.inSampleSize = 2;
                        bmp = BitmapFactory.decodeByteArray(data, 0, data.length, op);
                    }
                } catch (Exception e) {
                    bmp = null;
                }
                if (bmp == null) return;
                CACHE.put(url, bmp);
                final Bitmap done = bmp;
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        Object tag = iv.getTag();
                        if (tag != null && tag.equals(url)) iv.setImageBitmap(done);
                    }
                });
            }
        });
    }
}
