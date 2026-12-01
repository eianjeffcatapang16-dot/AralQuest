package com.example.aralquest

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.io.File

/** Bundled font resources, with a compatible loader for Android 7. */
object AppFonts {
    private val cache = mutableMapOf<Int, Typeface>()

    private fun font(context: Context, id: Int, fallback: Typeface): Typeface =
        cache.getOrPut(id) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.resources.getFont(id)
                } else {
                    val file = File(context.cacheDir, "aralquest_font_$id.ttf")
                    context.resources.openRawResource(id).use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                    Typeface.createFromFile(file)
                }
            } catch (_: Exception) {
                fallback
            }
        }

    fun regular(context: Context) = font(context, R.font.pjs_regular, Typeface.DEFAULT)
    fun medium(context: Context) = font(context, R.font.pjs_medium, Typeface.create("sans-serif-medium", Typeface.NORMAL))
    fun bold(context: Context) = font(context, R.font.pjs_bold, Typeface.DEFAULT_BOLD)

    /** Keep the original layout's bold/regular hierarchy, including on older devices. */
    fun applyTo(view: View) {
        if (view is TextView) {
            val isBold = view.typeface?.isBold == true
            view.typeface = if (isBold) bold(view.context) else regular(view.context)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyTo(view.getChildAt(i))
        }
    }
}
