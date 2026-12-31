package com.mangaplus.app.settings.about

import android.os.Bundle
import androidx.preference.Preference
import com.google.android.material.snackbar.Snackbar
import com.mangaplus.app.R
import com.mangaplus.app.core.nav.router
import com.mangaplus.app.core.ui.BasePreferenceFragment

class AboutSettingsFragment : BasePreferenceFragment(R.string.about) {

	override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
		addPreferencesFromResource(R.xml.pref_about)
	}

	override fun onPreferenceTreeClick(preference: Preference): Boolean {
		if (preference.key == "about_telegram_channel" || preference.key == "about_follow_updates") {
			if (!router.openExternalBrowser(getString(R.string.url_manga_plus_telegram), preference.title)) {
				Snackbar.make(listView, R.string.operation_not_supported, Snackbar.LENGTH_SHORT).show()
			}
			return true
		}
		return super.onPreferenceTreeClick(preference)
	}
}
