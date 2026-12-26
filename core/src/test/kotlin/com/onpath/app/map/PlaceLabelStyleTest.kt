package com.onpath.app.map

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Which name the map draws (owner 2026-12-26): the local one, as on the signs, large; below it, at towns and peaks, the
 * name in the app's language when it is another one. Every bundled style, with the tags the map tiles really have: `name_de`
 * and `name_en` are filled up with the local name where there is none of their own; `name:nonlatin` stands only at names in
 * another script; the world overview knows no local names at all (no `name:latin`).
 */
class PlaceLabelStyleTest {
    private val styles = listOf("onpath.json", "f2/onpath.json").associateWith { File("../app/src/main/assets/style/$it").readText() }

    /** A named feature as the map cells have it. */
    private fun tags(cls: String, name: String, latin: String = name, de: String? = null, en: String? = null, ele: Int? = null): Map<String, Any> = buildMap {
        put("class", cls); put("name", name); put("name:latin", latin); put("name_int", en ?: latin)
        put("name_de", de ?: name); de?.let { put("name:de", it) }
        put("name_en", en ?: name)
        if (latin != name) put("name:nonlatin", name)
        ele?.let { put("ele", it) }
    }

    private val meran = tags("town", "Merano - Meran", de = "Meran", en = "Merano")
    private val bozen = tags("city", "Bolzano - Bozen", de = "Bozen", en = "Bolzano")
    private val brno = tags("city", "Brno", de = "Brünn")
    private val roma = tags("city", "Roma", de = "Rom", en = "Rome")
    private val moscow = tags("city", "Москва", latin = "Moskva", de = "Moskau", en = "Moscow")
    private val dubrovsky = tags("village", "Дубровский", latin = "Dubrovskiy")

    /** What [layer] draws for [f] at zoom 14 in the app language [lang], in every style the same. */
    private fun drawn(layer: String, f: Map<String, Any>, lang: String): String = styles.map { (file, json) ->
        val layers = JSONObject(json.replace("{LANG}", lang)).getJSONArray("layers")
        val l = (0 until layers.length()).map { layers.getJSONObject(it) }.firstOrNull { it.getString("id") == layer } ?: error("$file: no $layer")
        StyleExpr(f, 14.0).eval(l.getJSONObject("layout").get("text-field")).toString()
    }.distinct().single()

    private fun check(layer: String, f: Map<String, Any>, de: String, en: String) =
        assertEquals("$layer ${f["name"]}", listOf(de, en), listOf(drawn(layer, f, "de"), drawn(layer, f, "en")))

    @Test fun townsAndPeaksShowTheLocalNameAndBelowItTheOwnOne() {
        // the own name is one half of the sign: only that half
        check("place-town", meran, "Meran", "Merano")
        check("place-city", bozen, "Bozen", "Bolzano")
        // no own name (filled up with the local one): one line
        check("place-city", brno, "Brno\nBrünn", "Brno")
        // „Rom“ is no half of „Roma“
        check("place-city", roma, "Roma\nRom", "Roma\nRome")
        // another script always has a line one can read
        check("place-city", moscow, "Москва\nMoskau", "Москва\nMoscow")
        check("place-town", tags("town", "Скопје", latin = "Skopje"), "Скопје\nSkopje", "Скопје\nSkopje")
        check("peak-label", tags("peak", "Cima Bianca Grande - Hohe Weiße", de = "Hohe Weiße", ele = 3281), "▲\nHohe Weiße\n3281 m", "▲\nCima Bianca Grande - Hohe Weiße\n3281 m")
        check("peak-label", tags("peak", "Sněžka", de = "Schneekoppe", ele = 1603), "▲\nSněžka\nSchneekoppe\n1603 m", "▲\nSněžka\n1603 m")
        check("peak-label", tags("peak", "Triglav"), "▲\nTriglav\n", "▲\nTriglav\n")
    }

    @Test fun everythingElseShowsTheLocalNameAlone() {
        for (l in listOf("place-village", "place-hamlet", "place-suburb", "water-label", "pass-label")) {
            check(l, tags("village", "Vrchlabí", de = "Hohenelbe"), "Vrchlabí", "Vrchlabí")
            check(l, dubrovsky, "Дубровский\nDubrovskiy", "Дубровский\nDubrovskiy")
        }
        check("road-label", tags("minor", "Chorvatská", de = "Kroatische Straße"), "Chorvatská", "Chorvatská")
        check("road-label", tags("minor", "Laurinstraße - Via Laurino", de = "Laurinstraße"), "Laurinstraße", "Laurinstraße - Via Laurino")
        // along a line there is no second line
        check("road-label", tags("minor", "улица Ленина", latin = "ulitsa Lenina"), "улица Ленина · ulitsa Lenina", "улица Ленина · ulitsa Lenina")
        check("waterway-label", tags("river", "Labe", de = "Elbe"), "Labe", "Labe")
        // countries have no signs, and the overview only knows its English name: the app's language
        check("place-country", tags("country", "Česko", de = "Tschechien", en = "Czechia"), "Tschechien", "Czechia")
        val overview = mapOf<String, Any>("class" to "city", "name" to "Prague", "name:de" to "Prag", "name_de" to "Prag")
        for (l in listOf("place-city", "place-city-major")) check(l, overview, "Prag", "Prague")
        // nothing to say
        check("water-label", mapOf("class" to "lake"), "", "")
    }
}
