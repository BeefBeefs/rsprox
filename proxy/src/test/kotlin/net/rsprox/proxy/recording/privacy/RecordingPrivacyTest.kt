package net.rsprox.proxy.recording.privacy

import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.gMidiVarLen
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprox.protocol.game.outgoing.model.info.playerinfo.PrivacyDataEncoding
import net.rsprox.proxy.binary.BinaryStream
import net.rsprox.shared.StreamDirection
import net.rsprox.shared.settings.Setting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RecordingPrivacyTest {
    @Test
    fun `placeholders keep the name's length and are stable`() {
        val names = NamePseudonyms()
        names.registerSelf("Me Myself")
        val self = names.replace("me_myself")
        val other = names.replace("Zezima")
        assertEquals("Self00000", self)
        assertEquals(6, other.length)
        assertTrue(other.startsWith("Anon"))
        assertEquals(other, names.replace("ZEZIMA"))
        for (length in 1..12) {
            assertEquals(length, names.replace("x".repeat(length)).length)
        }
    }

    @Test
    fun `known names are replaced in free text with any separator or case`() {
        val names = NamePseudonyms()
        names.registerSelf("Me Myself")
        val other = names.replace("Zezima")
        val text = names.replaceKnown("me myself traded with zezima, not Zezimas.")
        assertEquals("Self00000 traded with $other, not Zezimas.", text)
    }

    @Test
    fun `progress varps are masked by their own setting only`() {
        val vars =
            ProgressVars.parse(
                listOf(
                    "# comment",
                    "quests 29 ffffffff # QUEST_COOKS_ASSISTANT",
                    "boss_progress 1340 18c # MM2",
                    "pets_collection 1340 3 # shares a varp",
                ),
            )
        assertEquals(-1, vars.mask(29) { it == Setting.PRIVACY_QUESTS })
        assertEquals(0, vars.mask(29) { it != Setting.PRIVACY_QUESTS })
        assertEquals(0x18F, vars.mask(1340) { true })
        assertEquals(0x3, vars.mask(1340) { it == Setting.PRIVACY_PETS_COLLECTION })
    }

    @Test
    fun `the generated progress list covers quests, boss progress and pets`() {
        val vars = ProgressVars.DEFAULT
        // Cook's Assistant, Barrows kill counts and the pet insurance varp.
        assertEquals(-1, vars.mask(29) { it == Setting.PRIVACY_QUESTS })
        assertNotEquals(0, vars.mask(453) { it == Setting.PRIVACY_BOSS_PROGRESS })
        assertNotEquals(0, vars.mask(866) { it == Setting.PRIVACY_PETS_COLLECTION })
        // Run energy is not progress.
        assertEquals(0, vars.mask(173) { true })
    }

    @Test
    fun `every revision's varp fields read back what was written`() {
        for (revision in 223..243) {
            val layout = checkNotNull(PrivacyLayout.of(revision)) { "No layout for $revision" }
            for (fields in listOf(layout.varpSmall, layout.varpLarge, listOf(layout.invStopTransmit))) {
                val values = fields.map { if (PrivacyLayout.width(it) == 1) -5 else 0x1234 }
                val buffer = Unpooled.buffer().toJagByteBuf()
                for ((field, value) in fields.zip(values)) PrivacyLayout.write(buffer, field, value)
                assertEquals(fields.sumOf(PrivacyLayout::width), buffer.buffer.readableBytes())
                assertEquals(values, fields.map { PrivacyLayout.read(buffer, it) }, "revision $revision")
            }
        }
    }

    @Test
    fun `blocks are written back with the transform they were read with`() {
        val block = ByteArray(40) { (it * 37 - 90).toByte() }
        for (encoding in PrivacyDataEncoding.entries) {
            val encoded = RecordingPrivacyFilter.encode(block, encoding)
            val decoded = ByteArray(block.size)
            val buffer = Unpooled.wrappedBuffer(encoded).toJagByteBuf()
            when (encoding) {
                PrivacyDataEncoding.PLAIN -> buffer.gdata(decoded)
                PrivacyDataEncoding.ALT1 -> buffer.gdataAlt1(decoded)
                PrivacyDataEncoding.ALT2 -> buffer.gdataAlt2(decoded)
                PrivacyDataEncoding.ALT3 -> buffer.gdataAlt3(decoded)
            }
            assertTrue(block.contentEquals(decoded), "$encoding")
        }
    }

    @Test
    fun `appearance fields are found after worn items and the name`() {
        val block =
            byteArrayOf(0, -1, -1) +
                // Slot 0 worn (2 bytes), slots 1-11 empty.
                byteArrayOf(2, 10) + ByteArray(11) +
                // Interface ident kit: one set, the rest empty.
                byteArrayOf(1, 5) + ByteArray(11) +
                byteArrayOf(1, 2, 3, 4, 5) +
                ByteArray(14) +
                "Zezima".toByteArray() + byteArrayOf(0) +
                byteArrayOf(126, 8, 0, 0) + ByteArray(8)
        val fields = AppearanceFields.parse(block)
        assertEquals(3 + 13 + 13, fields.colours)
        assertEquals("Zezima", String(block, fields.nameStart, fields.nameLength))
        assertEquals(126, block[fields.combatLevel].toInt())
    }

    @Test
    fun `held client packets take the previous packet's time`() {
        val stream = BinaryStream(Unpooled.buffer(), System.nanoTime() - 5_000_000_000)
        stream.append(StreamDirection.SERVER_TO_CLIENT, Unpooled.wrappedBuffer(byteArrayOf(1)))
        Thread.sleep(20)
        stream.append(StreamDirection.CLIENT_TO_SERVER, Unpooled.wrappedBuffer(byteArrayOf(2)), holdTime = true)
        val field = BinaryStream::class.java.getDeclaredField("buffer").apply { isAccessible = true }
        val buffer = field.get(stream) as io.netty.buffer.ByteBuf
        assertTrue(buffer.gMidiVarLen() ushr 1 >= 4_999)
        buffer.readByte()
        assertEquals(0, buffer.gMidiVarLen() ushr 1)
    }
}
