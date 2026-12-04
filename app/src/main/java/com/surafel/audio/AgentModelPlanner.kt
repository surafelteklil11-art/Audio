package com.surafel.audio

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Optional user-configured OpenAI-compatible model; no persistent key or screen data. */
internal object AgentModelPlanner {
    fun configureAndPlan(activity: Activity, command: String, status: (String) -> Unit, result: (List<VoiceCommand>) -> Unit) {
        if (command.isBlank() || command.length > 300) { status("Enter a short task first."); return }
        val form = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        val endpoint = EditText(activity).apply { hint = "HTTPS chat completions endpoint"; setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
        val model = EditText(activity).apply { hint = "Model ID"; setSingleLine() }
        val key = EditText(activity).apply { hint = "API key (optional, not saved)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        form.addView(endpoint); form.addView(model); form.addView(key)
        AlertDialog.Builder(activity).setTitle("Optional model provider")
            .setMessage("Only the command text is sent to the HTTPS provider you enter. It may charge for requests. No screenshot, screen content or device data is sent. Review the returned plan before running.")
            .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Send command") { _, _ ->
                val address = endpoint.text.toString().trim()
                val modelId = model.text.toString().trim()
                val token = key.text.toString(); key.text.clear()
                val url = runCatching { URL(address) }.getOrNull()
                if (url == null || url.protocol != "https" || url.host.isBlank() || url.userInfo != null || modelId.isBlank()) {
                    status("Enter a valid HTTPS endpoint and model ID."); return@setPositiveButton
                }
                status("Requesting a model plan…")
                Thread {
                    val plan = runCatching { fetch(url, modelId, token, command) }.getOrNull()
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            if (plan == null) status("Model request failed or returned an unsupported plan. Local mode is still available.")
                            else { status("Model plan ready for review."); result(plan) }
                        }
                    }
                }.start()
            }.show()
    }
    private fun fetch(url: URL, model: String, key: String, command: String): List<VoiceCommand>? {
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = 12000; conn.readTimeout = 20000
            conn.instanceFollowRedirects = false; conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            if (key.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer "+key)
            val prompt = "Convert the user request into 1 to 4 supported commands separated by semicolons. Allowed commands: open APP_LABEL, home, back, scroll down, scroll up, play, pause, next track, previous track, inspect screen, stop agent. Do not invent or omit user goals. If any part is unsupported, output UNSUPPORTED. No explanations."
            val messages = JSONArray().put(JSONObject().put("role","system").put("content",prompt))
                .put(JSONObject().put("role","user").put("content",command))
            val body = JSONObject().put("model",model).put("messages",messages).put("stream",false).toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val response = conn.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4096); val out = StringBuilder()
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    if (out.length + n > 64000) return null
                    out.append(buffer, 0, n)
                }
                out.toString()
            }
            val text = JSONObject(response).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            return VoiceCommand.plan(text)
        } finally { conn.disconnect() }
    }
}
