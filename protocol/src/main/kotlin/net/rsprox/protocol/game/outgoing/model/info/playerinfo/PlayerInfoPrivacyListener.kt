package net.rsprox.protocol.game.outgoing.model.info.playerinfo

/**
 * Told where privacy-relevant extended info blocks sit in a player info payload while it is decoded,
 * so a recorder can rewrite those bytes in place. Offsets count from the payload's first byte.
 *
 * Each block is handed over already decoded from its byte transform; [encoding] is the transform the
 * revision writes it with, needed to put rewritten bytes back.
 */
public interface PlayerInfoPrivacyListener {
    /** The appearance block of [playerIndex]: [data] spans [offset] until `offset + data.size`. */
    public fun appearance(
        playerIndex: Int,
        offset: Int,
        data: ByteArray,
        encoding: PrivacyDataEncoding,
    )

    /** The Huffman-encoded public chat text of [playerIndex]: [data] spans [offset] until `offset + data.size`. */
    public fun chat(
        playerIndex: Int,
        offset: Int,
        data: ByteArray,
        encoding: PrivacyDataEncoding,
    )
}

/** The byte transform a block was written with, after rsprot's `gdata`, `gdataAlt1`, `gdataAlt2` and `gdataAlt3`. */
public enum class PrivacyDataEncoding {
    PLAIN,
    ALT1,
    ALT2,
    ALT3,
}
