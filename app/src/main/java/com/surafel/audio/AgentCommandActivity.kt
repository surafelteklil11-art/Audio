package com.surafel.audio

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class AgentCommandActivity : AppCompatActivity() {
    private lateinit var command: EditText
    private lateinit var status: TextView
    private lateinit var orb: AgentOrb
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var submitted = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VoiceAgentService.current?.overlayReady != true) { finishAndRemoveTask(); return }
        val c = this
        val layout = AgentDesign.column(c)
        AgentDesign.add(layout, AgentDesign.text(c, "AI Agent  /  Command", 23f, bold = true), gap = 0)
        orb = AgentOrb(c); AgentDesign.add(layout, orb, 190)
        status = AgentDesign.text(c, "Speak naturally or enter a task.", 17f, AgentDesign.secondary)
        AgentDesign.add(layout, status)
        command = EditText(c).apply {
            hint = "Open YouTube and then scroll down"
            setHintTextColor(AgentDesign.secondary); setTextColor(android.graphics.Color.WHITE)
            background = AgentDesign.bg(c, AgentDesign.surface)
            setPadding(AgentDesign.dp(c, 16), AgentDesign.dp(c, 14), AgentDesign.dp(c, 16), AgentDesign.dp(c, 14))
            maxLines = 4
        }
        AgentDesign.add(layout, command)
        AgentDesign.add(layout, AgentDesign.button(c, "Speak / stop listening", true) {
            if (listening) recognizer?.stopListening() else listen()
        })
        AgentDesign.add(layout, AgentDesign.button(c, "Review task plan") { submit(command.text.toString()) })
        AgentDesign.add(layout, AgentDesign.button(c, "Inspect media controls") { submit("inspect screen") })
        AgentDesign.add(layout, AgentDesign.button(c, "Model-assisted planning (optional)") { openModelDialog() })
        AgentDesign.add(layout, AgentDesign.button(c, "Cancel") { finishAndRemoveTask() })
        setContentView(ScrollView(c).apply { isFillViewport = true; addView(layout) })
    }
    private fun speechIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, getSharedPreferences(AgentPreferences.FILE, MODE_PRIVATE).getString(AgentPreferences.LANGUAGE, "am-ET"))
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    private fun listen() {
        if (VoiceAgentService.current?.overlayReady != true || submitted) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 702); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { externalSpeech(); return }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { if (listening) status.text = "Listening…" }
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) { if (listening) orb.level(rmsdB) }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() { if (listening) status.text = "Processing speech…" }
                    override fun onError(error: Int) {
                        if (!listening) return
                        endListening("Speech unavailable ($error). Try again or type.")
                    }
                    override fun onResults(results: Bundle?) {
                        if (!listening) return
                        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { command.setText(it) }
                        endListening("Review the transcript before running.")
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (listening) partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { command.setText(it) }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
            listening = true; orb.active = true; status.text = "Starting microphone…"
            recognizer?.startListening(speechIntent())
        } catch (_: RuntimeException) { endListening("Speech service unavailable."); externalSpeech() }
    }
    private fun endListening(message: String) { listening = false; orb.active = false; orb.level(0f); status.text = message }
    @Suppress("DEPRECATION")
    private fun externalSpeech() {
        try { startActivityForResult(speechIntent(), 701) }
        catch (_: RuntimeException) { status.text = "No speech provider. Type your command." }
    }
    @Deprecated("Platform speech activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 701 && resultCode == Activity.RESULT_OK) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { command.setText(it) }
            status.text = "Review the transcript before running."
        }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 702 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen()
        else if (requestCode == 702) status.text = "Microphone denied. You can still type."
    }
    private fun submit(value: String) {
        if (submitted || value.isBlank()) return
        if (listening) { endListening("Review your task."); recognizer?.cancel() }
        val plan = VoiceCommand.plan(value)
        if (plan == null) { status.text = "Unsupported or ambiguous task. Try open, scroll, home, back, play or pause."; return }
        review(plan)
    }
    private fun review(plan: List<VoiceCommand>) {
        if (isFinishing || isDestroyed || submitted) return
        AlertDialog.Builder(this).setTitle("Review task plan")
            .setMessage(plan.mapIndexed { i, action -> (i+1).toString()+". "+action.description() }.joinToString("\n"))
            .setNegativeButton("Cancel", null).setPositiveButton("Run") { _, _ ->
                val service = VoiceAgentService.current
                if (service?.overlayReady == true) { submitted = true; service.enqueue(plan, intent.getStringExtra("target")) }
                finishAndRemoveTask()
            }.show()
    }
    private fun openModelDialog() {
        if (listening) { endListening("Microphone paused."); recognizer?.cancel() }
        AgentModelPlanner.configureAndPlan(this, command.text.toString(), { status.text = it }, { review(it) })
    }
    override fun onStop() {
        if (listening) { endListening("Microphone paused."); recognizer?.cancel() }
        super.onStop()
    }
    override fun onDestroy() {
        recognizer?.destroy()
        if (isFinishing && !submitted) VoiceAgentService.current?.commandClosed()
        super.onDestroy()
    }
}
