package com.cobra.asistente

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cámara con CameraX: foto (con temporizador) y video. Todo se guarda en la galería. */
class CameraActivity : AppCompatActivity() {
    companion object { var current: CameraActivity? = null }

    private lateinit var previewView: PreviewView
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var front = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        previewView = PreviewView(this)
        setContentView(previewView)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        val cam = i.getStringExtra("cam") ?: ""
        val wantFront = when {
            cam.startsWith("front") -> true
            cam.startsWith("tras") -> false
            else -> front
        }
        val action = i.getStringExtra("action") ?: "abrir"
        val delay = i.getIntExtra("delay", 0)
        bind(wantFront) {
            when (action) {
                "foto" -> photo(delay)
                "grabar" -> record()
            }
        }
    }

    private fun bind(useFront: Boolean, then: () -> Unit) {
        if (recording != null && useFront == front) { then(); return }
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener(Runnable {
            val p = f.get()
            front = useFront
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val ic = ImageCapture.Builder().build()
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                .build()
            val vc = VideoCapture.withOutput(recorder)
            imageCapture = ic
            videoCapture = vc
            val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            p.unbindAll()
            try {
                p.bindToLifecycle(this, sel, preview, ic, vc)
            } catch (e: Exception) {
                toast("No se pudo abrir la cámara: " + e.message)
                return@Runnable
            }
            then()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stamp() = "COBRA_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun photo(delaySec: Int) {
        val ic = imageCapture ?: return
        Handler(Looper.getMainLooper()).postDelayed({
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Cobra")
            }
            val opts = ImageCapture.OutputFileOptions.Builder(
                contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
            ).build()
            ic.takePicture(opts, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    toast("Foto guardada en la galería")
                    CobraService.instance?.assistant?.say("Foto tomada.")
                }
                override fun onError(e: ImageCaptureException) { toast("Error al tomar la foto: " + e.message) }
            })
        }, delaySec * 1000L)
    }

    @SuppressLint("MissingPermission")
    private fun record() {
        val vc = videoCapture ?: return
        if (recording != null) return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Cobra")
        }
        val opts = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, opts)
        if (has(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            if (ev is VideoRecordEvent.Start) CobraService.instance?.setRecording(true)
            if (ev is VideoRecordEvent.Finalize) {
                CobraService.instance?.setRecording(false)
                recording = null
                toast("Video guardado en la galería")
            }
        }
    }

    fun stopRecording(): Boolean {
        val r = recording ?: return false
        r.stop()
        return true
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        recording?.stop()
        if (current === this) current = null
        super.onDestroy()
    }
}
