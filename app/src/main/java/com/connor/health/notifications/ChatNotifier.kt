package com.connor.health.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.connor.health.MainActivity
import com.connor.health.R
import com.connor.health.data.Telemetry

/**
 * Conversation notification when the assistant replies and Chat is
 * not on screen.
 */
object ChatNotifier {
    const val CHANNEL_ID = "health_conversations"
    const val ACTION_REPLY = "com.connor.health.action.REPLY"
    const val KEY_REPLY_TEXT = "reply_text"
    const val NOTIF_ID = 7101
    private const val MAX_BODY = 512
    private const val TAG = "Health"
    private val vibration = longArrayOf(0, 250, 150, 250)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val sound = Settings.System.DEFAULT_NOTIFICATION_URI
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Food-log messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "When the assistant replies"
                setShowBadge(true)
                enableVibration(true)
                vibrationPattern = vibration
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(sound, audio)
            },
        )
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyIfUnwatched(context: Context, title: String, text: String) {
        if (!AppVisibility.shouldNotify()) {
            Telemetry.event("notify_skip", mapOf("reason" to "watching"))
            return
        }
        notifyReply(context, title, text)
    }

    fun notifyReply(context: Context, title: String, text: String) {
        ensureChannel(context)
        if (!canPost(context)) {
            Telemetry.event("notify_skip", mapOf("reason" to "permission"))
            return
        }
        val body = preview(text)
        val agent = Person.Builder()
            .setName("food-log")
            .setKey("food-log")
            .setBot(true)
            .setImportant(true)
            .build()
        val you = Person.Builder().setName("You").setKey("user").build()
        val style = NotificationCompat.MessagingStyle(you)
            .setGroupConversation(false)
            .addMessage(body, System.currentTimeMillis(), agent)
        val tap = PendingIntent.getActivity(
            context,
            NOTIF_ID,
            Intent(Intent.ACTION_VIEW, Uri.parse("health://chat"), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title.ifBlank { "food-log" })
            .setContentText(body)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(vibration)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .addAction(buildReplyAction(context))
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, builder.build())
            AppVisibility.clearBackgrounded()
            Telemetry.event("notify_post", mapOf("ok" to true))
        }.onFailure { e ->
            Log.w(TAG, "notify failed: %s".format(e.message))
            Telemetry.event("notify_post", mapOf("ok" to false, "error" to e.message))
        }
    }

    fun appendOutgoing(context: Context, text: String) {
        ensureChannel(context)
        if (!canPost(context)) return
        val you = Person.Builder().setName("You").setKey("user").build()
        val style = NotificationCompat.MessagingStyle(you)
            .setGroupConversation(false)
            .addMessage(preview(text), System.currentTimeMillis(), you)
        val tap = PendingIntent.getActivity(
            context,
            NOTIF_ID,
            Intent(Intent.ACTION_VIEW, Uri.parse("health://chat"), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("food-log")
            .setStyle(style)
            .setContentIntent(tap)
            .setOnlyAlertOnce(true)
            .addAction(buildReplyAction(context))
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_ID, builder.build()) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
    }

    private fun buildReplyAction(context: Context): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel("Reply").build()
        val intent = Intent(context, ReplyActionReceiver::class.java).apply {
            action = ACTION_REPLY
        }
        val pending = PendingIntent.getBroadcast(
            context,
            NOTIF_ID,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Reply",
            pending,
        )
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    private fun preview(text: String): String {
        val t = text.trim().ifBlank { "(reply)" }
        return if (t.length <= MAX_BODY) t else t.take(MAX_BODY).trimEnd() + "…"
    }
}
