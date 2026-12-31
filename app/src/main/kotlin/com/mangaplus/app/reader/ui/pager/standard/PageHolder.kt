package com.mangaplus.app.reader.ui.pager.standard

import android.annotation.SuppressLint
import android.graphics.PointF
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.setMargins
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.davemorrissey.labs.subscaleview.ImageSource
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.mangaplus.app.R
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.model.ZoomMode
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.core.ui.widgets.ZoomControl
import com.mangaplus.app.databinding.ItemPageBinding
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.pager.BasePageHolder
import com.mangaplus.app.reader.ui.pager.ReaderPage
import com.mangaplus.app.reader.ui.pager.vm.PageState
import com.mangaplus.app.reader.ui.TranslationViewModel
import com.mangaplus.app.core.prefs.AppSettings
import kotlinx.coroutines.launch

open class PageHolder(
	owner: LifecycleOwner,
	binding: ItemPageBinding,
	loader: PageLoader,
	readerSettingsProducer: ReaderSettings.Producer,
	networkState: NetworkState,
	exceptionResolver: ExceptionResolver,
	private val translationService: TranslationService,
	private val translationViewModel: TranslationViewModel,
) : BasePageHolder<ItemPageBinding>(
	binding = binding,
	loader = loader,
	readerSettingsProducer = readerSettingsProducer,
	networkState = networkState,
	exceptionResolver = exceptionResolver,
	lifecycleOwner = owner,
), ZoomControl.ZoomControlListener, OnApplyWindowInsetsListener {

	override val ssiv = binding.ssiv

	private var isShowingTranslation = false

	init {
		ViewCompat.setOnApplyWindowInsetsListener(binding.root, this)
		applyLongPressSetting()
	}

	override fun onCreate() {
		super.onCreate()
		observeTranslation()
	}

	private fun applyLongPressSetting() {
		if (AppSettings(context).translationShowOriginalOnLongPress) {
			binding.ssiv.setOnLongClickListener {
				toggleTranslation()
				true
			}
		} else {
			binding.ssiv.setOnLongClickListener(null)
		}
	}

	private fun observeTranslation() {
		lifecycleScope.launch {
			translationViewModel.translationState.collect { state ->
				val page = boundData ?: return@collect
				if (state is TranslationViewModel.TranslationState.Success && state.pageId == page.id) {
					showTranslated(state.uri)
				}
			}
		}
	}

	private fun translatedUriForBoundPage(): Uri? {
		val page = boundData ?: return null
		return translationViewModel.getTranslatedUri(page)
	}

	private fun showTranslated(uri: Uri) {
		isShowingTranslation = true
		animatedView?.let {
			it.isVisible = false
			it.disposeImage()
		}
		bindingInfo.layoutError.isVisible = false
		bindingInfo.layoutProgress.isGone = true
		ssiv.isVisible = true
		ssiv.setImage(ImageSource.uri(uri))
	}

	private fun showOriginal() {
		val state = viewModel.state.value
		val source = when (state) {
			is PageState.Loaded -> state.source
			is PageState.Shown -> state.source
			else -> null
		} ?: return
		isShowingTranslation = false
		ssiv.setImage(source)
	}

	private fun toggleTranslation() {
		val uri = translatedUriForBoundPage() ?: return
		if (isShowingTranslation) {
			showOriginal()
		} else {
			showTranslated(uri)
		}
	}

	override fun onStateChanged(state: PageState) {
		if (state is PageState.Loaded) {
			val uri = translatedUriForBoundPage()
			if (uri != null && isShowingTranslation) {
				showTranslated(uri)
				return
			}
		}
		super.onStateChanged(state)
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat
	): WindowInsetsCompat {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			insets.toWindowInsets()?.let {
				applyRoundedCorners(it)
			}
		}
		return insets
	}

	override fun onConfigChanged(settings: ReaderSettings) {
		super.onConfigChanged(settings)
		binding.textViewNumber.isVisible = settings.isPagesNumbersEnabled
		applyLongPressSetting()
	}

	@SuppressLint("SetTextI18n")
	override fun onBind(data: ReaderPage) {
		super.onBind(data)
		binding.textViewNumber.text = (data.index + 1).toString()

		// Reset translation state when binding new page
		isShowingTranslation = false
		applyLongPressSetting()

		val translationSettings = AppSettings(context)
		if (translationSettings.isTranslationEnabled &&
			translationSettings.translationAutoTranslate &&
			!translationViewModel.isTranslationActive(data)
		) {
			translationViewModel.translateCurrentPage(data)
		}
	}

	override fun onReady() {
		binding.ssiv.maxScale = 2f * maxOf(
			binding.ssiv.width / binding.ssiv.sWidth.toFloat(),
			binding.ssiv.height / binding.ssiv.sHeight.toFloat(),
		)
		binding.ssiv.colorFilter = settings.colorFilter?.toColorFilter()
		when (settings.zoomMode) {
			ZoomMode.FIT_CENTER -> {
				binding.ssiv.minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_CENTER_INSIDE
				binding.ssiv.resetScaleAndCenter()
			}

			ZoomMode.FIT_HEIGHT -> {
				binding.ssiv.minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_CUSTOM
				binding.ssiv.minScale = binding.ssiv.height / binding.ssiv.sHeight.toFloat()
				binding.ssiv.setScaleAndCenter(
					binding.ssiv.minScale,
					PointF(0f, binding.ssiv.sHeight / 2f),
				)
			}

			ZoomMode.FIT_WIDTH -> {
				binding.ssiv.minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_CUSTOM
				binding.ssiv.minScale = binding.ssiv.width / binding.ssiv.sWidth.toFloat()
				binding.ssiv.setScaleAndCenter(
					binding.ssiv.minScale,
					PointF(binding.ssiv.sWidth / 2f, 0f),
				)
			}

			ZoomMode.KEEP_START -> {
				binding.ssiv.minimumScaleType = SubsamplingScaleImageView.SCALE_TYPE_CENTER_INSIDE
				binding.ssiv.setScaleAndCenter(
					binding.ssiv.maxScale,
					PointF(0f, 0f),
				)
			}
		}
	}

	override fun onZoomIn() {
		scaleBy(1.2f)
	}

	override fun onZoomOut() {
		scaleBy(0.8f)
	}

	@SuppressLint("RtlHardcoded")
	@RequiresApi(Build.VERSION_CODES.S)
	protected open fun applyRoundedCorners(insets: WindowInsets) {
		binding.textViewNumber.updateLayoutParams<FrameLayout.LayoutParams> {
			val baseMargin = context.resources.getDimensionPixelOffset(R.dimen.margin_small)
			val absoluteGravity = Gravity.getAbsoluteGravity(gravity, layoutDirection)
			val corner = when {
				absoluteGravity and Gravity.LEFT == Gravity.LEFT -> {
					insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
				}

				absoluteGravity and Gravity.RIGHT == Gravity.RIGHT -> {
					insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
				}

				else -> {
					null
				}
			}
			setMargins(baseMargin + (corner?.radius ?: 0))
		}
	}

	private fun scaleBy(factor: Float) {
		val ssiv = binding.ssiv
		val center = ssiv.getCenter() ?: return
		val newScale = ssiv.scale * factor
		ssiv.animateScaleAndCenter(newScale, center)?.apply {
			withDuration(ssiv.resources.getInteger(android.R.integer.config_shortAnimTime).toLong())
			withInterpolator(DecelerateInterpolator())
			start()
		}
	}
}
