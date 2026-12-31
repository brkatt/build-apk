package com.mangaplus.app.reader.ui

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.Toast
import androidx.core.view.MenuProvider
import androidx.fragment.app.FragmentActivity
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.ui.pager.ReaderPage

class ReaderMenuProvider(
	private val activity: FragmentActivity,
	private val viewModel: ReaderViewModel,
	private val translationViewModel: TranslationViewModel,
) : MenuProvider {

	private val settings: AppSettings
		get() = AppSettings(activity)

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_reader, menu)
		updateMenu(menu)
	}

	override fun onPrepareMenu(menu: Menu) {
		updateMenu(menu)
	}

	/**
	 * The translation menu stays visible even when the feature is disabled, otherwise
	 * there is no way to discover it from the reader.
	 */
	private fun updateMenu(menu: Menu) {
		val isEnabled = settings.isTranslationEnabled
		menu.findItem(R.id.action_translation)?.isVisible = true
		menu.findItem(R.id.action_translate_page)?.isEnabled = isEnabled
		menu.findItem(R.id.action_auto_translate)?.apply {
			isEnabled = isEnabled
			isChecked = settings.translationAutoTranslate
		}
		menu.findItem(R.id.action_show_original)?.apply {
			isEnabled = isEnabled
			isChecked = settings.translationShowOriginalOnLongPress
		}
		menu.findItem(R.id.action_clear_translation)?.isEnabled = isEnabled
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
		return when (menuItem.itemId) {
			R.id.action_translate_page -> {
				if (settings.isTranslationEnabled) {
					translateCurrentPage()
				} else {
					toast(R.string.translation_needs_enable)
					showTranslationSettings()
				}
				true
			}

			R.id.action_auto_translate -> {
				settings.translationAutoTranslate = !settings.translationAutoTranslate
				menuItem.isChecked = settings.translationAutoTranslate
				true
			}

			R.id.action_show_original -> {
				settings.translationShowOriginalOnLongPress = !settings.translationShowOriginalOnLongPress
				menuItem.isChecked = settings.translationShowOriginalOnLongPress
				true
			}

			R.id.action_clear_translation -> {
				clearCurrentTranslation()
				true
			}

			R.id.action_translation_settings -> {
				showTranslationSettings()
				true
			}

			else -> false
		}
	}

	private fun translateCurrentPage() {
		val state = viewModel.getCurrentState()
		val readerPage: ReaderPage? = if (state != null) {
			viewModel.content.value.pages.firstOrNull {
				it.chapterId == state.chapterId && it.index == state.page
			}
		} else {
			null
		}
		if (readerPage != null) {
			translationViewModel.translatePage(readerPage)
		} else {
			toast(R.string.translation_failed)
		}
	}

	private fun clearCurrentTranslation() {
		translationViewModel.clearTranslation()
		activity.invalidateOptionsMenu()
	}

	private fun showTranslationSettings() {
		TranslationConfigSheet().show(activity.supportFragmentManager, TAG_SETTINGS)
	}

	private fun toast(messageRes: Int) {
		Toast.makeText(activity, messageRes, Toast.LENGTH_SHORT).show()
	}

	/** Call this when the translation state changes to update the menu items. */
	fun onTranslationStateChanged() {
		activity.invalidateOptionsMenu()
	}

	companion object {
		private const val TAG_SETTINGS = "TranslationConfigSheet"
	}
}
