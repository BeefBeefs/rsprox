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

    private fun RecordingPrivacyFilter.tick() {
        val output = filter(StreamDirection.SERVER_TO_CLIENT, Unpooled.wrappedBuffer(byteArrayOf(SERVER_TICK_END.toByte())))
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
        private const val VARP_SMALL = 83
        private const val RUNCLIENTSCRIPT = 86
        private const val VARP_LARGE = 90
    }
}
