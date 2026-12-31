package com.mangaplus.app.core.firebase

import android.content.Context
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mangaplus.app.BuildConfig
import com.mangaplus.app.R
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteControlRepository @Inject constructor() {

	private val remoteConfig = FirebaseRemoteConfig.getInstance()

	fun fetch(onComplete: (Result<RemoteControlConfig>) -> Unit) {
		val interval = if (BuildConfig.DEBUG) 0L else RELEASE_FETCH_INTERVAL_SECONDS
		remoteConfig.setDefaultsAsync(R.xml.remote_config_defaults)
			.addOnSuccessListener {
				val settings = FirebaseRemoteConfigSettings.Builder()
					.setMinimumFetchIntervalInSeconds(interval)
					.build()
				remoteConfig.setConfigSettingsAsync(settings)
					.addOnSuccessListener {
						remoteConfig.fetchAndActivate().addOnCompleteListener { task ->
							if (task.isSuccessful) {
								onComplete(Result.success(readConfig()))
							} else {
								onComplete(Result.failure(task.exception ?: IllegalStateException("Remote Config fetch failed")))
							}
						}
					}
					.addOnFailureListener { error ->
						onComplete(Result.failure(error))
					}
			}
			.addOnFailureListener { error ->
				onComplete(Result.failure(error))
			}
	}

	private fun readConfig() = RemoteControlConfig(
		latestVersionCode = remoteConfig.getLong(KEY_LATEST_VERSION_CODE),
		latestVersionName = remoteConfig.getString(KEY_LATEST_VERSION_NAME),
		minimumSupportedVersion = remoteConfig.getString(KEY_MINIMUM_SUPPORTED_VERSION),
		updateTitle = remoteConfig.getString(KEY_UPDATE_TITLE),
		updateMessage = remoteConfig.getString(KEY_UPDATE_MESSAGE),
		downloadUrl = remoteConfig.getString(KEY_DOWNLOAD_URL),
		forceUpdate = remoteConfig.getBoolean(KEY_FORCE_UPDATE),
		maintenanceMode = remoteConfig.getBoolean(KEY_MAINTENANCE_MODE),
		maintenanceTitle = remoteConfig.getString(KEY_MAINTENANCE_TITLE),
		maintenanceMessage = remoteConfig.getString(KEY_MAINTENANCE_MESSAGE),
		maintenanceEnabledAt = remoteConfig.getString(KEY_MAINTENANCE_ENABLED_AT),
	)

	private companion object {
		const val RELEASE_FETCH_INTERVAL_SECONDS = 3600L
		const val KEY_LATEST_VERSION_CODE = "latest_version_code"
		const val KEY_LATEST_VERSION_NAME = "latest_version_name"
		const val KEY_MINIMUM_SUPPORTED_VERSION = "minimum_supported_version"
		const val KEY_UPDATE_TITLE = "update_title"
		const val KEY_UPDATE_MESSAGE = "update_message"
		const val KEY_DOWNLOAD_URL = "download_url"
		const val KEY_FORCE_UPDATE = "force_update"
		const val KEY_MAINTENANCE_MODE = "maintenance_mode"
		const val KEY_MAINTENANCE_TITLE = "maintenance_title"
		const val KEY_MAINTENANCE_MESSAGE = "maintenance_message"
		const val KEY_MAINTENANCE_ENABLED_AT = "maintenance_enabled_at"
	}
}

data class RemoteControlSnapshot(
	val maintenanceMode: Boolean,
	val maintenanceTitle: String,
	val maintenanceMessage: String,
)

@Singleton
class RemoteControlState @Inject constructor(
	@ApplicationContext context: Context,
) {

	private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

	@Volatile
	var snapshot = RemoteControlSnapshot(
		maintenanceMode = preferences.getBoolean(KEY_MAINTENANCE_MODE, false),
		maintenanceTitle = preferences.getString(KEY_MAINTENANCE_TITLE, null).orEmpty(),
		maintenanceMessage = preferences.getString(KEY_MAINTENANCE_MESSAGE, null).orEmpty(),
	)
		private set

	@Synchronized
	fun update(config: RemoteControlConfig) {
		snapshot = RemoteControlSnapshot(
			maintenanceMode = config.maintenanceMode,
			maintenanceTitle = config.maintenanceTitle,
			maintenanceMessage = config.maintenanceMessage,
		)
		preferences.edit()
			.putBoolean(KEY_MAINTENANCE_MODE, config.maintenanceMode)
			.putString(KEY_MAINTENANCE_TITLE, config.maintenanceTitle)
			.putString(KEY_MAINTENANCE_MESSAGE, config.maintenanceMessage)
			.apply()
	}

	private companion object {
		const val PREFERENCES_NAME = "remote_control"
		const val KEY_MAINTENANCE_MODE = "maintenance_mode"
		const val KEY_MAINTENANCE_TITLE = "maintenance_title"
		const val KEY_MAINTENANCE_MESSAGE = "maintenance_message"
	}
}
