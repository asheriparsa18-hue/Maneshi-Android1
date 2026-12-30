package ir.manesh.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

class MessageNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg != "com.whatsapp" && pkg != "org.telegram.messenger" &&
            pkg != "org.thunderdog.challegram") return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() || text.isBlank()) return

        val prefs = getSharedPreferences("manesh_data", MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString("notices", "[]")) } catch (_: Exception) { JSONArray() }
        val item = JSONObject().apply {
            put("app", if (pkg == "com.whatsapp") "واتساپ" else "تلگرام")
            put("sender", title)
            put("text", text)
            put("time", System.currentTimeMillis())
        }
        val updated = JSONArray()
        updated.put(item)
        for (i in 0 until minOf(old.length(), 99)) updated.put(old.getJSONObject(i))
        prefs.edit().putString("notices", updated.toString()).apply()
    }
}
