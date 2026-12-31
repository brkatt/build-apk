package com.mangaplus.app.reader.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.databinding.SheetTranslationConfigBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koitharu.kotatsu.parsers.util.ifZero

@AndroidEntryPoint
class TranslationConfigSheet : BottomSheetDialogFragment() {

	private var _binding: SheetTranslationConfigBinding? = null
	private val binding get() = _binding!!
	private lateinit var settings: AppSettings
	private lateinit var translationViewModel: TranslationViewModel

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		_binding = SheetTranslationConfigBinding.inflate(inflater, container, false)
		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		settings = AppSettings(requireContext())
		translationViewModel = (requireActivity() as ReaderActivity).translationViewModel

		setupViews()
		loadSettings()

		parentFragmentManager.setFragmentResultListener(LanguagePickerDialog.REQUEST_KEY, viewLifecycleOwner) { _, result ->
			val lang = result.getString(LanguagePickerDialog.RESULT_LANGUAGE) ?: return@setFragmentResultListener
			if (result.getBoolean(LanguagePickerDialog.ARG_IS_SOURCE)) {
				onSourceLanguageSelected(lang)
			} else {
				onTargetLanguageSelected(lang)
			}
		}
	}

	private fun setupViews() {
		// Enable/disable switch
		binding.switchTranslationEnabled.setOnCheckedChangeListener { _, isChecked ->
			settings.isTranslationEnabled = isChecked
			updateViewsEnabledState(isChecked)
		}

		// Source language
		binding.buttonSourceLang.setOnClickListener {
			showLanguagePicker(isSource = true)
		}

		// Target language
		binding.buttonTargetLang.setOnClickListener {
			showLanguagePicker(isSource = false)
		}

		// Provider
		binding.buttonProvider.setOnClickListener {
			showProviderPicker()
		}

		// Model (optional)
		binding.inputModel.doOnTextChanged { text, _, _, _ ->
			settings.translationModel = text?.toString()?.takeUnless { it.isBlank() }
		}

		// Cache switch
		binding.switchCache.setOnCheckedChangeListener { _, isChecked ->
			settings.translationCacheEnabled = isChecked
		}

		// Show original on long press
		binding.switchShowOriginal.setOnCheckedChangeListener { _, isChecked ->
			settings.translationShowOriginalOnLongPress = isChecked
		}

		// Server URL
		binding.inputServerUrl.doOnTextChanged { text, _, _, _ ->
			settings.translationServerUrl = text?.toString().orEmpty().ifBlank { com.mangaplus.app.reader.domain.TranslationService.DEFAULT_SERVER_URL }
		}

		// Test connection button
		binding.buttonTestConnection.setOnClickListener {
			testConnection()
		}

		// Close button
		binding.buttonClose.setOnClickListener {
			dismiss()
		}
	}

	private fun loadSettings() {
		binding.switchTranslationEnabled.isChecked = settings.isTranslationEnabled
		binding.buttonSourceLang.text = settings.translationSourceLang.uppercase()
		binding.buttonTargetLang.text = settings.translationTargetLang.uppercase()
		binding.buttonProvider.text = settings.translationProvider
		binding.inputModel.setText(settings.translationModel ?: "")
		binding.switchCache.isChecked = settings.translationCacheEnabled
		binding.switchShowOriginal.isChecked = settings.translationShowOriginalOnLongPress
		binding.inputServerUrl.setText(settings.translationServerUrl)
		updateViewsEnabledState(settings.isTranslationEnabled)
	}

	private fun updateViewsEnabledState(enabled: Boolean) {
		binding.buttonSourceLang.isEnabled = enabled
		binding.buttonTargetLang.isEnabled = enabled
		binding.buttonProvider.isEnabled = enabled
		binding.inputModel.isEnabled = enabled
		binding.switchCache.isEnabled = enabled
		binding.switchShowOriginal.isEnabled = enabled
		binding.inputServerUrl.isEnabled = enabled
		binding.buttonTestConnection.isEnabled = enabled
	}

	private fun showLanguagePicker(isSource: Boolean) {
		val existing = parentFragmentManager.findFragmentByTag("LanguagePickerDialog")
		if (existing == null) {
			LanguagePickerDialog.newInstance(isSource).show(parentFragmentManager, "LanguagePickerDialog")
		}
	}

	private fun showProviderPicker() {
		val providers = listOf("offline", "google", "deepl", "libretranslate", "openai")
		val dialog = androidx.appcompat.app.AlertDialog.Builder(requireContext())
			.setTitle(R.string.translation_provider)
			.setItems(providers.toTypedArray()) { _, which ->
				val provider = providers[which]
				settings.translationProvider = provider
				binding.buttonProvider.text = provider
				// Show/hide model input based on provider
				binding.inputModel.visibility = if (provider == "offline") View.GONE else View.VISIBLE
			}
			.create()
		dialog.show()
	}

	private fun testConnection() {
		val button = binding.buttonTestConnection
		button.isEnabled = false
		button.text = getString(R.string.translation_testing)

		viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
			val available = translationViewModel.checkServerAvailabilityBlocking()
			viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
				button.isEnabled = true
				button.text = getString(R.string.translation_test_connection)
				Toast.makeText(
					requireContext(),
					if (available) R.string.translation_server_available else R.string.translation_server_unavailable,
					Toast.LENGTH_SHORT
				).show()
			}
		}
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}

	fun onSourceLanguageSelected(lang: String) {
		settings.translationSourceLang = lang
		binding.buttonSourceLang.text = lang.uppercase()
	}

	fun onTargetLanguageSelected(lang: String) {
		settings.translationTargetLang = lang
		binding.buttonTargetLang.text = lang.uppercase()
	}
}