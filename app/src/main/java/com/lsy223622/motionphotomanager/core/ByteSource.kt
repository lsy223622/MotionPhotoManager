package com.lsy223622.motionphotomanager.core

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access read-only byte source usable both on pure JVM (unit tests)
 * and on Android (FileChannel from AssetFileDescriptor / ParcelFileDescriptor).
 */
interface ByteSource : Closeable {
    val length: Long

    fun readAt(
        offset: Long,
        buffer: ByteArray,
        bufferOffset: Int = 0,
        count: Int = buffer.size - bufferOffset
    ): Int

    fun readBytes(offset: Long, count: Int): ByteArray {
        if (offset < 0L || offset >= length || count <= 0) return ByteArray(0)
        val clamped = minOf(count.toLong(), length - offset).toInt()
        val out = ByteArray(clamped)
        var total = 0
        while (total < clamped) {
            val read = readAt(offset + total, out, total, clamped - total)
            if (read <= 0) break
            total += read
        }
        return if (total == clamped) out else out.copyOf(total)
    }
}

class ByteArraySource(private val data: ByteArray) : ByteSource {
    override val length: Long = data.size.toLong()

    override fun readAt(offset: Long, buffer: ByteArray, bufferOffset: Int, count: Int): Int {
        if (offset < 0L || offset >= length || count <= 0) return -1
        val available = (length - offset).toInt()
        val toCopy = minOf(count, available)
        System.arraycopy(data, offset.toInt(), buffer, bufferOffset, toCopy)
        return toCopy
    }

    override fun close() = Unit
}

class FileByteSource(file: File) : ByteSource {
    private val raf = RandomAccessFile(file, "r")
    private val channel: FileChannel = raf.channel
    override val length: Long = channel.size()

    override fun readAt(offset: Long, buffer: ByteArray, bufferOffset: Int, count: Int): Int {
        if (offset < 0L || offset >= length || count <= 0) return -1
        val bb = ByteBuffer.wrap(buffer, bufferOffset, count)
        var total = 0
        var pos = offset
        while (bb.hasRemaining() && pos < length) {
            val read = channel.read(bb, pos)
            if (read <= 0) break
            total += read
            pos += read
        }
        return if (total == 0) -1 else total
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { raf.close() }
    }
}

class FileChannelByteSource(
    private val channel: FileChannel,
    override val length: Long = channel.size(),
    private val owner: Closeable? = null
) : ByteSource {
    override fun readAt(offset: Long, buffer: ByteArray, bufferOffset: Int, count: Int): Int {
        if (offset < 0L || offset >= length || count <= 0) return -1
        val bb = ByteBuffer.wrap(buffer, bufferOffset, count)
        var total = 0
        var pos = offset
        while (bb.hasRemaining() && pos < length) {
            val read = channel.read(bb, pos)
            if (read <= 0) break
            total += read
            pos += read
        }
        return if (total == 0) -1 else total
    }

    override fun close() {
        runCatching { owner?.close() }
    }
}
