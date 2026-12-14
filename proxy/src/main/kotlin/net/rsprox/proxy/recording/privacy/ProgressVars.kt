package net.rsprox.proxy.recording.privacy

import net.rsprox.shared.settings.Setting

/**
 * The varp bits that hold account progress, by the setting that hides them. Read from
 * `privacy/progress-vars.txt`, which `scripts/privacy/gen-progress-vars.ts` generates.
 */
internal class ProgressVars private constructor(
    private val masks: Map<Setting, Map<Int, Int>>,
) {
    /** The bits of [varp] to zero while each setting in [enabled] is on; 0 if none. */
    fun mask(
        varp: Int,
        enabled: (Setting) -> Boolean,
    ): Int {
        var mask = 0
        for ((setting, varps) in masks) {
            if (!enabled(setting)) continue
            mask = mask or (varps[varp] ?: continue)
        }
        return mask
    }

    internal companion object {
        private const val RESOURCE = "/privacy/progress-vars.txt"

        private val CATEGORIES =
            mapOf(
                "quests" to Setting.PRIVACY_QUESTS,
                "boss_progress" to Setting.PRIVACY_BOSS_PROGRESS,
                "pets" to Setting.PRIVACY_PETS,
                "pets_collection" to Setting.PRIVACY_PETS_COLLECTION,
            )

        val DEFAULT: ProgressVars by lazy {
            val stream =
                checkNotNull(ProgressVars::class.java.getResourceAsStream(RESOURCE)) {
                    "Missing $RESOURCE"
                }
            stream.bufferedReader().use { parse(it.readLines()) }
        }

        fun parse(lines: List<String>): ProgressVars {
            val masks = mutableMapOf<Setting, MutableMap<Int, Int>>()
            for (raw in lines) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val (category, varp, mask) = line.split(Regex("\\s+"))
                val setting = checkNotNull(CATEGORIES[category]) { "Unknown progress category: $category" }
                val varps = masks.getOrPut(setting) { mutableMapOf() }
                val id = varp.toInt()
                varps[id] = (varps[id] ?: 0) or mask.toLong(16).toInt()
            }
            return ProgressVars(masks)
        }
    }
}
