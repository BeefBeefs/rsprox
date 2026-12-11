package net.rsprox.proxy.recording.privacy

/**
 * Where the fields the privacy filter rewrites sit in a decoded player appearance block. The layout up
 * to the combat level is the same in every supported revision (223 onwards).
 */
internal class AppearanceFields(
    val colours: Int,
    val nameStart: Int,
    val nameLength: Int,
    /** The combat level byte, followed by the 2-byte total skill level. */
    val combatLevel: Int,
) {
    internal companion object {
        const val COLOUR_COUNT: Int = 5
        private const val SLOT_COUNT = 12
        private const val ANIMATION_BYTES = 7 * 2

        /** Throws if [block] ends before the fields it should hold. */
        fun parse(block: ByteArray): AppearanceFields {
            fun u(index: Int): Int = block[index].toInt() and 0xFF
            // Gender, skull icon and overhead icon.
            var index = 3
            for (slot in 0..<SLOT_COUNT) {
                val flag = u(index++)
                if (flag == 0) continue
                val extra = u(index++)
                if (slot == 0 && (flag shl 8) + extra == 0xFFFF) {
                    // Transformed into an NPC: its id follows and the remaining slots are skipped.
                    index += 2
                    break
                }
            }
            for (slot in 0..<SLOT_COUNT) {
                if (u(index++) != 0) index++
            }
            val colours = index
            index += COLOUR_COUNT + ANIMATION_BYTES
            val nameStart = index
            while (u(index) != 0) index++
            val nameLength = index - nameStart
            val combatLevel = index + 1
            require(combatLevel + 3 <= block.size) { "Appearance block ends early." }
            return AppearanceFields(colours, nameStart, nameLength, combatLevel)
        }
    }
}
