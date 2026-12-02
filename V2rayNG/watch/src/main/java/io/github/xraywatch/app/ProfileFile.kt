package io.github.xraywatch.app

import android.util.AtomicFile
import com.google.gson.Gson
import io.github.xraywatch.transfer.readTextBounded
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal class ProfileFile(directory: File) {
    private val current by lazy { AtomicFile(File(directory, "profiles.json")) }
    private val legacy by lazy { AtomicFile(File(directory, "profile.txt")) }
    private val pending = File(directory, "incoming-profile.txt")

    fun read(): Profiles {
        current.openIfPresent()?.use { stream ->
            val saved = gson.fromJson(stream.reader(Charsets.UTF_8), SavedProfiles::class.java)
            val nodes = saved.links.map(::ProfileNode)
            return Profiles(nodes, saved.selectedId, saved.subscription)
        }
        // The 0.1.0/0.1.1 single profile stays readable until the next successful save.
        return legacy.openIfPresent()?.use { Profiles.single(it.readTextBounded(VlessProfile.MAX_LINK_LENGTH)) }
            ?: Profiles()
    }

    fun readPending(): String? {
        val stream = try {
            pending.inputStream()
        } catch (_: FileNotFoundException) {
            if (pending.exists()) throw IOException("Cannot read incoming profile")
            return null
        }
        return stream.use { it.readTextBounded(VlessProfile.MAX_LINK_LENGTH) }
    }

    fun save(profiles: Profiles): Profiles {
        val stored = SavedProfiles(profiles.nodes.map { it.link }, profiles.selectedId, profiles.subscription)
        val output = current.startWrite()
        try {
            output.write(gson.toJson(stored).toByteArray(Charsets.UTF_8))
            current.finishWrite(output)
        } catch (error: Exception) {
            current.failWrite(output)
            throw error
        }
        return profiles
    }

    private fun AtomicFile.openIfPresent() = try {
        openRead()
    } catch (_: FileNotFoundException) {
        if (baseFile.exists()) throw IOException("Cannot read saved profiles")
        null
    }

    private class SavedProfiles(val links: List<String>, val selectedId: String?, val subscription: String?)

    companion object {
        private val gson = Gson()
    }
}
