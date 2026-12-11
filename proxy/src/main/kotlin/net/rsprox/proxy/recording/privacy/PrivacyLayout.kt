package net.rsprox.proxy.recording.privacy

import net.rsprot.buffer.JagByteBuf

/**
 * Per-revision field layouts for the fixed-size packets the privacy filter rewrites. Each field is named
 * after the rsprot read method the revision's decoder uses, in the order it reads them.
 */
internal data class PrivacyLayout(
    /** `VARP_SMALL`: a 2-byte id and a 1-byte value, in decoder order. */
    val varpSmall: List<String>,
    /** `VARP_LARGE`: a 2-byte id and a 4-byte value, in decoder order. */
    val varpLarge: List<String>,
    /** `UPDATE_INV_STOPTRANSMIT`: the inventory id. */
    val invStopTransmit: String,
    /** Whether `IF_SETTEXT` puts its string before the 4-byte component id. */
    val textFirst: Boolean,
) {
    internal companion object {
        // Note(revision): Generated from each revision's VarpSmallDecoder, VarpLargeDecoder,
        // UpdateInvStopTransmitDecoder and IfSetTextDecoder. Add the new revision here.
        fun of(revision: Int): PrivacyLayout? =
            when (revision) {
                223 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt3"), listOf("g2Alt3", "g4Alt2"), "g2Alt2", textFirst = false)
                224 -> PrivacyLayout(listOf("g1s", "g2"), listOf("g2Alt3", "g4Alt1"), "g2", textFirst = false)
                225 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt3"), listOf("g2Alt2", "g4Alt2"), "g2Alt2", textFirst = true)
                226 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt1"), listOf("g2", "g4"), "g2Alt3", textFirst = true)
                227 -> PrivacyLayout(listOf("g2", "g1s"), listOf("g2Alt2", "g4"), "g2", textFirst = true)
                228 -> PrivacyLayout(listOf("g1sAlt1", "g2Alt3"), listOf("g2", "g4"), "g2Alt2", textFirst = false)
                229 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt3"), listOf("g4", "g2"), "g2Alt3", textFirst = true)
                230 -> PrivacyLayout(listOf("g1sAlt1", "g2Alt1"), listOf("g2", "g4Alt3"), "g2", textFirst = true)
                231 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt1"), listOf("g2Alt1", "g4Alt2"), "g2Alt3", textFirst = true)
                232 -> PrivacyLayout(listOf("g2", "g1sAlt3"), listOf("g4Alt3", "g2Alt2"), "g2", textFirst = false)
                233 -> PrivacyLayout(listOf("g1sAlt2", "g2Alt1"), listOf("g2Alt3", "g4"), "g2Alt3", textFirst = true)
                234 -> PrivacyLayout(listOf("g2Alt3", "g1sAlt2"), listOf("g2Alt3", "g4Alt1"), "g2Alt3", textFirst = true)
                235 -> PrivacyLayout(listOf("g1s", "g2Alt3"), listOf("g2Alt1", "g4Alt3"), "g2Alt1", textFirst = true)
                236 -> PrivacyLayout(listOf("g2Alt1", "g1sAlt2"), listOf("g4Alt1", "g2Alt3"), "g2", textFirst = true)
                237 -> PrivacyLayout(listOf("g2Alt1", "g1sAlt3"), listOf("g2Alt1", "g4Alt3"), "g2Alt1", textFirst = false)
                238 -> PrivacyLayout(listOf("g1sAlt1", "g2Alt2"), listOf("g4Alt3", "g2Alt3"), "g2Alt2", textFirst = false)
                239 -> PrivacyLayout(listOf("g1sAlt1", "g2Alt3"), listOf("g2Alt2", "g4Alt1"), "g2Alt2", textFirst = true)
                240 -> PrivacyLayout(listOf("g2Alt2", "g1sAlt2"), listOf("g2Alt3", "g4Alt1"), "g2Alt1", textFirst = false)
                241 -> PrivacyLayout(listOf("g1sAlt3", "g2Alt1"), listOf("g2Alt3", "g4Alt3"), "g2Alt2", textFirst = false)
                242 -> PrivacyLayout(listOf("g1s", "g2Alt3"), listOf("g4Alt2", "g2"), "g2", textFirst = false)
                243 -> PrivacyLayout(listOf("g1sAlt1", "g2Alt3"), listOf("g4Alt3", "g2Alt2"), "g2Alt1", textFirst = false)
                else -> null
            }

        fun width(field: String): Int =
            when {
                field.startsWith("g1") -> 1
                field.startsWith("g2") -> 2
                field.startsWith("g4") -> 4
                else -> error("Unknown field: $field")
            }

        fun read(
            buffer: JagByteBuf,
            field: String,
        ): Int =
            when (field) {
                "g1s" -> buffer.g1s()
                "g1sAlt1" -> buffer.g1sAlt1()
                "g1sAlt2" -> buffer.g1sAlt2()
                "g1sAlt3" -> buffer.g1sAlt3()
                "g2" -> buffer.g2()
                "g2Alt1" -> buffer.g2Alt1()
                "g2Alt2" -> buffer.g2Alt2()
                "g2Alt3" -> buffer.g2Alt3()
                "g4" -> buffer.g4()
                "g4Alt1" -> buffer.g4Alt1()
                "g4Alt2" -> buffer.g4Alt2()
                "g4Alt3" -> buffer.g4Alt3()
                else -> error("Unknown field: $field")
            }

        fun write(
            buffer: JagByteBuf,
            field: String,
            value: Int,
        ) {
            when (field) {
                "g1s" -> buffer.p1(value)
                "g1sAlt1" -> buffer.p1Alt1(value)
                "g1sAlt2" -> buffer.p1Alt2(value)
                "g1sAlt3" -> buffer.p1Alt3(value)
                "g2" -> buffer.p2(value)
                "g2Alt1" -> buffer.p2Alt1(value)
                "g2Alt2" -> buffer.p2Alt2(value)
                "g2Alt3" -> buffer.p2Alt3(value)
                "g4" -> buffer.p4(value)
                "g4Alt1" -> buffer.p4Alt1(value)
                "g4Alt2" -> buffer.p4Alt2(value)
                "g4Alt3" -> buffer.p4Alt3(value)
                else -> error("Unknown field: $field")
            }
        }
    }
}
