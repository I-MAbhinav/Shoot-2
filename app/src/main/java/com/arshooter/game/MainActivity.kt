package com.arshooter.game

import android.Manifest
import android.app.AlertDialog
import android.widget.EditText
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.widget.Button
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.util.concurrent.Executors

class Frame(val image: Bitmap, val people: List<RectF>, val time: Long)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var preview: PreviewView
    private lateinit var hud: Hud
    private lateinit var detector: ObjectDetector
    private var lastShot = 0L
    private var reloading = false
    private var healing = false
    private var team = "RED"
    private var host: Host? = null
    private var client: Client? = null

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) { startCamera(); chooseTeam() } else hud.show("Camera permission chahiye")
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = PreviewView(this)
        hud = Hud(this)
        val root = FrameLayout(this)
        root.addView(preview)
        root.addView(hud)
        addButton(root, "FIRE", Gravity.BOTTOM or Gravity.END) { fire() }
        addButton(root, "RELOAD", Gravity.BOTTOM or Gravity.START) { reload() }
        addButton(root, "HEAL", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL) { heal() }
        setContentView(root)

        detector = ObjectDetector.createFromOptions(this,
            ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder()
                    .setModelAssetPath("efficientdet_lite0.tflite").build())
                .setRunningMode(RunningMode.IMAGE)
                .setCategoryAllowlist(listOf("person"))
                .setScoreThreshold(0.4f)
                .setMaxResults(4)
                .build())
        askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun addButton(root: FrameLayout, label: String, place: Int, action: () -> Unit) {
        val d = resources.displayMetrics.density
        val button = Button(this).apply { text = label; setOnClickListener { action() } }
        val size = FrameLayout.LayoutParams((96 * d).toInt(), (80 * d).toInt(), place)
        size.setMargins((16 * d).toInt(), 0, (16 * d).toInt(), (64 * d).toInt())
        root.addView(button, size)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val camera = future.get()
            val view = Preview.Builder().build()
            view.setSurfaceProvider(preview.surfaceProvider)
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(worker) { proxy -> proxy.use { analyse(it) } }
            camera.unbindAll()
            camera.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, view, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyse(proxy: ImageProxy) {
        val raw = proxy.toBitmap()
        val turn = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()) }
        val image = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
        val people = detector.detect(BitmapImageBuilder(image).build())
            .detections().map { it.boundingBox() }
        val frame = Frame(image, people, SystemClock.elapsedRealtime())
        runOnUiThread { hud.frame = frame; hud.invalidate() }
    }

    private fun fire() {
        val now = SystemClock.elapsedRealtime()
        if (reloading || healing || now - lastShot < 400) return
        if (hud.myHp == 0) return hud.show("Aap OUT ho")
        if (hud.ammo == 0) return hud.show("RELOAD karo")
        lastShot = now
        hud.ammo--

        val frame = hud.frame?.takeIf { now - it.time < 500 } ?: return hud.show("MISS")
        val x = frame.image.width / 2f
        val y = frame.image.height / 2f
        val target = frame.people.filter { it.contains(x, y) }
            .maxByOrNull { it.width() * it.height() } ?: return hud.show("MISS")
        val color = vestColor(frame.image, target) ?: return hud.show("Vest color nahi dikha")
        if (color == team) return hud.show("Ye aapka hi color hai")
        val part = if (y < target.top + target.height() * 0.22f) "H" else "B"
        client?.send("SHOT $color $part")
    }

    private fun heal() {
        if (healing || hud.myHp == 0 || hud.myHp == 100 || hud.medkits == 0) return
        healing = true
        hud.show("Healing... 4 sec")
        hud.postDelayed({
            healing = false
            client?.send("HEAL")
            hud.show("")
        }, 4000)
    }

    private fun chooseTeam() {
        val teams = arrayOf("RED", "BLUE", "GREEN", "YELLOW")
        AlertDialog.Builder(this).setTitle("Apni vest ka color")
            .setItems(teams) { _, i -> team = teams[i]; chooseMode() }
            .setCancelable(false).show()
    }

    private fun chooseMode() {
        val input = EditText(this).apply { hint = "Join ke liye host ka IP" }
        AlertDialog.Builder(this).setTitle("Match").setView(input).setCancelable(false)
            .setPositiveButton("JOIN") { _, _ -> connect(input.text.toString().trim()) }
            .setNegativeButton("HOST") { _, _ ->
                host?.close()
                runCatching { host = Host() }
                    .onSuccess { hud.info = "HOST IP: " + localIps(); connect("127.0.0.1") }
                    .onFailure { hud.show("Host start nahi hua, app dobara kholo") }
            }.show()
    }

    private fun connect(ip: String) {
        client?.close()
        client = Client(ip, team) { line -> runOnUiThread { receive(line) } }
    }

    private fun receive(line: String) {
        val p = line.split(" ")
        when (p[0]) {
            "STATE" -> {
                val before = hud.myHp
                hud.health.clear()
                p.drop(1).filter { it.isNotEmpty() }.forEach {
                    val (name, hp, kits) = it.split(":")
                    hud.health[name] = hp.toInt()
                    if (name == team) { hud.myHp = hp.toInt(); hud.medkits = kits.toInt() }
                }
                if (hud.myHp < before) {
                    hud.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    hud.damaged()
                }
                hud.invalidate()
            }
            "HIT" -> hud.show("HIT ${p[1]} -${p[2]}")
            "ABSENT" -> hud.show("${p[1]} match me nahi hai")
            "FULL" -> { client?.close(); hud.show("Ye color liya hua hai"); chooseTeam() }
            "LOST" -> { hud.show("Connection nahi hua"); chooseMode() }
        }
    }

    private fun reload() {
        if (reloading) return
        reloading = true
        hud.show("Reloading...")
        hud.postDelayed({ hud.ammo = 30; reloading = false; hud.show("Ready") }, 2000)
    }

    // Chest area ke pixels dekh kar vest ka color pehchanta hai
    private fun vestColor(image: Bitmap, box: RectF): String? {
        val votes = HashMap<String, Int>()
        val hsv = FloatArray(3)
        for (i in 0 until 20) for (j in 0 until 20) {
            val x = (box.left + box.width() * (0.35f + 0.3f * i / 20)).toInt()
            val y = (box.top + box.height() * (0.25f + 0.25f * j / 20)).toInt()
            if (x !in 0 until image.width || y !in 0 until image.height) continue
            Color.colorToHSV(image.getPixel(x, y), hsv)
            if (hsv[1] < 0.45f || hsv[2] < 0.25f) continue
            val name = when (hsv[0].toInt()) {
                in 0..12, in 340..360 -> "RED"
                in 42..70 -> "YELLOW"
                in 80..165 -> "GREEN"
                in 195..255 -> "BLUE"
                else -> continue
            }
            votes[name] = (votes[name] ?: 0) + 1
        }
        return votes.maxByOrNull { it.value }?.takeIf { it.value > 100 }?.key
    }

    override fun onDestroy() {
        worker.execute { detector.close() }
        worker.shutdown()
        client?.close()
        host?.close()
        super.onDestroy()
    }
}
