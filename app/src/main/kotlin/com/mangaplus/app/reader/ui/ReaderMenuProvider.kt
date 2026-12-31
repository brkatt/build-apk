package com.mangaplus.app.reader.ui

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.core.view.MenuProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.ui.pager.ReaderPage
import kotlinx.coroutines.launch

class ReaderMenuProvider(
	private val activity: FragmentActivity,
	private val viewModel: ReaderViewModel,
	private val translationViewModel: TranslationViewModel,
) : MenuProvider {

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_reader, menu)
		val settings = AppSettings(activity)
		menu.findItem(R.id.action_translation)?.isVisible = settings.isTranslationEnabled
		menu.findItem(R.id.action_auto_translate)?.isChecked = settings.translationAutoTranslate
	}

	override fun onPrepareMenu(menu: Menu) {
		val settings = AppSettings(activity)
		menu.findItem(R.id.action_translation)?.isVisible = settings.isTranslationEnabled
		menu.findItem(R.id.action_auto_translate)?.isChecked = settings.translationAutoTranslate
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
		return when (menuItem.itemId) {
			R.id.action_info -> {
				// TODO
				true
			}

			R.id.action_translate_page -> {
				translateCurrentPage()
				true
			}

			R.id.action_auto_translate -> {
				val settings = AppSettings(activity)
				settings.translationAutoTranslate = !settings.translationAutoTranslate
				menuItem.isChecked = settings.translationAutoTranslate
				true
			}

			R.id.action_show_original -> {
				val settings = AppSettings(activity)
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
		val readerPage = viewModel.content.value.pages.firstOrNull {
			val state = viewModel.getCurrentState() ?: return@firstOrNull false
			it.chapterId == state.chapterId && it.index == state.page
		}
		if (readerPage != null) {
			translationViewModel.translateCurrentPage(readerPage)
		} else {
			activity.lifecycleScope.launch {
				android.widget.Toast.makeText(activity, R.string.translation_failed, android.widget.Toast.LENGTH_SHORT).show()
			}
		}
	}

	private fun clearCurrentTranslation() {
		translationViewModel.clearTranslation()
		activity.invalidateOptionsMenu()
	}

	private fun showTranslationSettings() {
		val dialog = TranslationConfigSheet()
		dialog.show(activity.supportFragmentManager, "TranslationConfigSheet")
	}

	/**
	 * Call this when translation state changes to update menu items
	 */
	fun onTranslationStateChanged() {
		activity.invalidateOptionsMenu()
	}
}