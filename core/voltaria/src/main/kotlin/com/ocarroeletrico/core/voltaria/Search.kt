package com.ocarroeletrico.core.voltaria

import java.text.Normalizer
import java.util.Locale

/**
 * Search that does not care about accents or capitals: "eletrico" finds "elétrico", "paineis"
 * finds "painéis". Runs entirely on the phone over the bundle in memory, with no network.
 */
object VoltariaSearch {
    /** Lowercase, no diacritics, single spaces. */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val stripped = buildString(decomposed.length) {
            for (ch in decomposed) if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) append(ch)
        }
        return stripped.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    fun tokens(query: String): List<String> = normalize(query).split(' ').filter { it.isNotEmpty() }

    /**
     * Skills that contain every token of [query], best match first. A token in the title is worth
     * more than in the description, and both more than somewhere in the body.
     */
    fun search(skills: List<Skill>, query: String, limit: Int = 20): List<SearchHit> {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return emptyList()
        val phrase = wanted.joinToString(" ")
        val hits = mutableListOf<SearchHit>()
        for (skill in skills) {
            val title = normalize(skill.title)
            val description = normalize(skill.description)
            val body = normalize(skill.body)
            val haystack = "$title $description $body"
            if (wanted.any { !haystack.contains(it) }) continue
            var score = 0
            for (token in wanted) {
                if (title.contains(token)) score += 10
                if (description.contains(token)) score += 5
                if (body.contains(token)) score += 1
            }
            if (title.contains(phrase)) score += 30
            if (description.contains(phrase)) score += 15
            hits += SearchHit(skill, score)
        }
        return hits.sortedWith(compareByDescending<SearchHit> { it.score }.thenBy { normalize(it.skill.title) }).take(limit)
    }

    /** Same, restricted to one group of the bundle (e.g. "casa" or "ponte"). */
    fun search(bundle: VoltariaBundle, query: String, group: String? = null, limit: Int = 20): List<SearchHit> {
        val pool = if (group == null) bundle.skills else bundle.skills.filter { it.group == group }
        return search(pool, query, limit)
    }

    /** Models whose brand or model name matches every token, case and accent insensitive. */
    fun searchVehicles(catalogue: VehicleCatalogue, query: String, limit: Int = 30): List<VehicleModel> {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return emptyList()
        return catalogue.models.filter { model ->
            val haystack = normalize("${model.brand} ${model.model}")
            wanted.all { haystack.contains(it) }
        }.sortedWith(compareBy({ it.brand.lowercase(Locale.ROOT) }, { it.model.lowercase(Locale.ROOT) })).take(limit)
    }
}

data class SearchHit(val skill: Skill, val score: Int)
