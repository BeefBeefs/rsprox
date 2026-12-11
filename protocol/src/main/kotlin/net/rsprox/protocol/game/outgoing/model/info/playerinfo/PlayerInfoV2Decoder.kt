package net.rsprox.protocol.game.outgoing.model.info.playerinfo

import io.netty.buffer.ByteBuf
import net.rsprox.protocol.game.outgoing.model.info.playerinfo.util.PlayerInfoInitBlock

public interface PlayerInfoV2Decoder {
    public fun gpiInit(initBlock: PlayerInfoInitBlock)

    public fun reset()

    public fun decode(buffer: ByteBuf): PlayerInfoV2 = decode(buffer, null)

    /** Decodes [buffer], telling [privacyListener] where appearance and chat blocks sit in it. */
    public fun decode(
        buffer: ByteBuf,
        privacyListener: PlayerInfoPrivacyListener?,
    ): PlayerInfoV2
}
