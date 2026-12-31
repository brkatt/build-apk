package com.mangaplus.app.reader.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.Toast
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.core.ui.sheet.BaseAdaptiveSheet
import com.mangaplus.app.core.util.ext.setValueRounded
import com.mangaplus.app.databinding.SheetTranslationConfigBinding
import com.mangaplus.app.reader.translate.OcrScript
import com.mangaplus.app.reader.translate.TranslationProvider
import com.mangaplus.app.reader.translate.resolveTranslationMessage
import javax.inject.Inject

/**
 * Reader translation settings: languages, engine, AI API credentials and the look
 * of the translated bubbles.
 */
@AndroidEntryPoint
class TranslationConfigSheet :
	BaseAdaptiveSheet<SheetTranslationConfigBinding>(),
	View.OnClickListener,
	CompoundButton.OnCheckedChangeListener,
	Slider.OnChangeListener {

	@Inject
	lateinit var settings: AppSettings

	private val viewModel by activityViewModels<TranslationViewModel>()

	/** Guards the text watchers while the current values are pushed into the views. */
	private var isBinding = false

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	): SheetTranslationConfigBinding = SheetTranslationConfigBinding.inflate(inflater, container, false)

	/** The sheet keeps the insets it is given; no extra padding logic is required. */
	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat = insets

	override fun onViewBindingCreated(binding: SheetTranslationConfigBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		binding.switchTranslationEnabled.setOnCheckedChangeListener(this)
		binding.switchAutoTranslate.setOnCheckedChangeListener(this)
		binding.switchShowOriginal.setOnCheckedChangeListener(this)
		binding.switchCache.setOnCheckedChangeListener(this)
		binding.switchCleaning.setOnCheckedChangeListener(this)
		binding.switchKeepStyle.setOnCheckedChangeListener(this)
		binding.switchTranslateSfx.setOnCheckedChangeListener(this)

		binding.buttonSourceLang.setOnClickListener(this)
		binding.buttonTargetLang.setOnClickListener(this)
		binding.buttonProvider.setOnClickListener(this)
		binding.buttonOcrScript.setOnClickListener(this)
		binding.buttonTestConnection.setOnClickListener(this)
		binding.buttonClearCache.setOnClickListener(this)

		binding.sliderFontScale.addOnChangeListener(this)
		binding.sliderBubbleAlpha.addOnChangeListener(this)

		binding.inputApiBaseUrl.doOnTextChanged { text, _, _, _ ->
			if (!isBinding) {
				settings.translationApiBaseUrl = text?.toString().orEmpty()
			}
		}
		binding.inputApiKey.doOnTextChanged { text, _, _, _ ->
			if (!isBinding) {
				settings.translationApiKey = text?.toString().orEmpty()
			}
		}
		binding.inputApiModel.doOnTextChanged { text, _, _, _ ->
			if (!isBinding) {
				settings.translationModel = text?.toString()?.takeUnless { it.isBlank() }
			}
		}

		parentFragmentManager.setFragmentResultListener(
			LanguagePickerDialog.REQUEST_KEY,
			viewLifecycleOwner,
		) { _, result ->
			val lang = result.getString(LanguagePickerDialog.RESULT_LANGUAGE)
				?: return@setFragmentResultListener
			if (result.getBoolean(LanguagePickerDialog.ARG_IS_SOURCE)) {
				settings.translationSourceLang = lang
				renderSourceLanguage()
			} else {
				settings.translationTargetLang = lang
				renderTargetLanguage()
			}
		}

		bindValues()
	}

	private fun bindValues() = with(requireViewBinding()) {
		isBinding = true
		switchTranslationEnabled.isChecked = settings.isTranslationEnabled
		switchAutoTranslate.isChecked = settings.translationAutoTranslate
		switchShowOriginal.isChecked = settings.translationShowOriginalOnLongPress
		switchCache.isChecked = settings.translationCacheEnabled
		switchCleaning.isChecked = settings.translationCleaningEnabled
		switchKeepStyle.isChecked = settings.translationKeepSourceStyle
		switchTranslateSfx.isChecked = settings.translationTranslateSfx
		inputApiBaseUrl.setText(settings.translationApiBaseUrl)
		inputApiKey.setText(settings.translationApiKey)
		inputApiModel.setText(settings.translationModel.orEmpty())
		sliderFontScale.setValueRounded(settings.translationFontScale.coerceIn(0.6f, 1.6f))
		sliderBubbleAlpha.setValueRounded(settings.translationBubbleAlpha.coerceIn(0, 255).toFloat())
		isBinding = false
		renderSourceLanguage()
		renderTargetLanguage()
		renderProvider()
		renderOcrScript()
		renderFontScale(settings.translationFontScale)
		renderBubbleAlpha(settings.translationBubbleAlpha)
		updateEnabledState(settings.isTranslationEnabled)
	}

	private fun renderSourceLanguage() = with(requireViewBinding()) {
		buttonSourceLang.text = getString(
			R.string.translation_language_value,
			getString(R.string.translation_source_language),
			languageLabel(settings.translationSourceLang),
		)
	}

	private fun renderTargetLanguage() = with(requireViewBinding()) {
		buttonTargetLang.text = getString(
			R.string.translation_language_value,
			getString(R.string.translation_target_language),
			languageLabel(settings.translationTargetLang),
		)
	}

	private fun renderProvider() = with(requireViewBinding()) {
		val provider = TranslationProvider.fromId(settings.translationProvider)
		buttonProvider.text = getString(
			R.string.translation_engine_value,
			getString(provider.titleRes),
		)
		layoutApi.isVisible = provider != TranslationProvider.MLKIT
		textApiHint.text = getString(provider.hintRes)
		inputApiBaseUrl.hint = getString(R.string.translation_api_base_url) +
			provider.defaultBaseUrl.takeIf { it.isNotBlank() }?.let { "\n($it)" }.orEmpty()
		inputApiModel.hint = getString(R.string.translation_api_model) +
			provider.defaultModel.takeIf { it.isNotBlank() }?.let { "\n($it)" }.orEmpty()
	}

	private fun renderOcrScript() = with(requireViewBinding()) {
		val script = OcrScript.fromId(settings.translationOcrScript)
		buttonOcrScript.text = getString(
			R.string.translation_engine_value,
			getString(R.string.translation_ocr_script),
			getString(script.titleRes),
		)
	}

	private fun renderFontScale(value: Float) = with(requireViewBinding()) {
		textFontScale.text = getString(
			R.string.translation_font_scale_value,
			getString(R.string.translation_font_scale),
			value,
		)
	}

	private fun renderBubbleAlpha(value: Int) = with(requireViewBinding()) {
		textBubbleAlpha.text = getString(
			R.string.translation_bubble_opacity_value,
			getString(R.string.translation_bubble_opacity),
			value * 100 / 255,
		)
	}

	private fun updateEnabledState(enabled: Boolean) = with(requireViewBinding()) {
		listOf(
			buttonSourceLang,
			buttonTargetLang,
			buttonProvider,
			buttonOcrScript,
			switchAutoTranslate,
			switchShowOriginal,
			switchCache,
			buttonTestConnection,
			buttonClearCache,
			sliderFontScale,
			sliderBubbleAlpha,
			inputApiBaseUrl,
			inputApiKey,
			inputApiModel,
		).forEach { it.isEnabled = enabled }
	}

	override fun onClick(v: View) {
		when (v.id) {
			R.id.button_source_lang -> showLanguagePicker(isSource = true)
			R.id.button_target_lang -> showLanguagePicker(isSource = false)
			R.id.button_provider -> showProviderPicker()
			R.id.button_ocr_script -> showOcrScriptPicker()
			R.id.button_test_connection -> testConnection()
			R.id.button_clear_cache -> clearCache()
		}
	}

	override fun onCheckedChanged(buttonView: CompoundButton, isChecked: Boolean) {
		when (buttonView.id) {
			R.id.switch_translation_enabled -> {
				settings.isTranslationEnabled = isChecked
				updateEnabledState(isChecked)
			}

			R.id.switch_auto_translate -> settings.translationAutoTranslate = isChecked
			R.id.switch_show_original -> settings.translationShowOriginalOnLongPress = isChecked
			R.id.switch_cache -> settings.translationCacheEnabled = isChecked
			R.id.switch_cleaning -> settings.translationCleaningEnabled = isChecked
			R.id.switch_keep_style -> settings.translationKeepSourceStyle = isChecked
			R.id.switch_translate_sfx -> settings.translationTranslateSfx = isChecked
		}
	}

	override fun onValueChange(slider: Slider, value: Float, fromUser: Boolean) {
		if (!fromUser) {
			return
		}
		when (slider.id) {
			R.id.slider_font_scale -> {
				settings.translationFontScale = value
				renderFontScale(value)
			}

			R.id.slider_bubble_alpha -> {
				val alpha = value.toInt().coerceIn(0, 255)
				settings.translationBubbleAlpha = alpha
				renderBubbleAlpha(alpha)
			}
		}
	}

	private fun showLanguagePicker(isSource: Boolean) {
		if (parentFragmentManager.findFragmentByTag(TAG_LANGUAGE_PICKER) == null) {
			LanguagePickerDialog.newInstance(isSource).show(parentFragmentManager, TAG_LANGUAGE_PICKER)
		}
	}

	private fun showProviderPicker() {
		val providers = TranslationProvider.entries
		val labels = providers.map { getString(it.titleRes) }.toTypedArray()
		val checked = providers.indexOf(TranslationProvider.fromId(settings.translationProvider))
		MaterialAlertDialogBuilder(requireContext())
			.setTitle(R.string.translation_provider)
			.setSingleChoiceItems(labels, checked) { dialog, which ->
				settings.translationProvider = providers[which].id
				renderProvider()
				dialog.dismiss()
			}
			.show()
	}

	private fun showOcrScriptPicker() {
		val scripts = OcrScript.entries
		val labels = scripts.map { getString(it.titleRes) }.toTypedArray()
		val checked = scripts.indexOf(OcrScript.fromId(settings.translationOcrScript))
		MaterialAlertDialogBuilder(requireContext())
			.setTitle(R.string.translation_ocr_script)
			.setSingleChoiceItems(labels, checked) { dialog, which ->
				settings.translationOcrScript = scripts[which].id
				renderOcrScript()
				dialog.dismiss()
			}
			.show()
	}

	private fun testConnection() {
		val binding = requireViewBinding()
		binding.buttonTestConnection.isEnabled = false
		binding.buttonTestConnection.text = getString(R.string.translation_testing)
		viewLifecycleOwner.lifecycleScope.launch {
			val result = viewModel.testConnection()
			if (binding.root.parent == null) {
				return@launch
			}
			binding.buttonTestConnection.isEnabled = true
			binding.buttonTestConnection.text = getString(R.string.translation_test_connection)
			val message = result.fold(
				onSuccess = { getString(R.string.translation_test_ok, it) },
				onFailure = { getString(R.string.translation_test_failed, it.resolveTranslationMessage(requireContext())) },
			)
			toast(message)
		}
	}

	private fun clearCache() {
		viewModel.clearDiskCache()
		toast(getString(R.string.translation_cache_cleared))
	}

	private fun toast(message: String) {
		Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
	}

	private fun languageLabel(code: String): String =
		if (code == "auto") getString(R.string.translation_language_auto) else code.uppercase()

	private val TranslationProvider.titleRes: Int
		get() = when (this) {
			TranslationProvider.MLKIT -> R.string.translation_provider_mlkit
			TranslationProvider.OPENAI -> R.string.translation_provider_openai
			TranslationProvider.GEMINI -> R.string.translation_provider_gemini
			TranslationProvider.LIBRETRANSLATE -> R.string.translation_provider_libretranslate
		}

	private val TranslationProvider.hintRes: Int
		get() = when (this) {
			TranslationProvider.OPENAI -> R.string.translation_api_hint_openai
			TranslationProvider.GEMINI -> R.string.translation_api_hint_gemini
			TranslationProvider.LIBRETRANSLATE -> R.string.translation_api_hint_libretranslate
			TranslationProvider.MLKIT -> R.string.translation_api_privacy_note
		}

	private val OcrScript.titleRes: Int
		get() = when (this) {
			OcrScript.AUTO -> R.string.translation_ocr_auto
			OcrScript.LATIN -> R.string.translation_ocr_latin
			OcrScript.JAPANESE -> R.string.translation_ocr_japanese
		}

	companion object {
		private const val TAG_LANGUAGE_PICKER = "LanguagePickerDialog"
	}
}
