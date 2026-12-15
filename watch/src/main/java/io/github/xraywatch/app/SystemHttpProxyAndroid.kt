package io.github.xraywatch.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

internal fun systemHttpProxy(context: Context): SystemHttpProxy {
    val resolver = context.contentResolver
    val settings = object : AndroidProxySettings {
        override fun read(key: String): String? = Settings.Global.getString(resolver, key)

        override fun write(key: String, value: String?) {
            if (value == null) {
                resolver.delete(Uri.withAppendedPath(Settings.Global.CONTENT_URI, key), null, null)
            } else {
                check(Settings.Global.putString(resolver, key, value))
            }
        }

        override fun canWrite(): Boolean =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        override fun effectiveProxy(): Pair<String, Int>? =
            context.getSystemService(ConnectivityManager::class.java).defaultProxy?.let { proxy ->
                (proxy.host ?: "") to proxy.port
            }
    }
    return SystemHttpProxy(settings, FileProxyJournal(context.filesDir))
}

private class FileProxyJournal(directory: File) : ProxyJournal {
    private val file = AtomicFile(File(directory, "system-proxy-before.txt"))

    override fun read(): Map<String, String?>? {
        val input = try {
            file.openRead()
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            return null
        }
        val values = input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.associate { line ->
                val key = line.substringBefore('=')
                require(key in SystemHttpProxy.KEYS && '=' in line)
                key to line.substringAfter('=')
            }
        }
        return SystemHttpProxy.KEYS.associateWith(values::get)
    }

    override fun save(values: Map<String, String?>) {
        val bytes = values.entries.mapNotNull { (key, value) -> value?.let { "$key=$it\n" } }
            .joinToString("").toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        check(read() == values)
    }

    override fun clear() {
        file.delete()
        check(read() == null)
    }
}
