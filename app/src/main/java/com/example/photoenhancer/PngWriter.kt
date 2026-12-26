package com.example.photoenhancer

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.floor

/** Upscales (bicubic) and writes a 300 DPI PNG row by row, so huge sizes fit in memory. */
object PngWriter {
    fun write(src: Bitmap, nw: Int, nh: Int, stream: OutputStream) {
        val out = DataOutputStream(stream)
        fun chunk(type: String, data: ByteArray, len: Int = data.size) {
            val name = type.toByteArray()
            val crc = CRC32().apply { update(name); update(data, 0, len) }
            out.writeInt(len); out.write(name); out.write(data, 0, len)
            out.writeInt(crc.value.toInt())
        }
        fun bytes(block: DataOutputStream.() -> Unit) =
            ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()

        out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        chunk("IHDR", bytes { writeInt(nw); writeInt(nh); write(byteArrayOf(8, 2, 0, 0, 0)) })
        chunk("pHYs", bytes { writeInt(11811); writeInt(11811); writeByte(1) })

        val idat = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) =
                chunk("IDAT", b.copyOfRange(off, off + len))
        }
        val deflater = Deflater(4)
        val zip = DeflaterOutputStream(idat, deflater, 65536)

        val w = src.width
        val h = src.height
        val input = IntArray(w)
        val cache = Array(4) { FloatArray(nw * 3) }
        val cached = IntArray(4) { -1 }

        fun weights(t: Float) = floatArrayOf(
            ((-0.5f * t + 1f) * t - 0.5f) * t,
            (1.5f * t - 2.5f) * t * t + 1f,
            ((-1.5f * t + 2f) * t + 0.5f) * t,
            (0.5f * t - 0.5f) * t * t)

        val xBase = IntArray(nw)
        val xWeight = Array(nw) { x ->
            val pos = (x + 0.5f) * w / nw - 0.5f
            xBase[x] = floor(pos).toInt()
            weights(pos - xBase[x])
        }

        fun row(y: Int): FloatArray {
            val slot = y % 4
            if (cached[slot] != y) {
                src.getPixels(input, 0, w, 0, y, w, 1)
                for (x in 0 until nw) for (c in 0 until 3) {
                    var sum = 0f
                    for (k in 0 until 4) {
                        val p = input[(xBase[x] + k - 1).coerceIn(0, w - 1)]
                        sum += xWeight[x][k] * ((p shr (16 - 8 * c)) and 255)
                    }
                    cache[slot][x * 3 + c] = sum
                }
                cached[slot] = y
            }
            return cache[slot]
        }

        val line = ByteArray(nw * 3 + 1)
        for (y in 0 until nh) {
            val pos = (y + 0.5f) * h / nh - 0.5f
            val base = floor(pos).toInt()
            val wt = weights(pos - base)
            val rows = Array(4) { row((base + it - 1).coerceIn(0, h - 1)) }
            for (i in 0 until nw * 3) {
                var v = 0f
                for (k in 0 until 4) v += wt[k] * rows[k][i]
                line[i + 1] = (v + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
            zip.write(line)
        }
        zip.finish()
        deflater.end()
        chunk("IEND", ByteArray(0))
        out.flush()
    }
}
