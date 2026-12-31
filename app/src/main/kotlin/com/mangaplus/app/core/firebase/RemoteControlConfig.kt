package com.mangaplus.app.core.firebase

data class RemoteControlConfig(
	val latestVersionCode: Long,
	val latestVersionName: String,
	val minimumSupportedVersion: String,
	val updateTitle: String,
	val updateMessage: String,
	val downloadUrl: String,
	val forceUpdate: Boolean,
	val maintenanceMode: Boolean,
	val maintenanceTitle: String,
	val maintenanceMessage: String,
	val maintenanceEnabledAt: String,
)
