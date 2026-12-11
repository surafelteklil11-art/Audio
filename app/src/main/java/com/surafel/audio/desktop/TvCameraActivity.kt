package com.surafel.audio.desktop

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File

class TvCameraActivity : DesktopPage() {
    companion object {
        fun request(context: Context, displayId: Int) = Intent(context, TvCameraActivity::class.java).putExtra(DesktopRoutes.TARGET, displayId)
    }

    private lateinit var finder: PreviewView
    private lateinit var status: TextView
    private lateinit var shutter: TextView
    private lateinit var flip: TextView
    private var provider: ProcessCameraProvider? = null
    private var capture: ImageCapture? = null
    private var boundPreview: Preview? = null
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else denied()
    }
    private var front = false
    private var saving = false
    private var generation = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val target = intent.getIntExtra(DesktopRoutes.TARGET, DesktopRoutes.current(this))
        if (DesktopRoutes.current(this) != target) { finish(); return }
        if (target == Display.DEFAULT_DISPLAY) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        front = state?.getBoolean("front") ?: false
        val root = column()
        root.addView(TvScreenFit.clockStrip(this, "Camera"), LinearLayout.LayoutParams(-1, TvScreenFit.stripHeight(this)))
        val stage = FrameLayout(this)
        root.grow(stage)
        finder = PreviewView(this).apply {
            contentDescription = "Live TV camera preview"
            // A TextureView is part of the composited frame sent by a screen mirror.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        stage.addView(finder, FrameLayout.LayoutParams(-1, -1))
        status = text("Starting camera…", 15, LIGHT).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = shape(PANEL)
        }
        stage.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val controls = column()
        controls.block(action("Desk") { finish() })
        shutter = action("Photo", true) { takePhoto() }
        shutter.isEnabled = false
        controls.block(shutter, 4)
        flip = action("Flip") { front = !front; bind() }
        flip.visibility = View.GONE
        controls.block(flip, 4)
        stage.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(6) })
        surface(root, true)
        finder.previewStreamState.observe(this) { stream ->
            val live = stream == PreviewView.StreamState.STREAMING
            if (live) status.visibility = View.GONE
            shutter.isEnabled = live && !saving && capture != null
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else if (state == null) permissionRequest.launch(Manifest.permission.CAMERA)
        else denied()
    }

    private fun denied() {
        show("Allow camera access")
        status.isFocusable = true
        status.setOnClickListener {
            if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            } else permissionRequest.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::finder.isInitialized && provider == null && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
    }

    private var starting = false
    private fun start() {
        if (starting || provider != null) return
        starting = true
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            starting = false
            if (!isDestroyed && !isFinishing) {
                runCatching { future.get() }.onSuccess {
                    provider = it
                    finder.post { if (!isDestroyed && !isFinishing) bind() }
                }.onFailure { show("Camera unavailable on this device.") }
            }
        }, mainExecutorCompat())
    }

    private fun mainExecutorCompat() = ContextCompat.getMainExecutor(this)

    private fun show(message: String) { status.text = message; status.visibility = View.VISIBLE }

    private fun bind() {
        val source = provider ?: return
        val owner = ++generation
        boundPreview?.let { source.unbind(it) }
        capture?.let { source.unbind(it) }
        boundPreview = null
        capture = null
        shutter.isEnabled = false
        show("Starting camera…")
        status.setOnClickListener(null)
        try {
            val hasFront = source.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
            val hasBack = source.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
            if (!hasFront && !hasBack) { show("No camera is available."); return }
            front = hasFront && (front || !hasBack)
            flip.visibility = if (hasFront && hasBack) View.VISIBLE else View.GONE
            val which = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val rotation = finder.display?.rotation ?: windowManager.defaultDisplay.rotation
            val preview = Preview.Builder().setTargetRotation(rotation).build()
            preview.setSurfaceProvider(finder.surfaceProvider)
            val photo = ImageCapture.Builder().setTargetRotation(rotation)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val useCases = UseCaseGroup.Builder().addUseCase(preview).addUseCase(photo)
            finder.viewPort?.let { useCases.setViewPort(it) }
            val camera = source.bindToLifecycle(this, which, useCases.build())
            boundPreview = preview
            capture = photo
            camera.cameraInfo.cameraState.observe(this) { current ->
                if (owner == generation && current.error != null) show("Camera busy or unavailable. Close other camera apps and reopen TV Camera.")
            }
        } catch (_: Exception) { show("Camera unavailable. Check camera access and reopen TV Camera.") }
    }

    private fun takePhoto() {
        val photo = capture ?: return
        if (saving || finder.previewStreamState.value != PreviewView.StreamState.STREAMING) return
        val name = "AudioDesk-${System.currentTimeMillis()}.jpg"
        val output = if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Audio Desk")
            }
            ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
        } else {
            val dir = getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: run { message("Photo storage unavailable."); return }
            ImageCapture.OutputFileOptions.Builder(File(dir, name)).build()
        }
        saving = true
        shutter.isEnabled = false
        photo.takePicture(output, mainExecutorCompat(), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) = done(if (Build.VERSION.SDK_INT >= 29) "Photo saved to Pictures/Audio Desk." else "Photo saved to the app’s Pictures folder.")
            override fun onError(error: ImageCaptureException) = done("Could not save this photo.")
            private fun done(text: String) {
                saving = false
                if (!isDestroyed) { shutter.isEnabled = finder.previewStreamState.value == PreviewView.StreamState.STREAMING; message(text) }
            }
        })
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean("front", front) }
}
