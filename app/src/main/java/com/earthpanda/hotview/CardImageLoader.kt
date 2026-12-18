package com.earthpanda.hotview

import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy

internal object CardImageLoader {
    fun loadCover(view: ImageView, url: String?) {
        if (url.isNullOrBlank()) { clear(view); return }
        val resourcePrefix = "android.resource://${view.context.packageName}/drawable/"
        if (url.startsWith(resourcePrefix)) {
            val name = url.removePrefix(resourcePrefix)
            val resource = view.resources.getIdentifier(name, "drawable", view.context.packageName)
            if (resource != 0) {
                Glide.with(view).clear(view)
                view.setImageResource(resource)
                return
            }
        }
        Glide.with(view)
            .load(url)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .dontTransform()
            .dontAnimate()
            .into(view)
    }

    fun clear(view: ImageView) {
        Glide.with(view.context.applicationContext).clear(view)
        view.setImageDrawable(null)
    }
}
