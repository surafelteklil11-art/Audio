package com.surafel.audio

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AgentCommandActivity : AppCompatActivity() {
    private lateinit var command: EditText
    private lateinit var status: TextView
    private var submitted = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VoiceAgentService.current?.overlayReady != true) {
            finishAndRemoveTask()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        status = TextView(this).apply { text = "Speak a supported command, or enter one." }
        command = EditText(this).apply { hint = "Open YouTube / ወደ ታች"; setSingleLine(true) }
        layout.addView(status)
        layout.addView(command)
        layout.addView(Button(this).apply { text = "Speak"; setOnClickListener { listen() } })
        layout.addView(Button(this).apply { text = "Run command"; setOnClickListener { submit(command.text.toString()) } })
        layout.addView(Button(this).apply { text = "Cancel"; setOnClickListener { finishAndRemoveTask() } })
        setContentView(layout)
        if (savedInstanceState == null) listen()
    }

    @Suppress("DEPRECATION")
    private fun listen() {
        if (VoiceAgentService.current?.overlayReady != true) return
        val language = getSharedPreferences(AgentPreferences.FILE, MODE_PRIVATE)
            .getString(AgentPreferences.LANGUAGE, "am-ET")
        val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Audio AI Agent")
        }
        try {
            startActivityForResult(speech, 701)
        } catch (_: android.content.ActivityNotFoundException) {
            status.text = "No speech provider installed. Enter a command instead."
        } catch (_: SecurityException) {
            status.text = "Speech permission unavailable. Enter a command instead."
        }
    }

    @Deprecated("Platform speech activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 701 || resultCode != Activity.RESULT_OK) return
        val value = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!value.isNullOrBlank()) submit(value)
    }

    private fun submit(value: String) {
        if (submitted || value.isBlank()) return
        val action = VoiceCommand.parse(value)
        if (action == null) {
            status.text = "Unsupported command. Try open, scroll, back, home, play, pause, or stop agent."
            command.setText(value)
            return
        }
        val service = VoiceAgentService.current
        if (service?.overlayReady != true) {
            finishAndRemoveTask()
            return
        }
        submitted = true
        service.enqueue(action, intent.getStringExtra("target"))
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        if (isFinishing && !submitted) VoiceAgentService.current?.commandClosed()
        super.onDestroy()
    }
}
