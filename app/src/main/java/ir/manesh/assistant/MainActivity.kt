package ir.manesh.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.provider.Telephony
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var output: TextView
    private lateinit var apiKeyInput: EditText
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 30, 28, 24)
            layoutDirection = LinearLayout.LAYOUT_DIRECTION_RTL
        }
        layout.addView(TextView(this).apply { text = "منشی من"; textSize = 28f })
        layout.addView(TextView(this).apply {
            text = "نسخه آزمایشی رایگان — خواندن پیام‌ها و ساخت پاسخ پیشنهادی با هوش مصنوعی"
            textSize = 15f; setPadding(0, 10, 0, 16)
        })

        apiKeyInput = EditText(this).apply {
            hint = "کلید رایگان Gemini را اینجا وارد کن"
            textSize = 14f
            singleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(getSharedPreferences("manesh_data", MODE_PRIVATE).getString("gemini_key", ""))
        }
        layout.addView(apiKeyInput)
        layout.addView(button("ذخیره کلید هوش مصنوعی") {
            getSharedPreferences("manesh_data", MODE_PRIVATE).edit()
                .putString("gemini_key", apiKeyInput.text.toString().trim()).apply()
            Toast.makeText(this, "کلید فقط روی همین گوشی ذخیره شد.", Toast.LENGTH_SHORT).show()
        })
        layout.addView(button("فعال‌سازی دسترسی اعلان‌ها") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        layout.addView(button("اجازه خواندن پیامک‌ها") { requestSmsPermission() })
        layout.addView(button("نمایش پیامک‌های دریافتی") { showSms() })
        layout.addView(button("نمایش اعلان‌های واتساپ و تلگرام") { showNotices() })
        layout.addView(button("ساخت پاسخ هوشمند برای آخرین پیام") { generateReply() })
        layout.addView(button("خواندن متن نمایش‌داده‌شده با صدا") { speak(output.text.toString()) })

        output = TextView(this).apply {
            text = "برای شروع، دسترسی‌ها را فعال کن. برای پاسخ هوشمند، کلید رایگان Gemini لازم است."
            textSize = 16f; setPadding(0, 20, 0, 20)
        }
        layout.addView(output)
        setContentView(ScrollView(this).apply { addView(layout) })

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestSmsPermission()
        }
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun requestSmsPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_SMS), 101)
    }

    private fun showSms() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            output.text = "اجازه پیامک داده نشده است."; return
        }
        val lines = mutableListOf<String>()
        val cursor = contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            null, null, "${Telephony.Sms.DATE} DESC")
        cursor?.use {
            var count = 0
            while (it.moveToNext() && count < 30) {
                val sender = it.getString(0) ?: "ناشناس"
                val body = it.getString(1) ?: ""
                val date = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(it.getLong(2)))
                lines.add("از: $sender\nزمان: $date\n$body"); count++
            }
        }
        output.text = if (lines.isEmpty()) "پیامکی پیدا نشد." else lines.joinToString("\n\n──────────\n\n")
    }

    private fun showNotices() {
        val arr = savedNotices()
        val lines = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val date = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(obj.optLong("time")))
            lines.add("${obj.optString("app")} | ${obj.optString("sender")}\n$date\n${obj.optString("text")}")
        }
        output.text = if (lines.isEmpty()) "هنوز اعلانی ثبت نشده. دسترسی اعلان‌ها را فعال کن و یک پیام جدید دریافت کن."
        else lines.joinToString("\n\n──────────\n\n")
    }

    private fun savedNotices(): JSONArray {
        val prefs = getSharedPreferences("manesh_data", MODE_PRIVATE)
        return try { JSONArray(prefs.getString("notices", "[]")) } catch (_: Exception) { JSONArray() }
    }

    private fun latestMessage(): Pair<String, String>? {
        val notices = savedNotices()
        if (notices.length() > 0) {
            val n = notices.optJSONObject(0)
            if (n != null) return Pair("${n.optString("app")}، فرستنده: ${n.optString("sender")}", n.optString("text"))
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
            val c = contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY), null, null, "${Telephony.Sms.DATE} DESC")
            c?.use { if (it.moveToFirst()) return Pair("پیامک از ${it.getString(0) ?: "ناشناس"}", it.getString(1) ?: "") }
        }
        return null
    }

    private fun generateReply() {
        val key = apiKeyInput.text.toString().trim()
        if (key.isBlank()) {
            output.text = "اول یک کلید API رایگان Gemini وارد و ذخیره کن."
            return
        }
        val message = latestMessage()
        if (message == null || message.second.isBlank()) {
            output.text = "پیامی برای پاسخ پیدا نشد. اول یک پیامک یا اعلان جدید واتساپ/تلگرام دریافت کن."
            return
        }
        output.text = "در حال گرفتن پیشنهاد پاسخ از هوش مصنوعی..."
        thread {
            try {
                val prompt = "تو دستیار فارسی‌زبان هستی. برای پیام زیر یک پاسخ کوتاه، طبیعی و محترمانه به فارسی پیشنهاد بده. فقط متن پاسخ را بنویس و چیزی را خودکار ارسال نکن.\n${message.first}\nمتن پیام: ${message.second}"
                val body = JSONObject().put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )).put("generationConfig", JSONObject().put("maxOutputTokens", 220))
                val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent").openConnection() as HttpURLConnection)
                conn.requestMethod = "POST"
                conn.connectTimeout = 20000
                conn.readTimeout = 45000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                conn.disconnect()
                if (code !in 200..299) throw Exception("خطای سرویس ($code): " + try {
                    JSONObject(response).optJSONObject("error")?.optString("message") ?: response.take(300)
                } catch (_: Exception) { response.take(300) })
                val json = JSONObject(response)
                val answer = json.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                runOnUiThread { output.text = "پیام دریافتی:\n${message.second}\n\nپاسخ پیشنهادی (هنوز ارسال نشده):\n$answer" }
            } catch (e: Exception) {
                runOnUiThread { output.text = "ساخت پاسخ ناموفق بود:\n${e.message}\n\nسهمیه رایگان یا دسترسی مدل ممکن است محدود باشد." }
            }
        }
    }

    private fun speak(text: String) {
        if (ttsReady && text.isNotBlank()) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "manesh_read")
        else Toast.makeText(this, "موتور گفتار فارسی آماده نیست یا متن خالی است.", Toast.LENGTH_SHORT).show()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("fa"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onDestroy() {
        tts?.stop(); tts?.shutdown(); super.onDestroy()
    }
}
