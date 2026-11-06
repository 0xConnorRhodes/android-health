package com.connor.health.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.connor.health.data.AgentClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReplyActionReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ChatNotifier.ACTION_REPLY) return
        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(ChatNotifier.KEY_REPLY_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()
        val pending = goAsync()
        if (reply.isBlank()) {
            ChatNotifier.cancel(context)
            pending.finish()
            return
        }
        scope.launch {
            try {
                AgentClient().send(threadId = null, message = reply)
                ChatNotifier.appendOutgoing(context, reply)
            } catch (e: Exception) {
                Log.w(TAG, "inline reply failed: %s".format(e.message))
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "Health"
    }
}
