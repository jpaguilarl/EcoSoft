package com.ecosoft.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.ecosoft.app.domain.map.MapCluster
import com.ecosoft.app.domain.model.Priority

/** Pre-rendered marker bitmaps (cache by colour/label to avoid jank). */
object MapMarkerPainter {

    private val cache = mutableMapOf<String, Bitmap>()

    fun pin(context: Context, color: Int, label: String): Bitmap {
        val key = "pin-$color-$label"
        cache[key]?.let { return it }
        val size = (40 * context.resources.displayMetrics.density).toInt().coerceAtLeast(80)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = color
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size * 0.05f, paint)
        paint.color = Color.WHITE
        paint.textSize = size * 0.42f
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        val baseline = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(label, size / 2f, baseline, paint)
        return bitmap.also { cache[key] = it }
    }

    fun cluster(context: Context, color: Int, count: Int, textColor: Int): Bitmap {
        val key = "cluster-$color-$count-$textColor"
        cache[key]?.let { return it }
        val size = (44 * context.resources.displayMetrics.density).toInt().coerceAtLeast(90)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = color
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - size * 0.06f, paint)
        paint.color = textColor
        paint.textSize = size * 0.38f
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        val baseline = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(count.toString(), size / 2f, baseline, paint)
        return bitmap.also { cache[key] = it }
    }

    fun bitmapFor(
        context: Context,
        cluster: MapCluster,
        highColor: Int,
        mediumColor: Int,
        lowColor: Int,
        clusterColor: Int,
        clusterTextColor: Int,
    ): Bitmap {
        if (cluster.isCluster) {
            return cluster(
                context = context,
                color = clusterColor,
                count = cluster.count,
                textColor = clusterTextColor,
            )
        }
        val report = cluster.reports.first()
        val color = when (report.priority) {
            Priority.HIGH -> highColor
            Priority.MEDIUM -> mediumColor
            Priority.LOW -> lowColor
        }
        return dot(context, color)
    }

    fun dot(context: Context, color: Int): Bitmap {
        val density = context.resources.displayMetrics.density
        val key = "dot-$color-$density"
        return cache.getOrPut(key) {
            val size = (32 * density).toInt().coerceAtLeast(32)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val center = size / 2f
            paint.color = Color.WHITE
            canvas.drawCircle(center, center, center * 0.68f, paint)
            paint.color = color
            canvas.drawCircle(center, center, center * 0.50f, paint)
            bitmap
        }
    }
}
