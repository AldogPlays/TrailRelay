package com.trailrelay.app.map

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UsgsHealthTest {
    @Test fun malformedUrlDoesNotHideOtherServiceFailures() {
        val error = assertThrows(IllegalStateException::class.java) {
            checkUsgs { url ->
                if ("USGSImageryOnly" in url) throw java.net.URISyntaxException(url, "Invalid template")
                throw java.io.IOException("HTTP 503")
            }
        }
        val message = error.message.orEmpty()
        assertTrue(message.lines().any { "USGSImageryOnly" in it && "Invalid template" in it })
        assertTrue(message.lines().any { "USGSTopo" in it && "HTTP 503" in it })
    }

    @Test fun errorPagesAndMissingServicesAreReportedTogether() {
        val error = assertThrows(IllegalStateException::class.java) {
            checkUsgs { url ->
                if ("USGSTopo" in url) throw java.io.IOException("HTTP 404")
                "<html>Unavailable</html>".toByteArray()
            }
        }
        val message = error.message.orEmpty()
        assertTrue(message.lines().any { "USGSTopo" in it && "HTTP 404" in it })
        assertTrue(message.lines().any { "USGSImageryOnly" in it && "image" in it })
    }

    private val tile = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "jpg", this)
    }.toByteArray()

    @Test fun sharedHybridServicesAreSampledOnceAtTheSameLocation() {
        val requests = mutableListOf<String>()
        checkUsgs { url ->
            requests.add(url)
            tile
        }
        assertEquals(listOf("USGSImageryOnly", "USGSTopo").map {
            "https://basemap.nationalmap.gov/arcgis/rest/services/$it/MapServer/tile/15/12669/5499"
        }, requests.sorted())
    }
}
