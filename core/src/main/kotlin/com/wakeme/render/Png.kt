package com.wakeme.render

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 最小 PNG 编码器。只依赖 java.util.zip，Android 上同样可用，
 * 所以预览图和头显里的截图走同一条路。
 */
object Png {

    fun write(file: File, width: Int, height: Int, argb: IntArray) {
        file.parentFile?.mkdirs()
        val raw = ByteArrayOutputStream(width * height * 3 + height)
        for (y in 0 until height) {
            raw.write(0) // filter: none
            val row = y * width
            for (x in 0 until width) {
                val c = argb[row + x]
                raw.write((c shr 16) and 0xFF)
                raw.write((c shr 8) and 0xFF)
                raw.write(c and 0xFF)
            }
        }

        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw.toByteArray())
        deflater.finish()
        val zbuf = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(chunk)
            zbuf.write(chunk, 0, n)
        }
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream()
        ihdr.write(int32(width))
        ihdr.write(int32(height))
        ihdr.write(8)  // bit depth
        ihdr.write(2)  // color type: truecolor
        ihdr.write(0)
        ihdr.write(0)
        ihdr.write(0)
        writeChunk(out, "IHDR", ihdr.toByteArray())
        writeChunk(out, "IDAT", zbuf.toByteArray())
        writeChunk(out, "IEND", ByteArray(0))

        file.writeBytes(out.toByteArray())
    }

    private fun int32(v: Int) = byteArrayOf(
        (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte(),
    )

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(int32(data.size))
        val t = type.toByteArray(Charsets.US_ASCII)
        out.write(t)
        out.write(data)
        val crc = CRC32()
        crc.update(t)
        crc.update(data)
        out.write(int32(crc.value.toInt()))
    }
}