package com.mini.gallerycleaner

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Adds system-bar insets as padding (needed because Android 15+ draws edge-to-edge). */
fun View.applyInsets(top: Boolean = false, bottom: Boolean = false) {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        v.setPadding(
            l + bars.left,
            t + (if (top) bars.top else 0),
            r + bars.right,
            b + (if (bottom) bars.bottom else 0)
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/** A FrameLayout whose height always equals its width (square grid cells). */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
