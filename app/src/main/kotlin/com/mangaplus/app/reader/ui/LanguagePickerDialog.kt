package com.mangaplus.app.reader.ui

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.fragment.app.DialogFragment
import com.mangaplus.app.R
import com.mangaplus.app.databinding.DialogLanguagePickerBinding

class LanguagePickerDialog : DialogFragment() {

	companion object {
		const val ARG_IS_SOURCE = "is_source"
		const val RESULT_LANGUAGE = "selected_language"

		fun newInstance(isSource: Boolean): LanguagePickerDialog {
			return LanguagePickerDialog().apply {
				arguments = Bundle().apply { putBoolean(ARG_IS_SOURCE, isSource) }
			}
		}
	}

	private var _binding: DialogLanguagePickerBinding? = null
	private val binding get() = _binding!!
	private var isSource = true
	private var currentLanguage = ""

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		isSource = arguments?.getBoolean(ARG_IS_SOURCE) ?: true
		// Get current language from settings
		val settings = com.mangaplus.app.core.prefs.AppSettings(requireContext())
		currentLanguage = if (isSource) settings.translationSourceLang else settings.translationTargetLang
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View? {
		_binding = DialogLanguagePickerBinding.inflate(inflater, container, false)
		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		// Common language codes
		val languages = listOf(
			"auto" to "Auto Detect",
			"en" to "English",
			"ar" to "Arabic",
			"ja" to "Japanese",
			"ko" to "Korean",
			"zh" to "Chinese",
			"zh-CN" to "Chinese (Simplified)",
			"zh-TW" to "Chinese (Traditional)",
			"fr" to "French",
			"de" to "German",
			"es" to "Spanish",
			"it" to "Italian",
			"pt" to "Portuguese",
			"ru" to "Russian",
			"tr" to "Turkish",
			"vi" to "Vietnamese",
			"th" to "Thai",
			"id" to "Indonesian",
			"ms" to "Malay",
			"hi" to "Hindi",
			"bn" to "Bengali",
			"fa" to "Persian",
			"he" to "Hebrew",
			"pl" to "Polish",
			"nl" to "Dutch",
			"sv" to "Swedish",
			"da" to "Danish",
			"no" to "Norwegian",
			"fi" to "Finnish",
			"cs" to "Czech",
			"hu" to "Hungarian",
			"ro" to "Romanian",
			"uk" to "Ukrainian",
			"el" to "Greek",
		)

		val adapter = ArrayAdapter<String>(requireContext(), android.R.layout.select_dialog_singlechoice)
		adapter.addAll(languages.map { "${it.first} - ${it.second}" })

		binding.listLanguages.adapter = adapter
		binding.listLanguages.choiceMode = ViewGroup.CHOICE_MODE_SINGLE

		// Find and select current language
		val currentIndex = languages.indexOfFirst { it.first == currentLanguage }
		if (currentIndex >= 0) {
			binding.listLanguages.setItemChecked(currentIndex, true)
			binding.listLanguages.smoothScrollToPosition(currentIndex)
		}

		binding.listLanguages.setOnItemClickListener { _, _, position, _ ->
			val selectedLang = languages[position].first
			dismiss()
			// Return result to target fragment
			val targetFragment = parentFragment
			if (targetFragment is TranslationConfigSheet) {
				if (isSource) {
					targetFragment.onSourceLanguageSelected(selectedLang)
				} else {
					targetFragment.onTargetLanguageSelected(selectedLang)
				}
			}
		}
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}

	// For backward compatibility with DialogFragment
	override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
		return super.onCreateDialog(savedInstanceState)
	}
}