package com.mangaplus.app.reader.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.databinding.DialogLanguagePickerBinding
import com.mangaplus.app.databinding.ItemLanguagePickerBinding

class LanguagePickerDialog : DialogFragment() {

	companion object {
		const val ARG_IS_SOURCE = "is_source"
		const val RESULT_LANGUAGE = "selected_language"
		const val REQUEST_KEY = "language_picker_result"

		fun newInstance(isSource: Boolean): LanguagePickerDialog = LanguagePickerDialog().apply {
			arguments = Bundle().apply { putBoolean(ARG_IS_SOURCE, isSource) }
		}

		val LANGUAGES: List<Pair<String, String>> = listOf(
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
	}

	private var _binding: DialogLanguagePickerBinding? = null
	private val binding get() = _binding!!
	private var isSource = true
	private var currentLanguage = ""

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		isSource = arguments?.getBoolean(ARG_IS_SOURCE) ?: true
		val settings = AppSettings(requireContext())
		currentLanguage = if (isSource) settings.translationSourceLang else settings.translationTargetLang
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		_binding = DialogLanguagePickerBinding.inflate(inflater, container, false)
		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		val adapter = LanguageAdapter(LANGUAGES, currentLanguage) { lang ->
			dismiss()
			parentFragmentManager.setFragmentResult(
				REQUEST_KEY,
				Bundle().apply {
					putBoolean(ARG_IS_SOURCE, isSource)
					putString(RESULT_LANGUAGE, lang)
				},
			)
		}
		binding.listLanguages.layoutManager = LinearLayoutManager(requireContext())
		binding.listLanguages.adapter = adapter

		val currentIndex = LANGUAGES.indexOfFirst { it.first == currentLanguage }
		if (currentIndex >= 0) {
			binding.listLanguages.scrollToPosition(currentIndex)
		}
	}

	override fun onDestroyView() {
		super.onDestroyView()
		binding.listLanguages.adapter = null
		_binding = null
	}

	private class LanguageAdapter(
		private val items: List<Pair<String, String>>,
		private var selected: String,
		private val onSelect: (String) -> Unit,
	) : RecyclerView.Adapter<LanguageAdapter.VH>() {

		class VH(val binding: ItemLanguagePickerBinding) : RecyclerView.ViewHolder(binding.root)

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
			val binding = ItemLanguagePickerBinding.inflate(
				LayoutInflater.from(parent.context),
				parent,
				false,
			)
			return VH(binding)
		}

		override fun onBindViewHolder(holder: VH, position: Int) {
			val (code, name) = items[position]
			holder.binding.root.text = "$code - $name"
			holder.binding.root.isChecked = code == selected
			holder.binding.root.setOnClickListener {
				selected = code
				notifyDataSetChanged()
				onSelect(code)
			}
		}

		override fun getItemCount(): Int = items.size
	}
}
