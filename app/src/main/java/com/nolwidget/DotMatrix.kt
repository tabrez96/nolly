package com.nolwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** Launchers don't load custom fonts in widgets, so dot-matrix text is drawn as a white, tintable bitmap. */
fun dotMatrix(context: Context, text: String, cellDp: Float): Bitmap {
    val rows = DotFont.render(text)
    val cell = cellDp * context.resources.displayMetrics.density
    val bmp = Bitmap.createBitmap(
        (rows[0].size * cell).toInt().coerceAtLeast(1), (rows.size * cell).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    rows.forEachIndexed { y, row ->
        row.forEachIndexed { x, on -> if (on) canvas.drawCircle((x + .5f) * cell, (y + .5f) * cell, cell * .43f, paint) }
    }
    return bmp
}
