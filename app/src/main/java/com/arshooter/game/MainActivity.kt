package com.arshooter.game

import android.Manifest
import android.app.AlertDialog
import android.media.AudioManager
import android.media.SoundPool
import android.widget.EditText
import android.graphics.*
import android.os.Bundle
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.math.hypot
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

class Person(val box: RectF, val head: PointF, val headR: Float, val color: Int?)
class Frame(val image: Bitmap, val people: List<Person>, val time: Long)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var preview: PreviewView
    private lateinit var hud: Hud
    private lateinit var detector: ObjectDetector
    private var lastShot = 0L
    private var reloading = false
    private var healing = false
    private lateinit var pose: PoseLandmarker
    @Volatile private var known: List<Int> = emptyList()
    private var team = 0
    private val sounds = SoundPool.Builder().setMaxStreams(4).build()
    private var shot = 0
    private lateinit var fireButton: Button
    private var host: Host? = null
    private var client: Client? = null

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) { startCamera(); resetScan() } else hud.show("Camera permission chahiye")
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = PreviewView(this)
        hud = Hud(this)
        val root = FrameLayout(this)
        root.addView(preview)
        root.addView(hud)
        fireButton = addButton(root, "FIRE", Gravity.BOTTOM or Gravity.END) { fire() }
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
        pose = PoseLandmarker.createFromOptions(this,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task").build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumPoses(4)
                .build())
        volumeControlStream = AudioManager.STREAM_MUSIC
        shot = sounds.load(this, R.raw.shot, 1)
        askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun addButton(root: FrameLayout, label: String, place: Int, action: () -> Unit): Button {
        val d = resources.displayMetrics.density
        val button = Button(this).apply { text = label; setOnClickListener { action() } }
        val size = FrameLayout.LayoutParams((96 * d).toInt(), (80 * d).toInt(), place)
        size.setMargins((16 * d).toInt(), 0, (16 * d).toInt(), (64 * d).toInt())
        root.addView(button, size)
        return button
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
        val mp = BitmapImageBuilder(image).build()
        val boxes = detector.detect(mp).detections().map { it.boundingBox() }
        val poses = runCatching { pose.detect(mp).landmarks() }.getOrDefault(emptyList())
        val people = boxes.map { person(image, it, poses) }
        val frame = Frame(image, people, SystemClock.elapsedRealtime())
        runOnUiThread { hud.frame = frame; hud.invalidate() }
    }

    private fun resetScan() {
        team = 0
        fireButton.text = "SCAN"
        hud.show("Apni vest par crosshair rakho, SCAN dabao")
    }

    private fun scan() {
        val image = hud.frame?.image ?: return hud.show("Camera chalu hone do")
        val w = image.width.toFloat()
        val h = image.height.toFloat()
        team = sample(image, w * 0.45f, h * 0.45f, w * 0.1f, h * 0.1f) ?: return
        hud.myColor = team
        fireButton.text = "FIRE"
        hud.show("")
        chooseMode()
    }

    private fun fire() {
        if (team == 0) return scan()
        val now = SystemClock.elapsedRealtime()
        if (reloading || healing || now - lastShot < 400) return
        if (hud.myHp == 0) return hud.show("Aap OUT ho")
        if (hud.ammo == 0) return hud.show("RELOAD karo")
        lastShot = now
        hud.ammo--
        sounds.play(shot, 1f, 1f, 1, 0, 1f)

        val frame = hud.frame?.takeIf { now - it.time < 500 } ?: return hud.show("MISS")
        val x = frame.image.width / 2f
        val y = frame.image.height / 2f
        val target = frame.people.filter { it.box.contains(x, y) }
            .maxByOrNull { it.box.width() * it.box.height() } ?: return hud.show("MISS")
        val color = target.color ?: return hud.show("Color pehchana nahi gaya")
        if (color == team) return hud.show("Ye aapka hi color hai")
        val part = if (hypot(x - target.head.x, y - target.head.y) < target.headR) "H" else "B"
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

    private fun chooseMode() {
        val input = EditText(this).apply { hint = "Join ke liye host ka IP" }
        AlertDialog.Builder(this).setTitle("Aapka color: " + colorName(team)).setView(input).setCancelable(false)
            .setNeutralButton("RESCAN") { _, _ -> resetScan() }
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
                    val (id, hp, kits) = it.split(":")
                    hud.health[id.toInt()] = hp.toInt()
                    if (id.toInt() == team) { hud.myHp = hp.toInt(); hud.medkits = kits.toInt() }
                }
                known = hud.health.keys.toList()
                if (hud.myHp < before) {
                    hud.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    hud.damaged()
                }
                hud.invalidate()
            }
            "YOU" -> { team = p[1].toInt(); hud.myColor = team }
            "HIT" -> hud.show("HIT " + colorName(p[1].toInt()) + " -" + p[2])
            "ABSENT" -> hud.show(colorName(p[1].toInt()) + " match me nahi hai")
            "SIMILAR" -> { client?.close(); resetScan(); hud.show("Color milta-julta hai, doosri vest scan karo") }
            "LOST" -> { hud.show("Connection nahi hua"); chooseMode() }
        }
    }

    private fun reload() {
        if (reloading) return
        reloading = true
        hud.show("Reloading...")
        hud.postDelayed({ hud.ammo = 30; reloading = false; hud.show("Ready") }, 2000)
    }

    private fun median(pixels: List<Int>): Int? {
        if (pixels.isEmpty()) return null
        fun mid(part: (Int) -> Int) = pixels.map(part).sorted()[pixels.size / 2]
        return Color.rgb(mid { Color.red(it) }, mid { Color.green(it) }, mid { Color.blue(it) })
    }

    private fun sample(image: Bitmap, left: Float, top: Float, w: Float, h: Float): Int? {
        val pixels = ArrayList<Int>()
        for (i in 0 until 20) for (j in 0 until 20) {
            val x = (left + w * i / 20).toInt()
            val y = (top + h * j / 20).toInt()
            if (x in 0 until image.width && y in 0 until image.height) pixels.add(image.getPixel(x, y))
        }
        return median(pixels)
    }

    // Pose ke kandhe aur kamar ke beech ke hisse ka color
    private fun torsoColor(image: Bitmap, l: List<NormalizedLandmark>): Int? {
        val pixels = ArrayList<Int>()
        for (i in 0 until 12) for (j in 0 until 12) {
            val u = 0.2f + 0.6f * i / 11
            val v = 0.1f + 0.7f * j / 11
            val topX = l[11].x() + (l[12].x() - l[11].x()) * u
            val topY = l[11].y() + (l[12].y() - l[11].y()) * u
            val botX = l[23].x() + (l[24].x() - l[23].x()) * u
            val botY = l[23].y() + (l[24].y() - l[23].y()) * u
            val x = ((topX + (botX - topX) * v) * image.width).toInt()
            val y = ((topY + (botY - topY) * v) * image.height).toInt()
            if (x in 0 until image.width && y in 0 until image.height) pixels.add(image.getPixel(x, y))
        }
        return median(pixels)
    }

    // Sabse nazdeeki registered color, par tabhi jab saaf farq ho
    private fun match(seen: Int?): Int? {
        if (seen == null) return null
        val ranked = known.sortedBy { colorDistance(it, seen) }
        val best = ranked.firstOrNull() ?: return null
        val d = colorDistance(best, seen)
        val gap = ranked.getOrNull(1)?.let { colorDistance(it, seen) - d } ?: 1f
        return if (d < MATCH && gap > 0.08f) best else null
    }

    private fun person(image: Bitmap, b: RectF, poses: List<List<NormalizedLandmark>>): Person {
        val w = image.width
        val h = image.height
        val l = poses.firstOrNull { p ->
            b.contains((p[11].x() + p[12].x() + p[23].x() + p[24].x()) / 4 * w,
                (p[11].y() + p[12].y() + p[23].y() + p[24].y()) / 4 * h)
        }
        val boxColor = { sample(image, b.left + b.width() * 0.35f, b.top + b.height() * 0.25f,
            b.width() * 0.3f, b.height() * 0.25f) }
        if (l == null) return Person(b, PointF(b.centerX(), b.top + b.height() * 0.1f),
            b.height() * 0.1f, match(boxColor()))
        val shoulders = hypot((l[11].x() - l[12].x()) * w, (l[11].y() - l[12].y()) * h)
        return Person(b, PointF(l[0].x() * w, l[0].y() * h),
            maxOf(shoulders * 0.6f, b.height() * 0.06f), match(torsoColor(image, l) ?: boxColor()))
    }

    override fun onDestroy() {
        worker.execute { detector.close(); pose.close() }
        worker.shutdown()
        client?.close()
        host?.close()
        sounds.release()
        super.onDestroy()
    }
}
