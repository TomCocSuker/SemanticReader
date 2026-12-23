package com.example.semanticreader.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.roundToInt

fun Context.createMatteDialog(
    contentView: View,
    maxWidthDp: Int = 520,
    horizontalMarginDp: Int = 48
): Dialog {
    val dialogWidth = (resources.displayMetrics.widthPixels - horizontalMarginDp.dp())
        .coerceAtMost(maxWidthDp.dp())
        .coerceAtLeast(280.dp())
    return MatteDialog(this, contentView, dialogWidth)
}

private class MatteDialog(
    context: Context,
    contentView: View,
    private val dialogWidth: Int
) : Dialog(context) {
    private val container = FrameLayout(context).apply {
        addView(
            contentView,
            FrameLayout.LayoutParams(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(container)
        setCanceledOnTouchOutside(true)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.48f)
            setGravity(Gravity.CENTER)
        }
    }

    override fun onStart() {
        super.onStart()
        window?.apply {
            setGravity(Gravity.CENTER)
            setLayout(dialogWidth, WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }
}

private fun Int.dp(): Int {
    return (this * android.content.res.Resources.getSystem().displayMetrics.density).roundToInt()
}
