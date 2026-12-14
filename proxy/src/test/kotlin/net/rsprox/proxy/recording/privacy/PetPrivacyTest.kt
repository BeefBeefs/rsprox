package net.rsprox.proxy.recording.privacy

import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.protocol.message.IncomingMessage
import net.rsprox.protocol.game.outgoing.model.info.npcinfo.NpcPrivacyIdKind
import net.rsprox.protocol.session.npcInfoPrivacyListener
import net.rsprox.protocol.v243.GameServerProtProviderV243
import net.rsprox.proxy.plugin.RevisionDecoder
import net.rsprox.shared.StreamDirection
import net.rsprox.shared.settings.NopSettingSet
import net.rsprox.shared.settings.Setting
import net.rsprox.shared.settings.SettingSet
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class PetPrivacyTest {
    private class Settings(
        private val off: Set<Setting> = emptySet(),
    ) : SettingSet by NopSettingSet {
        override fun get(setting: Setting): Boolean = setting.enabled && setting !in off
    }

    /**
     * An NPC info payload as the decoder would report it: NPC 7 comes into view as type [type] in 14 bits from
     * bit 3, then plays sequence [sequence] (`g2Alt3`, bytes 4-5).
     */
    private fun filter(
        type: Int,
        sequence: Int,
        settings: SettingSet = Settings(),
    ): ByteArray {
        val filter =
            RecordingPrivacyFilter(REVISION, 1, { settings }, ProgressVars.DEFAULT, { error("unused") }, 0)
        filter.attach(
            RevisionDecoder(
                REVISION,
                { _, _, _ -> error("unused") },
                { opcode, _, session ->
                    if (opcode != NPC_INFO_SMALL_V6) error("unused")
                    val listener = checkNotNull(session.npcInfoPrivacyListener)
                    listener.type(7, type, 3, 14)
                    listener.extendedId(7, NpcPrivacyIdKind.SEQUENCE, sequence, 4, "g2Alt3")
                    object : IncomingMessage {}
                },
                GameServerProtProviderV243,
                GameServerProtProviderV243,
            ),
            lazyOf(PetTypes(setOf(PET))),
        )
        val payload = payload(type, sequence)
        val packet = Unpooled.buffer()
        // Server opcodes from 128 take two bytes.
        packet.writeByte(128 + (NPC_INFO_SMALL_V6 shr 8))
        packet.writeByte(NPC_INFO_SMALL_V6 and 0xFF)
        packet.writeShort(payload.size)
        packet.writeBytes(payload)
        val output = filter.filter(StreamDirection.SERVER_TO_CLIENT, packet).single()
        output.skipBytes(4)
        return ByteArray(output.readableBytes()).also(output::readBytes)
    }

    private fun payload(
        type: Int,
        sequence: Int,
    ): ByteArray {
        val bytes = ByteArray(6)
        // 3 bits of something else (all set, to check they survive), then the type.
        val bits = (0b111 shl 29) or (type shl 15)
        for (i in 0..3) bytes[i] = (bits ushr (24 - 8 * i)).toByte()
        val buffer = Unpooled.buffer().toJagByteBuf()
        buffer.p2Alt3(sequence)
        buffer.buffer.readBytes(bytes, 4, 2)
        return bytes
    }

    @Test
    fun `a pet becomes the placeholder without its animation`() {
        val recorded = filter(PET, 1234)
        assertContentEquals(payload(PetTypes.PLACEHOLDER, 0xFFFF), recorded)
    }

    @Test
    fun `other npcs and pets with the setting off are kept`() {
        assertContentEquals(payload(OTHER, 1234), filter(OTHER, 1234))
        assertContentEquals(payload(PET, 1234), filter(PET, 1234, Settings(setOf(Setting.PRIVACY_PETS))))
    }

    @Test
    fun `the placeholder fits the narrowest npc id`() {
        assertTrue(PetTypes.PLACEHOLDER < 1 shl 12)
    }

    private companion object {
        private const val REVISION = 243
        private const val NPC_INFO_SMALL_V6 = 147
        private const val PET = 13682
        private const val OTHER = 4751
    }
}
