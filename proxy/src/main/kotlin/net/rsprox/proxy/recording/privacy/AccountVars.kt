package net.rsprox.proxy.recording.privacy

import net.rsprox.shared.settings.Setting

/**
 * Varps and client script arguments that identify an account without being progress in the usual sense:
 * the game's clock, lifetime counters, clan state, combat level and account age. Ids are cache ids, which
 * stay the same across revisions; names are the cache's gameval names.
 */
internal object AccountVars {
    /** `date_minutes`: minutes since the Unix epoch, UTC. Shifted by [RecordedHeader.minuteShift]. */
    const val DATE_MINUTES: Int = 3078

    /** `map_clock` (game ticks, counting from the world's start) and `login_time` (`map_clock` at login). */
    val CLOCK: Set<Int> = setOf(3079, 4731)

    /**
     * Lifetime counters, recorded as the change since the first value seen, so a recording still shows
     * the damage, food and kills during it. `tracking_*` 4510-4527 (bosses killed, coins gained and lost,
     * damage dealt and taken, clues, deaths, food eaten, potions sipped, highest value worn, monsters and
     * players killed, playtime, special attacks, logs, ore, fish), `tracking_playtime_leagues_last_login`
     * and `tracking_max_damage_taken_in_4_ticks`. The packed `tracking_*` varps are in [HIDDEN] instead.
     */
    val COUNTERS: Set<Int> = (4510..4527).toSet() + setOf(5482, 6002)

    /**
     * Zeroed whenever they are sent: `tracking_misc_1` (highest hit), `bank_slot_tracking`, `tracking_death_blow`
     * (chances lived, killing damage), `account_credit` and `account_messages`.
     */
    val HIDDEN: Set<Int> = setOf(4509, 4528, 6003, 1780, 1781)

    /**
     * `clan_temp_transmit_0` (clan rank, home world, guest clan, founder) and `clan_perm_transmit_0` (clan
     * member list settings), zeroed with the clan packets.
     */
    val CLAN: Set<Int> = setOf(3019, 3021)

    /**
     * Varps kept in the login state: what the client needs to show the fight as it was, and the clock varps
     * the time setting handles on its own.
     */
    val KEPT_AT_LOGIN: Set<Int> =
        setOf(
            19, // musicloop
            43, // com_mode (attack style)
            46, // com_stance
            83, // prayer0 (active prayers)
            84, // prayer1 (quick prayers selected)
            102, // poison
            108, // lastcastspell (autocast)
            172, // option_nodef (auto retaliate)
            173, // option_run
            300, // sa_energy
            301, // sa_attack
            375, // armourhitsound (quick prayers active)
            439, // alternate_spells (spellbook)
            456, // disease
            843, // randomhitsound
            1021, // toplevel_temp (multiway indicator, minimap)
            1682, // hpbar_hud_info
            1683, // hpbar_hud_npc
            2710, // hpbar_hud_info_2
            2711, // hpbar_hud_info_3
            3077, // date_vars (seconds and milliseconds past the minute)
            3078, // date_minutes
            3079, // map_clock
            3777, // poison_2
            3883, // music_current_track
            4731, // login_time
            5990, // hpbar_hud_info_4
            5991, // hpbar_hud_show_extra_bar
        )

    enum class ScriptArgument {
        ZERO,
        CLOCK,
    }

    class ScriptRule(
        /** The script's argument types, to skip a script whose signature changed. */
        val types: String,
        /** The argument's position in [types]. */
        val index: Int,
        val action: ScriptArgument,
        val setting: Setting,
    )

    val SCRIPTS: Map<Int, ScriptRule> =
        mapOf(
            // summary_sidepanel_combat_level_transmit
            3954 to ScriptRule("iii", 2, ScriptArgument.ZERO, Setting.PRIVACY_STATS),
            // pvp_icons_comlevelrange: own combat level, sent again during play
            5224 to ScriptRule("i", 0, ScriptArgument.ZERO, Setting.PRIVACY_STATS),
            // summary_sidepanel_age_transmit: account age in minutes
            3970 to ScriptRule("iii", 2, ScriptArgument.ZERO, Setting.PRIVACY_ACCOUNT_STATE),
            // client_setup_onlogin
            876 to ScriptRule("iiss", 0, ScriptArgument.CLOCK, Setting.PRIVACY_TIME_AND_WORLD),
            // health_regen_timer, health_regen_orbs_synch, spec_regen_timer, spec_regen_orbs_synch
            4716 to ScriptRule("ii", 1, ScriptArgument.CLOCK, Setting.PRIVACY_TIME_AND_WORLD),
            4717 to ScriptRule("i", 0, ScriptArgument.CLOCK, Setting.PRIVACY_TIME_AND_WORLD),
            4721 to ScriptRule("ii", 1, ScriptArgument.CLOCK, Setting.PRIVACY_TIME_AND_WORLD),
            4722 to ScriptRule("i", 0, ScriptArgument.CLOCK, Setting.PRIVACY_TIME_AND_WORLD),
        )
}
