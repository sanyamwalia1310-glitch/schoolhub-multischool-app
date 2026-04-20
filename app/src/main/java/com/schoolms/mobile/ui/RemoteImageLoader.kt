package com.schoolms.mobile.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.collection.LruCache
import java.net.URL
import java.util.concurrent.Executors

object RemoteImageLoader {
    private val cache = LruCache<String, Bitmap>(20)
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun loadInto(imageView: ImageView, imageUrl: String, placeholderRes: Int) {
        val currentTag = imageView.tag as? String
        if (currentTag == imageUrl && imageView.drawable != null) {
            return
        }
        imageView.tag = imageUrl
        val cached = cache.get(imageUrl)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        if (imageView.drawable == null) {
            imageView.setImageResource(placeholderRes)
        }
        executor.execute {
            val bitmap = runCatching {
                URL(imageUrl).openStream().use(BitmapFactory::decodeStream)
            }.getOrNull() ?: return@execute
            cache.put(imageUrl, bitmap)
            mainHandler.post {
                if (imageView.tag == imageUrl) {
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }
}
