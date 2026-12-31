package com.mangaplus.app.reader.ui

import android.app.Activity
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.core.view.MenuProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.databinding.SheetTranslationConfigBinding
import com.mangaplus.app.reader.ui.pager.ReaderPage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koitharu.kotatsu.parsers.util.ifZero

@AndroidEntryPoint
class ReaderMenuProvider(
	private val activity: FragmentActivity,
	private val viewModel: ReaderViewModel,
	private val translationViewModel: TranslationViewModel,
) : MenuProvider {

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_reader, menu)
		updateTranslationMenuVisibility(menu)
	}

	private fun updateTranslationMenuVisibility(menu: Menu) {
		val settings = AppSettings(activity)
		val translationItem = menu.findItem(R.id.action_translation)
		translationItem?.isVisible = settings.isTranslationEnabled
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
				menuItem.isChecked = !menuItem.isChecked
				val settings = AppSettings(activity)
				settings.translationAutoTranslate = menuItem.isChecked
				true
			}

			R.id.action_show_original -> {
				menuItem.isChecked = !menuItem.isChecked
				val settings = AppSettings(activity)
				settings.translationShowOriginalOnLongPress = menuItem.isChecked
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
		val page = viewModel.getCurrentPage()?.let { ReaderPage(it) }
		page?.let {
			translationViewModel.translateCurrentPage(it)
		}
	}

	private fun clearCurrentTranslation() {
		translationViewModel.clearTranslation()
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