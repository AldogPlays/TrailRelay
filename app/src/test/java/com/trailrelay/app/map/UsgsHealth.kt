package com.trailrelay.app.map

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import javax.imageio.ImageIO
import org.json.JSONObject

fun main() = checkUsgs { url ->
    val uri = URI(url)
    require(uri.scheme == "https" && uri.host != null) { "Expected an absolute HTTPS tile URL" }
    val connection = uri.toURL().openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "TrailRelay/USGS-check")
        val status = connection.responseCode
        if (status != 200) throw IOException("HTTP $status")
        connection.inputStream.use { it.readNBytes(2_000_000) }
    } finally {
        connection.disconnect()
    }
}

internal fun checkUsgs(fetch: (String) -> ByteArray) {
    val urls = mutableSetOf<String>()
    for (mode in MapMode.entries) {
        val file = File("src/main/assets", mode.styleUri.removePrefix("asset://"))
        val sources = JSONObject(file.readText()).getJSONObject("sources")
        for (id in sources.keys()) {
            val tiles = sources.getJSONObject(id).getJSONArray("tiles")
            require(tiles.length() > 0) { "Missing tile template for $id" }
            for (i in 0 until tiles.length()) {
                // Yosemite Valley, shared by all layers.
                urls += tiles.getString(i).replace("{z}", "15").replace("{y}", "12669").replace("{x}", "5499")
            }
        }
    }
    require(urls.isNotEmpty()) { "No tile sources found" }
    val failures = mutableListOf<String>()
    for (url in urls) {
        try {
            val image = ImageIO.read(fetch(url).inputStream()) ?: throw IOException("Invalid image")
            if (image.width != 256 || image.height != 256) throw IOException("Unexpected image dimensions")
            println("OK $url")
        } catch (e: Exception) {
            // Bad URL templates and decoder errors must not hide other service failures.
            failures += "$url — ${e.message}"
        }
    }
    check(failures.isEmpty()) { failures.joinToString("\n") }
}
