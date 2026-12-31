package com.mangaplus.app.core.ui.util

import android.app.Dialog
import android.os.Build
import android.view.WindowManager
import kotlin.math.roundToInt

internal fun Dialog.applyGlassWindowEffect() {
	val dialogWindow = window ?: return

	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
		val windowManager = context.getSystemService(WindowManager::class.java)
		if (windowManager?.isCrossWindowBlurEnabled == true) {
			val blurRadius = (24f * context.resources.displayMetrics.density).roundToInt()
			dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
			dialogWindow.attributes = dialogWindow.attributes.apply {
				blurBehindRadius = blurRadius
			}
			dialogWindow.setBackgroundBlurRadius(blurRadius)
		}
	}

	dialogWindow.decorView.background?.mutate()?.let { background ->
		background.alpha = 235
		dialogWindow.decorView.background = background
	}
}
