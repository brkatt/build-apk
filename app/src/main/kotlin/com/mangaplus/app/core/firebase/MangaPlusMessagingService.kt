package com.mangaplus.app.core.firebase

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.mangaplus.app.R
import com.mangaplus.app.core.util.ext.printStackTraceDebug
import com.mangaplus.app.main.ui.MainActivity

class MangaPlusMessagingService : FirebaseMessagingService() {

	override fun onCreate() {
		super.onCreate()
		NotificationManagerCompat.from(this).createNotificationChannel(
			NotificationChannelCompat.Builder(
				ANNOUNCEMENTS_CHANNEL_ID,
				NotificationManagerCompat.IMPORTANCE_DEFAULT,
			)
				.setName(getString(R.string.fcm_channel_name))
				.setDescription(getString(R.string.fcm_channel_description))
				.build(),
		)
	}

	override fun onNewToken(token: String) {
		// Never log or upload the installation token; the public announcements topic is sufficient.
		FirebaseMessaging.getInstance()
			.subscribeToTopic(ANNOUNCEMENTS_TOPIC)
			.addOnFailureListener { error -> error.printStackTraceDebug() }
	}

	override fun onMessageReceived(message: RemoteMessage) {
		val title = message.notification?.title
			?: message.data[DATA_TITLE]
			?: getString(R.string.app_name)
		val body = message.notification?.body ?: message.data[DATA_BODY]
		if (body.isNullOrBlank() || !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
			return
		}
		if (
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
			ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
		) {
			return
		}

		val openAppIntent = Intent(this, MainActivity::class.java)
			.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
		val pendingIntent = PendingIntent.getActivity(
			this,
			message.messageId?.hashCode() ?: System.currentTimeMillis().toInt(),
			openAppIntent,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
		)
		val notification = NotificationCompat.Builder(this, ANNOUNCEMENTS_CHANNEL_ID)
			.setSmallIcon(R.drawable.ic_notification_manga_plus)
			.setContentTitle(title)
			.setContentText(body)
			.setStyle(NotificationCompat.BigTextStyle().bigText(body))
			.setContentIntent(pendingIntent)
			.setAutoCancel(true)
			.setPriority(NotificationCompat.PRIORITY_DEFAULT)
			.build()

		NotificationManagerCompat.from(this).notify(
			message.messageId?.hashCode() ?: System.currentTimeMillis().toInt(),
			notification,
		)
	}

	companion object {
		const val ANNOUNCEMENTS_CHANNEL_ID = "manga_plus_announcements"
		const val ANNOUNCEMENTS_TOPIC = "manga_plus_announcements"
		const val DATA_TITLE = "title"
		const val DATA_BODY = "body"
	}
}
