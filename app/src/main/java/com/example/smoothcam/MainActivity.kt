package com.example.smoothcam

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Button
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var btnPhoto: Button
    private lateinit var btnPortrait: Button
    private lateinit var btnVideo: Button
    private lateinit var btnFlash: Button
    private lateinit var btnShutter: ImageButton

    private var provider: ProcessCameraProvider? = null
    private var extManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var mode = 0 // 0 = photo, 1 = portrait, 2 = video
    private var flashMode = ImageCapture.FLASH_MODE_OFF
    private var scaled = false

    private val perms = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        btnPhoto = findViewById(R.id.btnPhoto)
        btnPortrait = findViewById(R.id.btnPortrait)
        btnVideo = findViewById(R.id.btnVideo)
        btnFlash = findViewById(R.id.btnFlash)
        btnShutter = findViewById(R.id.btnShutter)

        btnPhoto.setOnClickListener { setMode(0) }
        btnPortrait.setOnClickListener { setMode(1) }
        btnVideo.setOnClickListener { setMode(2) }
        btnShutter.setOnClickListener { if (mode == 2) toggleRecording() else takePhoto() }
        btnFlash.setOnClickListener { cycleFlash() }
        findViewById<Button>(R.id.btnFlip).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            bind()
        }

        val sgd = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val c = camera ?: return true
                val z = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                c.cameraControl.setZoomRatio(z * d.scaleFactor)
                scaled = true
                return true
            }
        })
        previewView.setOnTouchListener { _, e ->
            sgd.onTouchEvent(e)
            if (e.action == MotionEvent.ACTION_DOWN) scaled = false
            if (e.action == MotionEvent.ACTION_UP && !scaled) {
                val pt = previewView.meteringPointFactory.createPoint(e.x, e.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(pt).build())
            }
            true
        }

        if (perms.all { granted(it) }) startCamera()
        else ActivityCompat.requestPermissions(this, perms, 10)
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (granted(Manifest.permission.CAMERA)) startCamera()
        else { Toast.makeText(this, "Camera permission chahiye", Toast.LENGTH_LONG).show(); finish() }
    }

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val p = f.get()
            provider = p
            val ef = ExtensionsManager.getInstanceAsync(this, p)
            ef.addListener({
                extManager = ef.get()
                bind()
            }, ContextCompat.getMainExecutor(this))
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setMode(m: Int) {
        if (recording != null) return
        mode = m
        bind()
    }

    private fun bind() {
        val p = provider ?: return
        var selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

        if (mode == 1) {
            val em = extManager
            if (em != null && em.isExtensionAvailable(selector, ExtensionMode.BOKEH)) {
                selector = em.getExtensionEnabledCameraSelector(selector, ExtensionMode.BOKEH)
            } else {
                Toast.makeText(this, "Is phone pe hardware portrait (bokeh) support nahi hai", Toast.LENGTH_LONG).show()
                mode = 0
            }
        }

        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(flashMode)
            .build()
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD,
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
            .build()
        videoCapture = VideoCapture.withOutput(recorder)

        try {
            p.unbindAll()
            camera = if (mode == 2)
                p.bindToLifecycle(this, selector, preview, videoCapture)
            else
                p.bindToLifecycle(this, selector, preview, imageCapture)
        } catch (e: Exception) {
            Toast.makeText(this, "Camera error: ${e.message}", Toast.LENGTH_LONG).show()
        }
        updateModeUi()
    }

    private fun updateModeUi() {
        val on = 0xFFFFD400.toInt(); val off = 0xFFFFFFFF.toInt()
        btnPhoto.setTextColor(if (mode == 0) on else off)
        btnPortrait.setTextColor(if (mode == 1) on else off)
        btnVideo.setTextColor(if (mode == 2) on else off)
    }

    private fun cycleFlash() {
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        imageCapture?.flashMode = flashMode
        btnFlash.text = when (flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> "⚡ AUTO"
            ImageCapture.FLASH_MODE_ON -> "⚡ ON"
            else -> "⚡ OFF"
        }
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/SmoothCam")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv).build()
        ic.takePicture(opts, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(o: ImageCapture.OutputFileResults) {
                    Toast.makeText(this@MainActivity, "Photo saved", Toast.LENGTH_SHORT).show()
                }
                override fun onError(e: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            })
    }

    @SuppressLint("MissingPermission")
    private fun toggleRecording() {
        val vc = videoCapture ?: return
        val cur = recording
        if (cur != null) { cur.stop(); return }

        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/SmoothCam")
        }
        val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, out)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()

        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            if (ev is VideoRecordEvent.Start) {
                btnShutter.alpha = 0.5f
            } else if (ev is VideoRecordEvent.Finalize) {
                recording = null
                btnShutter.alpha = 1f
                Toast.makeText(this, if (ev.hasError()) "Video error" else "Video saved", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
