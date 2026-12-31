package app.beefdroid.core

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.util.Base64

/**
 * Finds the cover inside a song, reading no more of it than necessary. Knows ID3v2 (MP3), FLAC, MP4 (M4A) and
 * Ogg (Vorbis, Opus). Pictures and tags bigger than [limit] bytes are left alone.
 */
class EmbeddedPicture private constructor(stream: InputStream, private val limit: Int) {
    private val input = DataInputStream(stream)
    private var front: ByteArray? = null
    private var other: ByteArray? = null

    /** Prefers the front cover to pictures of other kinds, such as the artist or an icon. */
    private fun found(type: Int, data: ByteArray) {
        if (data.isEmpty()) return
        if (type == FRONT) { if (front == null) front = data } else if (other == null) other = data
    }

    private fun read(size: Int): ByteArray {
        if (size < 0 || size > limit) throw EOFException()
        return ByteArray(size).also(input::readFully)
    }

    private fun skip(size: Long) {
        var left = size
        while (left > 0) {
            val n = input.skip(left)
            if (n > 0) left -= n else { input.readByte(); left-- }
        }
    }

    private fun search() {
        val start = ByteArray(8).also(input::readFully)
        when {
            start.text(0, 3) == "ID3" -> id3(start)
            start.text(0, 4) == "fLaC" -> flac(start)
            start.text(0, 4) == "OggS" -> ogg(start)
            start.text(4, 4) == "ftyp" -> mp4(start)
        }
    }

    // --- MP3 ---

    private fun id3(start: ByteArray) {
        val version = start[3].toInt()
        val flags = start[5].toInt()
        val rest = ByteArray(2).also(input::readFully)
        val size = (start.u8(6) shl 21) or (start.u8(7) shl 14) or (rest.u8(0) shl 7) or rest.u8(1)
        var tag = read(size)
        // Version 2.4 does this for each frame instead
        if (flags and 0x80 != 0 && version < 4) tag = synchronize(tag)
        var at = 0
        if (flags and 0x40 != 0 && version > 2) at = if (version == 4) tag.syncSafe(0) else tag.u32(0) + 4
        val header = if (version == 2) 6 else 10
        while (at >= 0 && at + header <= tag.size && tag[at] != 0.toByte()) {
            val length = when (version) {
                2 -> tag.u24(at + 3)
                4 -> frameSize(tag, at)
                else -> tag.u32(at + 4)
            }
            val from = at + header
            if (length < 0 || length > tag.size - from) return
            if (version == 2 && tag.text(at, 3) == "PIC") picture(tag.copyOfRange(from, from + length), true)
            if (version > 2 && tag.text(at, 4) == "APIC") {
                val format = tag.u8(at + 9)
                var data = tag.copyOfRange(from, from + length)
                if (version == 4) {
                    if (format and 0x0C == 0) {
                        if (format and 0x01 != 0 && data.size > 4) data = data.copyOfRange(4, data.size)
                        if (format and 0x02 != 0) data = synchronize(data)
                        picture(data, false)
                    }
                } else if (format and 0xC0 == 0) picture(data, false)
            }
            if (front != null) return
            at = from + length
        }
    }

    /** Some programs write version 2.4 with the plain numbers of 2.3. The next frame tells which it is. */
    private fun frameSize(tag: ByteArray, at: Int): Int {
        fun fits(size: Int): Boolean {
            val next = at + 10L + size
            return size >= 0 && (next == tag.size.toLong() || next < tag.size && (tag[next.toInt()] == 0.toByte() || tag[next.toInt()] in 48..90))
        }
        val safe = tag.syncSafe(at + 4)
        val plain = tag.u32(at + 4)
        return if (!fits(safe) && fits(plain)) plain else safe
    }

