package app.launcher.minimo

import java.text.Normalizer

/** Lógica pura (sem Android), fácil de testar. */

fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
        .trim()

data class Entry(val id: String, val label: String) {
    val norm = normalize(label)
}

data class Ranked(val entry: Entry, val score: Float)

fun search(entries: List<Entry>, query: String, recentIds: List<String>): List<Ranked> {
    val q = normalize(query)
    if (q.isEmpty()) return emptyList()
    return entries.mapNotNull { e ->
        val base = when {
            e.norm.startsWith(q) -> 3f
            e.norm.split(' ', '-', '.', '_').any { it.startsWith(q) } -> 2f
            e.norm.contains(q) -> 1f
            else -> 0f
        }
        if (base == 0f) {
            null
        } else {
            // bônus pequeno para apps usados recentemente (nunca decide sozinho)
            val i = recentIds.indexOf(e.id)
            Ranked(e, base + if (i >= 0) 0.2f - i * 0.005f else 0f)
        }
    }.sortedByDescending { it.score }
}

/**
 * Regra de certeza:
 *  - mínimo de 2 caracteres
 *  - só 1 candidato, OU o líder tem pelo menos 2x a pontuação do segundo
 *  - empate nunca converge
 */
fun isConverged(ranked: List<Ranked>, query: String, minChars: Int = 2): Boolean {
    if (normalize(query).length < minChars || ranked.isEmpty()) return false
    if (ranked.size == 1) return true
    return ranked[0].score >= 2f * ranked[1].score
}
