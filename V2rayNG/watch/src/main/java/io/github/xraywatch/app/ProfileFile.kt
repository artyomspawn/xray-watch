package io.github.xraywatch.app

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

internal class ProfileFile(directory: File) {
    private val file by lazy { AtomicFile(File(directory, "profile.txt")) }
    private val pending = File(directory, "incoming-profile.txt")

    fun read(): VlessProfile? {
        val stream = try {
            file.openRead()
        } catch (_: FileNotFoundException) {
            if (file.baseFile.exists()) throw IOException("Cannot read profile")
            return null
        }
        return stream.use { VlessProfile.parse(readLink(it)) }
    }

    fun importPending(): VlessProfile? {
        val stream = try {
            pending.inputStream()
        } catch (_: FileNotFoundException) {
            if (pending.exists()) throw IOException("Cannot read incoming profile")
            return null
        }
        val link = stream.use(::readLink)
        val profile = VlessProfile.parse(link)
        val destination = file.startWrite()
        try {
            destination.write(link.toByteArray(Charsets.UTF_8))
            file.finishWrite(destination)
        } catch (error: Exception) {
            file.failWrite(destination)
            throw error
        }
        return profile
    }

    private fun readLink(stream: InputStream): String {
        val bytes = ByteArray(VlessProfile.MAX_LINK_LENGTH + 1)
        var size = 0
        while (size < bytes.size) {
            val read = stream.read(bytes, size, bytes.size - size)
            if (read < 0) break
            size += read
        }
        require(size < bytes.size)
        return String(bytes, 0, size, Charsets.UTF_8).removePrefix("\uFEFF").trim()
    }
}
