package com.deskpet.data

import kotlin.math.sqrt

/** Keep newest notes AND most semantically relevant notes, never duplicate one note. */
object TapNestMemoryRecall {
    fun select(
        memories: List<TapNestMemory>,
        queryVector: List<Float>?,
        newestCount: Int = 5,
        semanticCount: Int = 10
    ): List<TapNestMemory> {
        val recent = memories.takeLast(newestCount.coerceIn(0, 20)).asReversed()
        val seen = recent.mapTo(mutableSetOf()) { it.id }
        val ranked = if (queryVector.isNullOrEmpty()) emptyList() else memories.asSequence()
            .filter { it.vector.size == queryVector.size && it.id !in seen }
            .map { it to cosine(it.vector, queryVector) }
            .filter { it.second.isFinite() }
            .sortedByDescending { it.second }
            .take(semanticCount.coerceIn(0, 30))
            .map { it.first }.toList()
        return recent + ranked
    }

    fun cosine(a: List<Float>, b: List<Float>): Double {
        if (a.isEmpty() || a.size != b.size) return Double.NaN
        var dot = 0.0
        var a2 = 0.0
        var b2 = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            a2 += a[i] * a[i]
            b2 += b[i] * b[i]
        }
        return if (a2 <= 0 || b2 <= 0) Double.NaN else dot / (sqrt(a2) * sqrt(b2))
    }
}
