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

/**
 * Caches a single head window (default 64 KB) and single tail window (default 1 KB) in memory
 * so multi-parser probing (JPEG headers, HEIC boxes, SEFT, LIVE_, vivo/Apple paired checks)
 * executes in at most 2 underlying read syscalls per file.
 */
class CachedHeadTailByteSource(
    private val delegate: ByteSource,
    private val headCapacity: Int = 64 * 1024,
    private val tailCapacity: Int = 1024
) : ByteSource {
    override val length: Long = delegate.length

    private var headBuf: ByteArray? = null
    private var tailBuf: ByteArray? = null
    private var tailStart: Long = length

    private fun ensureHead(): ByteArray {
        headBuf?.let { return it }
        val size = minOf(headCapacity.toLong(), length).toInt().coerceAtLeast(0)
        val buf = delegate.readBytes(0L, size)
        headBuf = buf
        return buf
    }

    private fun ensureTail(): ByteArray {
        tailBuf?.let { return it }
        val size = minOf(tailCapacity.toLong(), length).toInt().coerceAtLeast(0)
        tailStart = (length - size).coerceAtLeast(0L)
        val buf = if (tailStart == 0L && headBuf != null && headBuf!!.size >= size) {
            headBuf!!.copyOfRange(0, size)
        } else {
            delegate.readBytes(tailStart, size)
        }
        tailBuf = buf
        return buf
    }

    override fun readAt(offset: Long, buffer: ByteArray, bufferOffset: Int, count: Int): Int {
        if (offset < 0L || offset >= length || count <= 0) return -1
        val endExclusive = minOf(offset + count.toLong(), length)
        val clampedCount = (endExclusive - offset).toInt()

        // Fast hit in head window
        if (offset < headCapacity && endExclusive <= headCapacity) {
            val head = ensureHead()
            if (endExclusive <= head.size) {
                System.arraycopy(head, offset.toInt(), buffer, bufferOffset, clampedCount)
                return clampedCount
            }
        }

        // Fast hit in tail window
        val effectiveTailStart = (length - tailCapacity).coerceAtLeast(0L)
        if (offset >= effectiveTailStart) {
            val tail = ensureTail()
            val relStart = (offset - tailStart).toInt()
            if (relStart >= 0 && relStart + clampedCount <= tail.size) {
                System.arraycopy(tail, relStart, buffer, bufferOffset, clampedCount)
                return clampedCount
            }
        }

        return delegate.readAt(offset, buffer, bufferOffset, clampedCount)
    }

    override fun close() {
        delegate.close()
    }
}
