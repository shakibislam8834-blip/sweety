package com.example.photoenhancer

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.sqrt

private const val MAX_INPUT_PIXELS = 3_000_000.0
private const val MAX_OUTPUT_PIXELS = 100_000_000.0
private val FACTORS = intArrayOf(1, 4, 10, 25, 50, 100)

class MainActivity : ComponentActivity() {
    private lateinit var image: ImageView
    private lateinit var info: TextView
    private lateinit var pickButton: Button
    private lateinit var enhanceButton: Button
    private lateinit var saveButton: Button
    private lateinit var sizeBox: Spinner
    private lateinit var blur: SeekBar
    private lateinit var light: SeekBar
    private lateinit var strength: SeekBar
    private var uri: Uri? = null
    private var original: Bitmap? = null
    private var result: Bitmap? = null

    private val picker = registerForActivityResult(PickVisualMedia()) { picked ->
        if (picked != null) { uri = picked; load(picked) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(b.left + 32, b.top + 32, b.right + 32, b.bottom + 32)
                insets
            }
        }
        image = ImageView(this)
        info = TextView(this).apply { text = "Choose a photo to begin" }
        sizeBox = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                FACTORS.map { "Save with $it× the pixels" })
        }
        blur = SeekBar(this).apply { max = 100; progress = 55 }
        light = SeekBar(this).apply { max = 100; progress = 40 }
        strength = SeekBar(this).apply { max = 100; progress = 50 }
        pickButton = button("Choose photo") {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        enhanceButton = button("Make portrait") { enhance() }
        saveButton = button("Save to gallery") { save() }

        root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(info)
        root.addView(sizeBox)
        listOf("Background blur" to blur, "Soft light" to light, "Clarity" to strength).forEach {
            root.addView(TextView(this).apply { text = it.first })
            root.addView(it.second)
        }
        listOf(pickButton, enhanceButton, saveButton).forEach { root.addView(it) }
        setContentView(root)
        setBusy(false)

        // Press and hold the picture to compare with the original
        image.setOnTouchListener { _, e ->
            if (result != null) when (e.action) {
                MotionEvent.ACTION_DOWN -> image.setImageBitmap(original)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> image.setImageBitmap(preview(result!!))
            }
            true
        }
    }

    private fun button(label: String, action: () -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action() } }

    private fun setBusy(busy: Boolean) {
        pickButton.isEnabled = !busy
        sizeBox.isEnabled = !busy
        enhanceButton.isEnabled = !busy && original != null
        saveButton.isEnabled = !busy && result != null
    }

    private fun preview(b: Bitmap): Bitmap {
        val f = 2000f / maxOf(b.width, b.height)
        return if (f >= 1) b else Bitmap.createScaledBitmap(
            b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun run(message: String, work: suspend () -> Unit) {
        setBusy(true)
        info.text = message
        lifecycleScope.launch {
            try { work() }
            catch (e: OutOfMemoryError) { info.text = "Not enough memory. Try a smaller photo." }
            catch (e: Exception) { info.text = "Failed: ${e.message}" }
            setBusy(false)
        }
    }

    private fun load(source: Uri) {
        original = null
        result = null
        run("Loading…") {
            var note = ""
            val bitmap = withContext(Dispatchers.IO) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, source)) { d, i, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = i.size.width
                    val h = i.size.height
                    val f = sqrt(MAX_INPUT_PIXELS / (w.toDouble() * h))
                    if (f < 1) {
                        d.setTargetSize((w * f).toInt().coerceAtLeast(1), (h * f).toInt().coerceAtLeast(1))
                        note = " (reduced from $w×$h for processing)"
                    }
                }
            }
            original = bitmap
            image.setImageBitmap(preview(bitmap))
            info.text = "${bitmap.width}×${bitmap.height}$note"
        }
    }

    private fun enhance() {
        val src = original ?: return
        val b = blur.progress / 100f
        val l = light.progress / 100f
        val c = strength.progress / 100f
        run("Creating portrait…") {
            val out = withContext(Dispatchers.Default) { Enhancer.portrait(src, b, l, c) }
            result = out
            image.setImageBitmap(preview(out))
            info.text = "Done. Hold the photo to see the original."
        }
    }

    private fun save() {
        val bitmap = result ?: return
        val pixels = bitmap.width.toDouble() * bitmap.height
        val side = sqrt(min(FACTORS[sizeBox.selectedItemPosition].toDouble(), MAX_OUTPUT_PIXELS / pixels))
        val w = (bitmap.width * side).toInt()
        val h = (bitmap.height * side).toInt()
        run("Saving $w×$h… large sizes can take minutes") {
            withContext(Dispatchers.IO) { write(bitmap, w, h) }
            info.text = "Saved $w×$h to Pictures/PhotoEnhancer"
        }
    }

    private fun write(bitmap: Bitmap, w: Int, h: Int) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "enhanced_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PhotoEnhancer")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val target = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create file")
        try {
            contentResolver.openOutputStream(target)!!.buffered().use {
                PngWriter.write(bitmap, w, h, it)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(target, values, null, null)
        } catch (e: Throwable) {
            contentResolver.delete(target, null, null)
            throw e
        }
    }
}
