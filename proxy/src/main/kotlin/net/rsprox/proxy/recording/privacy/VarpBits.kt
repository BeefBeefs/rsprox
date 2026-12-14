package net.rsprox.proxy.recording.privacy

import net.rsprox.cache.api.Cache

/**
 * Where each varp's varbits sit, so a varp sent again can show only the varbits whose value changed.
 * Without a cache, a varp is one field: any change shows all of it.
 */
internal class VarpBits(
    private val fields: Map<Int, IntArray>,
) {
    /** The bits of varp [id] that belong to a varbit with a bit in [difference], and the other bits that differ. */
    fun changed(
        id: Int,
        difference: Int,
    ): Int {
        if (difference == 0) return 0
        val masks = fields[id] ?: return -1
        var changed = difference
        for (mask in masks) {
            if (mask and difference != 0) changed = changed or mask
        }
        return changed
    }

    internal companion object {
        val WHOLE_VARPS: VarpBits = VarpBits(emptyMap())

        fun of(cache: Cache): VarpBits {
            val fields =
                cache
                    .listVarBitTypes()
                    .groupBy({ it.basevar }, { type ->
                        val count = type.endbit - type.startbit + 1
                        val bits = if (count >= Int.SIZE_BITS) -1 else (1 shl count) - 1
                        bits shl type.startbit
                    })
                    .mapValues { (_, masks) -> masks.toIntArray() }
            return VarpBits(fields)
        }
    }
}
