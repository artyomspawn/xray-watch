package io.github.xraywatch.transfer

import java.io.InputStream

object ImportTransfer {
    const val CAPABILITY = "xray_watch_rust_import"
    const val PATH = "/xray-watch-rust/import"
    const val PHONE_URI = "xraywatchrust://import"
    const val MAX_BYTES = 16_384

    const val OK = 0
    const val BUSY = 1
    const val INVALID = 2
    const val FAILED = 3
}

fun InputStream.readTextBounded(limit: Int = ImportTransfer.MAX_BYTES): String {
    val bytes = ByteArray(limit + 1)
    var size = 0
    while (size < bytes.size) {
        val count = read(bytes, size, bytes.size - size)
        if (count < 0) break
        size += count
    }
    require(size < bytes.size)
    return String(bytes, 0, size, Charsets.UTF_8).removePrefix("\uFEFF").trim()
}
