package com.trailrelay.app.map

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RasterStyleConfigTest {
    private fun style(mode: MapMode) =
        JSONObject(File("src/main/assets", mode.styleUri.removePrefix("asset://")).readText())

    @Test fun hybridDrawsAerialUnderTranslucentTopoUsingTheSameUsgsTiles() {
        val hybrid = style(MapMode.HYBRID)
        val layers = hybrid.getJSONArray("layers")
        val sources = hybrid.getJSONObject("sources")
        assertEquals(2, layers.length())
        assertEquals(2, sources.length())
        listOf(MapMode.AERIAL, MapMode.TOPO).forEachIndexed { index, mode ->
            val layer = layers.getJSONObject(index)
            assertEquals("raster", layer.getString("type"))
            val source = sources.getJSONObject(layer.getString("source"))
            val original = style(mode).getJSONObject("sources")
            val expected = original.getJSONObject(original.keys().next())
            assertEquals(expected.getJSONArray("tiles").getString(0), source.getJSONArray("tiles").getString(0))
            assertEquals(expected.getString("attribution"), source.getString("attribution"))
        }
        assertEquals(1.0, layers.getJSONObject(0).optJSONObject("paint")?.optDouble("raster-opacity", 1.0) ?: 1.0, 0.001)
        assertEquals(0.40, layers.getJSONObject(1).getJSONObject("paint").getDouble("raster-opacity"), 0.001)
    }

    @Test fun bundledUsgsStylesUseNativeTileDimensionsAndSupportedDisplayLevel() {
        for (mode in MapMode.entries) {
            val sources = style(mode).getJSONObject("sources")
            assertEquals(if (mode == MapMode.HYBRID) 2 else 1, sources.length())
            assertEquals(mode.rasterSourceIds, sources.keys().asSequence().toSet())
            for (id in mode.rasterSourceIds) {
                val source = sources.getJSONObject(id)
                assertEquals("raster", source.getString("type"))
                assertEquals(256, source.getInt("tileSize"))
                assertEquals(16, source.getInt("maxzoom"))
                assertTrue(source.getJSONArray("tiles").getString(0).contains("basemap.nationalmap.gov"))
            }
        }
    }
}
