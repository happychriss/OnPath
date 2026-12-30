package com.onpath.app.search

import com.onpath.strings.Txt

/**
 * Which name of a place the app shows and says (owner): the LOCAL one, as it stands on the signs, first; the one
 * in the app's language second, only when it is another one. The same rule as the map's labels (tools/make_style.py `SIGN`,
 * `SECOND`), for the search, the area names and the voice. Pure.
 *
 * Our own layers (POIs, trail names; tools/local_names.py) say the same with `name_de` / `name_en` only where they differ from `name`.
 * The base map's tags: `name` is the local name; `name_de` / `name_en` hold `name` where there is no German / English one;
 * `name:nonlatin` stands only at names in another script, `name:latin` is then the same name in Latin letters.
 */
object PlaceNames {
    /** [shown] = the name on the sign; [second] = the app language's (or, for another script, a Latin one), null = nothing to add. */
    data class Names(val shown: String, val second: String?)

    /** Between the languages of a sign: „Merano - Meran“, „Bolzano / Bozen“, „Pamplona/Iruña“. */
    private val SEPARATORS = listOf(" - ", " – ", " / ", "/", ";")

    /** Is [own] the whole of [name] or one whole language of it („Meran“ of „Merano - Meran“, but not „Rom“ of „Roma“)? */
    fun onSign(name: String, own: String): Boolean = SEPARATORS.any { (it + own + it) in (it + name + it) }

    /** The names for a base-map feature's [tags] in the app language [lang] ("de" / "en"); null = it has no name. */
    fun of(tags: Map<String, Any?>, lang: String = Txt.language()): Names? {
        val name = tag(tags, "name") ?: return null
        val own = own(tags, lang) ?: name
        if (own == name) return Names(name, if ("name:nonlatin" in tags) tag(tags, "name:latin")?.takeIf { it != name } else null)
        return if (onSign(name, own)) Names(own, null) else Names(name, own)
    }

    /**
     * Its other names in our own layers' [tags], for the search beside the shown [names]: the other languages of its sign, then [more]
     * (what the map data has for the search), then its name in every app language. Not what [names] says already.
     */
    fun others(tags: Map<String, Any?>, names: Names, more: List<String> = emptyList()): List<String> {
        val name = tag(tags, "name") ?: return more
        val signs = if (name == names.shown) emptyList() else SEPARATORS.fold(listOf(name)) { l, sep -> l.flatMap { it.split(sep) } }.map { it.trim() }
        return (signs + more + OWN_KEYS.mapNotNull { tag(tags, it) }).filter { it.isNotEmpty() && !onSign(names.shown, it) }.distinct()
    }

    private val OWN_KEYS = listOf("name_de", "name_en", "name:latin")

    /** The tag for the name in the app language [lang]; the local name again where there is none. */
    fun own(tags: Map<String, Any?>, lang: String): String? = tag(tags, "name:$lang") ?: tag(tags, "name_$lang")

    /** The text of tag [key], null when missing or empty. */
    fun tag(tags: Map<String, Any?>, key: String): String? = (tags[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
}
