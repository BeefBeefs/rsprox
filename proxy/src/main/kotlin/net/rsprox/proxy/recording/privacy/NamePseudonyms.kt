package net.rsprox.proxy.recording.privacy

/**
 * Stable placeholders for display names within one recording. A placeholder always has the same length
 * as the name it replaces, so names can be swapped inside fixed-size blocks without moving other bytes.
 *
 * The recorder's own name becomes `Self…`; everyone else becomes `Anon…`, numbered in order of appearance.
 */
internal class NamePseudonyms {
    private val ids = mutableMapOf<String, Int>()
    private var nextId = 1
    private var pattern: Regex? = null

    /** Records [name] as the recorder's own name. */
    fun registerSelf(name: String) {
        val key = normalize(name)
        if (key.isEmpty() || ids[key] == SELF_ID) return
        ids[key] = SELF_ID
        pattern = null
    }

    /** The placeholder for [name], registering it if it is new. */
    fun replace(name: String): String {
        if (name.isEmpty()) return name
        val key = normalize(name)
        val id =
            ids.getOrPut(key) {
                pattern = null
                nextId++
            }
        return placeholder(id, name.length)
    }

    /** [text] with every name seen so far replaced by its placeholder. */
    fun replaceKnown(text: String): String {
        if (ids.isEmpty() || text.isEmpty()) return text
        val regex = pattern ?: buildPattern().also { pattern = it }
        return regex.replace(text) { match -> replace(match.value) }
    }

    private fun buildPattern(): Regex {
        // Longest first, so a name that contains another is replaced whole.
        val alternatives =
            ids.keys
                .sortedByDescending(String::length)
                .joinToString("|") { key ->
                    key.split(' ').joinToString(SEPARATOR) { Regex.escape(it) }
                }
        return Regex("(?<![A-Za-z0-9])(?:$alternatives)(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
    }

    internal companion object {
        private const val SELF_ID = 0
        private const val SEPARATOR = "[ _\\u00A0-]"

        /** Jagex treats spaces, underscores, hyphens and non-breaking spaces in names as the same. */
        fun normalize(name: String): String =
            name
                .lowercase()
                .replace(Regex(SEPARATOR), " ")
                .trim()

        fun placeholder(
            id: Int,
            length: Int,
        ): String {
            val prefix = if (id == SELF_ID) "Self" else "Anon"
            val number = id.toString()
            if (prefix.length + number.length <= length) {
                return prefix + number.padStart(length - prefix.length, '0')
            }
            // Too short for the prefix: the id alone in base 36, keeping its last digits.
            return id.toString(36).padStart(length, '0').takeLast(length)
        }
    }
}
