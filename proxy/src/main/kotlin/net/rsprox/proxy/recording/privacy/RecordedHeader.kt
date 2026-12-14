package net.rsprox.proxy.recording.privacy

import net.rsprox.proxy.binary.BinaryHeader
import net.rsprox.proxy.binary.isOldSchoolRuneScape

/**
 * The login time and world as [net.rsprox.shared.settings.Setting.PRIVACY_TIME_AND_WORLD] records them.
 *
 * The time moves to the start of its UTC day, keeping the milliseconds past the minute: the game's
 * `date_vars` varp carries those, so the clock and the varps stay consistent. The day stays because replay
 * picks the RuneLite build by date. A Jagex world becomes world 0 on a host that still ends in
 * `.runescape.com`, which is how recordings are recognised as Old School RuneScape.
 *
 * Only the copy written to disk changes: reconnecting compares the real world with the session's header.
 */
internal object RecordedHeader {
    private const val MINUTE_MILLIS: Long = 60_000
    private const val DAY_MILLIS: Long = 86_400_000
    internal const val PUBLIC_WORLD_HOST: String = "oldschool.runescape.com"

    fun timestamp(real: Long): Long = real - real.mod(DAY_MILLIS) + real.mod(MINUTE_MILLIS)

    /** Minutes to take off the game's `date_minutes` varp so it agrees with [timestamp]. */
    fun minuteShift(
        real: Long,
        recorded: Long,
    ): Int = (real.floorDiv(MINUTE_MILLIS) - recorded.floorDiv(MINUTE_MILLIS)).toInt()

    fun of(header: BinaryHeader): BinaryHeader {
        val timestamp = timestamp(header.timestamp)
        if (!header.isOldSchoolRuneScape()) return header.copy(timestamp = timestamp)
        return header.copy(timestamp = timestamp, worldId = 0, worldHost = PUBLIC_WORLD_HOST)
    }
}
