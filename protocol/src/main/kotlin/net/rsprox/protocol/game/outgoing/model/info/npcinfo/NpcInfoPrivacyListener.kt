package net.rsprox.protocol.game.outgoing.model.info.npcinfo

/**
 * Told where NPC type and animation ids sit in an NPC info payload while it is decoded, so a recorder can
 * rewrite them in place. Byte offsets count from the payload's first byte, bit offsets from its first bit.
 */
public interface NpcInfoPrivacyListener {
    /** [npcIndex] came into view as type [id], written in [bitCount] bits from [bitOffset]. */
    public fun type(
        npcIndex: Int,
        id: Int,
        bitOffset: Int,
        bitCount: Int,
    )

    /**
     * A 2-byte id in [npcIndex]'s extended info, at [offset], read with rsprot's [field] (`g2`, `g2Alt1`,
     * `g2Alt2` or `g2Alt3`).
     */
    public fun extendedId(
        npcIndex: Int,
        kind: NpcPrivacyIdKind,
        id: Int,
        offset: Int,
        field: String,
    )
}

public enum class NpcPrivacyIdKind {
    TRANSFORMATION,
    SEQUENCE,
    SPOTANIM,
}
