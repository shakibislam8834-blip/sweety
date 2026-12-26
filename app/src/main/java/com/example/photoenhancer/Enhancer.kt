package com.example.photoenhancer

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions

object Enhancer {
    /** All amounts are 0..1. Face shape and features are never redrawn. */
    fun portrait(src: Bitmap, blur: Float, light: Float, clarity: Float): Bitmap {
        val w = src.width
        val h = src.height
        val segmenter = Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        val result = Tasks.await(segmenter.process(InputImage.fromBitmap(src, 0)))
        segmenter.close()
        check(result.width == w && result.height == h) { "Unexpected mask size" }
        val buf = result.buffer.apply { rewind() }
        val mask = FloatArray(w * h) { buf.float }
        check(mask.any { it > 0.5f }) { "No person found in this photo" }

        val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }

        // Background only (person made transparent), so the blur has no colour halo
        val bg = IntArray(w * h) {
            (((1 - mask[it]) * 255).toInt() shl 24) or (px[it] and 0xFFFFFF)
        }
        var small = Bitmap.createBitmap(bg, w, h, Bitmap.Config.ARGB_8888)
        val factor = 1 + (blur * 23).toInt()
        val tw = (w / factor).coerceAtLeast(1)
        val th = (h / factor).coerceAtLeast(1)
        while (small.width > tw || small.height > th) {
            small = Bitmap.createScaledBitmap(
                small, maxOf(tw, small.width / 2), maxOf(th, small.height / 2), true)
        }
        Bitmap.createScaledBitmap(small, w, h, true).getPixels(bg, 0, w, 0, 0, w, h)

        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val m = mask[i].coerceIn(0f, 1f)
            val l = px[if (x > 0) i - 1 else i]
            val r = px[if (x < w - 1) i + 1 else i]
            val u = px[if (y > 0) i - w else i]
            val d = px[if (y < h - 1) i + w else i]
            var color = 255 shl 24
            for (s in intArrayOf(16, 8, 0)) {
                val v = (px[i] shr s) and 255
                val n = ((l shr s) and 255) + ((r shr s) and 255) +
                        ((u shr s) and 255) + ((d shr s) and 255)
                var person = v + clarity * 0.6f * (v - n / 4f)
                // Soft lift in the midtones, slightly warm
                val warmth = if (s == 16) 1.15f else if (s == 0) 0.85f else 1f
                person = person.coerceIn(0f, 255f)
                person += light * 0.18f * warmth * person * (1 - person / 255f)
                val mixed = person * m + ((bg[i] shr s) and 255) * (1 - m)
                color = color or (mixed.toInt().coerceIn(0, 255) shl s)
            }
            out[i] = color
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
