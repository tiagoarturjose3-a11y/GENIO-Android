package com.genio.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class GenioNotice(val app: String, val title: String, val text: String, val time: Long)

class GenioNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        synchronized(notices) {
            notices.clear()
            activeNotifications?.forEach { addNotice(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = addNotice(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(notices) { notices.removeAll { it.time == sbn.postTime && it.app == sbn.packageName } }
    }

    private fun addNotice(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString(". "))
            ?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (_: Exception) { sbn.packageName }
        synchronized(notices) {
            notices.removeAll { it.app == label && it.time == sbn.postTime }
            notices.add(GenioNotice(label, title, text, sbn.postTime))
            while (notices.size > 30) notices.removeAt(0)
        }
    }

    companion object {
        private val notices = mutableListOf<GenioNotice>()
        fun isEnabled(context: android.content.Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return enabled.contains(context.packageName)
        }
        fun latest(limit: Int = 8): List<GenioNotice> =
            synchronized(notices) { notices.sortedByDescending { it.time }.take(limit) }
    }
}