    private fun synchronize(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var i = 0
        while (i < data.size) {
            out.write(data[i].toInt())
            if (data[i] == 0xFF.toByte() && i + 1 < data.size && data[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    private fun picture(frame: ByteArray, old: Boolean) {
        val wide = frame.u8(0) == 1 || frame.u8(0) == 2
        var at = 1
        val link: Boolean
        if (old) { link = frame.text(1, 3) == "-->"; at = 4 }
        else {
            while (at < frame.size && frame[at] != 0.toByte()) at++
            link = frame.text(1, at - 1) == "-->"
            at++
        }
        val type = frame.u8(at++)
        // The description
        if (wide) { while (at + 1 < frame.size && (frame[at] != 0.toByte() || frame[at + 1] != 0.toByte())) at += 2; at += 2 }
        else { while (at < frame.size && frame[at] != 0.toByte()) at++; at++ }
        if (!link && at < frame.size) found(type, frame.copyOfRange(at, frame.size))
    }

    // --- FLAC ---

    private fun flac(start: ByteArray) {
        var header = start.copyOfRange(4, 8)
        while (true) {
            val size = header.u24(1)
            if (header.u8(0) and 0x7F == 6 && size <= limit) flacPicture(read(size)) else skip(size.toLong())
            if (front != null || header.u8(0) and 0x80 != 0) return
            header = read(4)
        }
    }

    private fun flacPicture(block: ByteArray) {
        val type = block.u32(0)
        var at = 8 + block.u32(4)
        at += 4 + block.u32(at) + 16
        val size = block.u32(at)
        if (at >= 0 && size > 0 && size <= block.size - at - 4) found(type, block.copyOfRange(at + 4, at + 4 + size))
    }

    // --- MP4 ---

    private fun mp4(start: ByteArray) {
        skip(start.u32(0) - 8L)
        while (true) {
            val header = ByteArray(8).also(input::readFully)
            val size = if (header.u32(0) == 1) input.readLong() - 16 else (header.u32(0).toLong() and 0xFFFFFFFFL) - 8
            when (header.text(4, 4)) {
                "moov" -> {
                    if (size > limit + 4_000_000L) return
                    val data = ByteArray(size.toInt()).also(input::readFully)
                    return atoms(data, 0, data.size, listOf("udta", "meta", "ilst", "covr", "data"))
                }
                // The tags come after the music, so the whole file would have to be read
                "mdat" -> return
            }
            if (size < 0) return
            skip(size)
        }
    }

    private fun atoms(data: ByteArray, from: Int, to: Int, path: List<String>) {
        var at = from
        while (at + 8 <= to) {
            val size = data.u32(at)
            if (size < 8 || size > to - at) return
            if (data.text(at + 4, 4) == path[0]) {
                if (path.size == 1) found(FRONT, data.copyOfRange(minOf(at + 16, at + size), at + size))
                else atoms(data, at + if (path[0] == "meta") 12 else 8, at + size, path.drop(1))
            }
            at += size
        }
    }

    // --- Ogg ---

    private fun ogg(start: ByteArray) {
        var packet = ByteArrayOutputStream()
        var packets = 0
        var first = start
        while (true) {
            // 27 bytes, of which the first 8 have been read already
            val header = first + read(19)
            val sizes = read(header.u8(26))
            for (i in sizes.indices) {
                packet.write(read(sizes.u8(i)))
                if (packet.size() > limit * 3L / 2) return
                if (sizes.u8(i) == 255) continue
                if (++packets == 2) return comments(packet.toByteArray())
                packet = ByteArrayOutputStream()
            }
            first = read(8)
        }
    }

    private fun comments(packet: ByteArray) {
        var at = if (packet.text(0, 8) == "OpusTags") 8 else if (packet.text(1, 6) == "vorbis") 7 else return
        at += 4 + packet.u32le(at)
        val count = packet.u32le(at)
        at += 4
        repeat(count) {
            val size = packet.u32le(at)
            at += 4
            if (size < 0 || size > packet.size - at) return
            val key = "METADATA_BLOCK_PICTURE="
            if (size > key.length && packet.text(at, key.length).equals(key, ignoreCase = true))
                flacPicture(Base64.getMimeDecoder().decode(packet.copyOfRange(at + key.length, at + size)))
            at += size
        }
    }

    companion object {
        private const val FRONT = 3

        /** null if there is no picture, or none that we can find. Problems of the network are thrown. */
        fun find(input: InputStream, limit: Int): ByteArray? {
            val search = EmbeddedPicture(input, limit)
            try {
                search.search()
            } catch (e: EOFException) {
            } catch (e: IndexOutOfBoundsException) {
            } catch (e: IllegalArgumentException) {
            }
            return search.front ?: search.other
        }

        private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF
        private fun ByteArray.u24(at: Int) = (u8(at) shl 16) or (u8(at + 1) shl 8) or u8(at + 2)
        private fun ByteArray.u32(at: Int) = (u8(at) shl 24) or u24(at + 1)
        private fun ByteArray.u32le(at: Int) = u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16) or (u8(at + 3) shl 24)
        private fun ByteArray.syncSafe(at: Int) = (u8(at) shl 21) or (u8(at + 1) shl 14) or (u8(at + 2) shl 7) or u8(at + 3)
        private fun ByteArray.text(at: Int, size: Int) = if (at + size > this.size) "" else String(this, at, size, Charsets.ISO_8859_1)
    }
}
