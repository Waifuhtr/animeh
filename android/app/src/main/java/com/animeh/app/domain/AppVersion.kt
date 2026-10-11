package com.animeh.app.domain

/** "0.6.7" against "0.6.10", part by part. A suffix such as "-debug" is ignored. */
object AppVersion {

    fun clean(raw: String): String = raw.trim().removePrefix("v").substringBefore('-').substringBefore(' ')

    fun compare(a: String, b: String): Int {
        val left = clean(a).split('.').map { it.toIntOrNull() ?: 0 }
        val right = clean(b).split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = (left.getOrElse(i) { 0 }).compareTo(right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    fun isNewer(candidate: String, than: String): Boolean = compare(candidate, than) > 0
}
