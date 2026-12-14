package net.rsprox.proxy.recording.privacy

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprox.protocol.v243.GameServerProtProviderV243
import net.rsprox.proxy.binary.BinaryHeader
import net.rsprox.proxy.plugin.RevisionDecoder
import net.rsprox.shared.StreamDirection
import net.rsprox.shared.settings.NopSettingSet
import net.rsprox.shared.settings.Setting
import net.rsprox.shared.settings.SettingSet
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountStatePrivacyTest {
    private class Settings(
        private val off: Set<Setting> = emptySet(),
    ) : SettingSet by NopSettingSet {
        override fun get(setting: Setting): Boolean = setting.enabled && setting !in off
    }

    private val layout = checkNotNull(PrivacyLayout.of(REVISION))

    private fun filter(
        settings: SettingSet = Settings(),
        minuteShift: Int = 0,
        varpBits: VarpBits = VarpBits.WHOLE_VARPS,
    ): RecordingPrivacyFilter {
        val filter =
            RecordingPrivacyFilter(
                REVISION,
                1,
                { settings },
                ProgressVars.DEFAULT,
                { error("No chat in these tests") },
                minuteShift,
            )
        // Only player info needs real decoding; the other packets just have to fail quietly.
        filter.attach(
            RevisionDecoder(
                REVISION,
                { _, _, _ -> error("unused") },
                { _, _, _ -> error("unused") },
                GameServerProtProviderV243,
                GameServerProtProviderV243,
            ),
            lazyOf(null),
            lazyOf(varpBits),
        )
        return filter
    }

    private fun varpPacket(
        id: Int,
        value: Int,
    ): ByteBuf {
        val large = value !in Byte.MIN_VALUE..Byte.MAX_VALUE
        val fields = if (large) layout.varpLarge else layout.varpSmall
        val buffer = Unpooled.buffer().toJagByteBuf()
        buffer.p1(if (large) VARP_LARGE else VARP_SMALL)
        for (field in fields) PrivacyLayout.write(buffer, field, if (PrivacyLayout.width(field) == 2) id else value)
        return buffer.buffer
    }

    private fun RecordingPrivacyFilter.varp(
        id: Int,
        value: Int,
    ): Int {
        val output = filter(StreamDirection.SERVER_TO_CLIENT, varpPacket(id, value)).single()
        val opcode = output.readUnsignedByte().toInt()
        val fields = if (opcode == VARP_LARGE) layout.varpLarge else layout.varpSmall
        val buffer = output.toJagByteBuf()
        val values = fields.map { PrivacyLayout.read(buffer, it) }
        assertEquals(id, values[fields.indexOfFirst { PrivacyLayout.width(it) == 2 }])
        return values[fields.indexOfFirst { PrivacyLayout.width(it) != 2 }]
    }

    private fun RecordingPrivacyFilter.tick() = send(SERVER_TICK_END)

    private fun RecordingPrivacyFilter.send(opcode: Int) {
        val output = filter(StreamDirection.SERVER_TO_CLIENT, Unpooled.wrappedBuffer(byteArrayOf(opcode.toByte())))
        assertEquals(1, output.size)
    }

    /** Runs script [id] with int arguments [args] (in declaration order) and returns them as recorded. */
    private fun RecordingPrivacyFilter.script(
        id: Int,
        vararg args: Int,
        types: String = "i".repeat(args.size),
    ): List<Int> {
        val payload = Unpooled.buffer().toJagByteBuf()
        payload.pjstr(types)
        for (arg in args.reversed()) payload.p4(arg)
        payload.p4(id)
        val packet = Unpooled.buffer()
        packet.writeByte(RUNCLIENTSCRIPT)
        packet.writeShort(payload.buffer.readableBytes())
        packet.writeBytes(payload.buffer)
        val output = filter(StreamDirection.SERVER_TO_CLIENT, packet).single().toJagByteBuf()
        output.g1()
        output.g2()
        assertEquals(types, output.gjstr())
        val recorded = List(args.size) { output.g4() }.reversed()
        assertEquals(id, output.g4())
        return recorded
    }

    @Test
    fun `the login state is zeroed except what the fight needs`() {
        val filter = filter()
        // ent_totems_site_1_b: not progress, but part of the account's saved state.
        assertEquals(0, filter.varp(4767, 12345))
        assertEquals(0, filter.varp(4767, 3))
        // option_run is kept.
        assertEquals(1, filter.varp(173, 1))
        filter.tick()
        // Later changes are gameplay and are recorded.
        assertEquals(12346, filter.varp(4767, 12346))
    }

    @Test
    fun `a varp sent again shows only the varbits that changed`() {
        // Varp 1105 holds combatlevel_transmit (bits 24-30) and sailing_xp (bits 1-10), among others.
        val filter = filter(varpBits = VarpBits(mapOf(1105 to intArrayOf(0x7F shl 24, 0x3FF shl 1))))
        val login = (126 shl 24) or (706 shl 1)
        assertEquals(0, filter.varp(1105, login))
        filter.tick()
        // Sent again unchanged: still hidden.
        assertEquals(0, filter.varp(1105, login))
        // One varbit changes: only that one shows.
        assertEquals(707 shl 1, filter.varp(1105, (126 shl 24) or (707 shl 1)))
        // Bits outside any varbit show as they change.
        assertEquals((707 shl 1) or 1, filter.varp(1105, (126 shl 24) or (707 shl 1) or 1))
        // A varp first sent during play is gameplay.
        assertEquals(5, filter.varp(4767, 5))
    }

    @Test
    fun `without varbit positions a varp shows whole once it changes`() {
        val filter = filter()
        assertEquals(0, filter.varp(1105, 126 shl 24))
        filter.tick()
        assertEquals(0, filter.varp(1105, 126 shl 24))
        assertEquals((126 shl 24) or 2, filter.varp(1105, (126 shl 24) or 2))
    }

    @Test
    fun `the state sent again after a varp reset is hidden`() {
        val filter = filter()
        filter.tick()
        filter.send(VARP_RESET)
        assertEquals(0, filter.varp(4767, 12345))
        filter.tick()
        assertEquals(12346, filter.varp(4767, 12346))
    }

    @Test
    fun `slayer and combat achievement messages are boss progress`() {
        val filter = filter()
        val slayer =
            "<col=ef1020>You've completed </col>2 tasks<col=ef1020> and will need </col>3 more" +
                "<col=ef1020> before you start receiving Slayer points; return to a Slayer master.</col>"
        assertEquals("[redacted]", filter.message(slayer))
        assertEquals("[redacted]", filter.message("You're assigned to kill TzHaar; only 12 more to go."))
        assertEquals("[redacted]", filter.message("You have failed @ach_comp@Nibbler Chaser</col>: You cast a spell."))
        assertEquals("You eat the Karambwan.", filter.message("You eat the Karambwan."))
    }

    /** Sends a game message and returns its text as recorded. */
    private fun RecordingPrivacyFilter.message(text: String): String {
        val payload = Unpooled.buffer().toJagByteBuf()
        payload.pSmart1or2(0)
        payload.p1(0)
        payload.pjstr(text)
        val packet = Unpooled.buffer()
        packet.writeByte(MESSAGE_GAME)
        packet.writeByte(payload.buffer.readableBytes())
        packet.writeBytes(payload.buffer)
        val output = filter(StreamDirection.SERVER_TO_CLIENT, packet).single().toJagByteBuf()
        output.g1()
        output.g1()
        output.gSmart1or2()
        output.g1()
        return output.gjstr()
    }

    @Test
    fun `lifetime counters count from the first value seen`() {
        val filter = filter()
        // tracking_damage_dealt_to_npcs
        assertEquals(0, filter.varp(4514, 1_000_000))
        filter.tick()
        assertEquals(250, filter.varp(4514, 1_000_250))
        // account_credit is always zeroed.
        assertEquals(0, filter.varp(1780, 500))
    }

    @Test
    fun `hiscore totals, clues and the collection log overview are progress`() {
        val filter = filter(Settings(off = setOf(Setting.PRIVACY_ACCOUNT_STATE)))
        filter.tick()
        // total_completed_tombsofamascut, completed_clues_total, collection_overview_last_item0_date
        assertEquals(0, filter.varp(3646, 321))
        assertEquals(0, filter.varp(1116, 321))
        assertEquals(0, filter.varp(4624, 321))
    }

    @Test
    fun `the clock starts at 0 and the date moves with the header`() {
        val filter = filter(minuteShift = 600)
        assertEquals(29_000_000 - 600, filter.varp(3078, 29_000_000))
        assertEquals(0, filter.varp(3079, 5_000_000))
        assertEquals(0, filter.varp(4731, 5_000_000))
        // health_regen_timer: the second argument is a map_clock value.
        assertEquals(listOf(7, 10), filter.script(4716, 7, 5_000_010))
        filter.tick()
        assertEquals(1, filter.varp(3079, 5_000_001))
    }

    @Test
    fun `combat level, account age and clan are hidden`() {
        val filter = filter()
        // summary_sidepanel_combat_level_transmit and summary_sidepanel_age_transmit.
        assertEquals(listOf(1, 2, 0), filter.script(3954, 1, 2, 126))
        assertEquals(listOf(1, 2, 0), filter.script(3970, 1, 2, 543_210))
        // A different signature is left alone.
        assertEquals(listOf(1, 126), filter.script(3954, 1, 126))
        filter.tick()
        // clan_temp_transmit_0
        assertEquals(0, filter.varp(3019, 302 shl 8))
    }

    @Test
    fun `everything is kept with the settings off`() {
        val off =
            setOf(
                Setting.PRIVACY_ACCOUNT_STATE,
                Setting.PRIVACY_TIME_AND_WORLD,
                Setting.PRIVACY_STATS,
                Setting.PRIVACY_SOCIAL,
            )
        val filter = filter(Settings(off), minuteShift = 600)
        assertEquals(12345, filter.varp(4767, 12345))
        assertEquals(29_000_000, filter.varp(3078, 29_000_000))
        assertEquals(5_000_000, filter.varp(3079, 5_000_000))
        assertEquals(1_000_000, filter.varp(4514, 1_000_000))
        assertEquals(listOf(1, 2, 126), filter.script(3954, 1, 2, 126))
        assertEquals(302 shl 8, filter.varp(3019, 302 shl 8))
    }

    @Test
    fun `the recorded login time keeps the day and the seconds past the minute`() {
        val real = Instant.parse("2026-03-04T05:06:07.890Z").toEpochMilli()
        val recorded = RecordedHeader.timestamp(real)
        assertEquals(Instant.parse("2026-03-04T00:00:07.890Z").toEpochMilli(), recorded)
        assertEquals(5 * 60 + 6, RecordedHeader.minuteShift(real, recorded))
    }

    @Test
    fun `the recorded header hides the world and the file name the time`() {
        val real = Instant.parse("2026-03-04T23:59:07.890Z").toEpochMilli()
        val header = header(real, 302, "oldschool2.runescape.com")
        val recorded = RecordedHeader.of(header)
        assertEquals(0, recorded.worldId)
        assertEquals(RecordedHeader.PUBLIC_WORLD_HOST, recorded.worldHost)
        assertEquals(header.localPlayerIndex, recorded.localPlayerIndex)
        assertEquals("20260304.bin", recorded.fileName(includeTime = false))
        // A private server keeps its world; only the time changes.
        val local = RecordedHeader.of(header(real, 1, "localhost"))
        assertEquals(1, local.worldId)
        assertEquals("localhost", local.worldHost)
    }

    private fun header(
        timestamp: Long,
        world: Int,
        host: String,
    ): BinaryHeader =
        BinaryHeader(
            BinaryHeader.HEADER_VERSION,
            REVISION,
            1,
            1,
            1,
            timestamp,
            world,
            1,
            0,
            host,
            "-",
            42,
            ByteArray(0),
            "RuneLite",
            ByteArray(0),
        )

    private companion object {
        private const val REVISION = 243
        private const val SERVER_TICK_END = 23
        private const val VARP_RESET = 73
        private const val MESSAGE_GAME = 119
        private const val VARP_SMALL = 83
        private const val RUNCLIENTSCRIPT = 86
        private const val VARP_LARGE = 90
    }
}
