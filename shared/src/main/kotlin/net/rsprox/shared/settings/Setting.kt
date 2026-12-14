package net.rsprox.shared.settings

public enum class Setting(
    public val group: SettingGroup,
    public val category: SettingCategory,
    public val label: String,
    public val enabled: Boolean,
    public val tooltip: String? = null,
) {
    PREFER_SINGLE_QUOTE_ON_STRINGS(
        SettingGroup.LOGGING,
        SettingCategory.PREFS,
        "Prefer Single Quote",
        false,
        "When enabled, uses single quote whenever logging string-types. Otherwise, sticks to double quote.",
    ),
    SHOW_IDS_AFTER_SYMBOLS(
        SettingGroup.LOGGING,
        SettingCategory.PREFS,
        "Show Ids After Symbols",
        true,
        "When enabled and a symbol dictionary is provided, " +
            "will show ids after symbol names, e.g. \"armadyl_godsword (11802)\"",
    ),
    CONVERT_COORD_TO_JAGCOORD(
        SettingGroup.LOGGING,
        SettingCategory.PREFS,
        "Convert to Jag Coords",
        false,
        "Translates coords to the Jag format, e.g. (3200, 3200, 0) -> (0_50_50_0_0)",
    ),
    TRANSLATE_INSTANCED_COORDS(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Translate Instanced Coords",
        true,
        "Translates instanced coords to the static counterparts if possible.",
    ),
    COLLAPSE_INSTANCE_ZONES(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Collapse Instanced Zones",
        false,
        "Collapses a set of zones that is copied in a 1:1 manner in logging.",
    ),
    HIDE_RS3_LOBBY(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Hide RS3 Lobby",
        false,
        "Hides RuneScape 3 lobby packets in live and saved transcripts. Binary recordings retain all lobby data.",
    ),
    SKIP_FIRST_TICK(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Skip First Tick",
        false,
        "Skips logging all packets on game tick 0. Most of this is the initial state being assigned. " +
            "RuneScape 3 lobby packets are unaffected.",
    ),
    HIDE_UNNECESSARY_VARPS(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Hide Unnecessary Varps",
        true,
        "Hides the varp packet header if all the bit changes can be explained by varbits.",
    ),
    HIDE_SAME_VALUE_VARPS(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Hide Same Value Varps",
        true,
        "Hides varp entries if the old and new values are the same",
    ),
    INFER_CLIENTSCRIPT_NAMES(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Infer Clientscript Names",
        true,
        "Uses cache-specific clientscript names from RSProx Archive in the official dictionary.",
    ),
    INFER_CLIENTSCRIPT_TYPES(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Infer Clientscript Types",
        true,
        "Uses cache-specific clientscript signatures from RSProx Archive to identify argument types.",
    ),
    COLLAPSE_CLIENTSCRIPT_PARAMS(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Collapse Clientscript Params",
        true,
        "Collapses clientscript params & types by putting them all in one line.",
    ),
    DISABLE_DICTIONARY_NAMES(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Disable Dictionary Names",
        false,
        "Temporarily disable provided dictionary names for types. Dictionaries allow you to map number ids to text.",
    ),
    USE_OFFICIAL_DICTIONARY(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Use Official Dictionary",
        true,
        "Enables official gameval dictionary loaded from the cache. This will override custom user dictionary.",
    ),
    PREFER_OFFICIAL_DICTIONARY(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Prefer Official Dictionary",
        true,
        "Prefers official dictionary results over custom dictionary, if available. " +
            "Only works if official dictionary is enabled alongside.",
    ),
    PLAYER_EXT_INFO_INLINE(
        SettingGroup.LOGGING,
        SettingCategory.PLAYER_INFO,
        "Ext. Info Player Indicator",
        false,
        "Adds a short entry in-front of any extended info blocks, indicating the player on whom it is applied.",
    ),
    PLAYER_HIDE_INDEX(
        SettingGroup.LOGGING,
        SettingCategory.PLAYER_INFO,
        "Hide Player Indices",
        false,
        "Hides the index property in player info logs for all players.",
    ),
    PLAYER_INFO_HIDE_EMPTY(
        SettingGroup.LOGGING,
        SettingCategory.PLAYER_INFO,
        "Hide Empty Player Info",
        true,
        "Hides the player info packet entry if there are no logged entries to show.",
    ),
    PLAYER_INFO_LOCAL_PLAYER_ONLY(
        SettingGroup.LOGGING,
        SettingCategory.PLAYER_INFO,
        "Local Player Only",
        true,
        "Only show player info updates for the local player - everyone else shall be skipped.",
    ),
    NPC_EXT_INFO_INDICATOR(
        SettingGroup.LOGGING,
        SettingCategory.NPC_INFO,
        "Ext. Info NPC Indicator",
        false,
        "Adds a short entry in-front of any extended info blocks, indicating the NPC on whom it is applied.",
    ),
    HIDE_NPC_INDICES(
        SettingGroup.LOGGING,
        SettingCategory.NPC_INFO,
        "Hide NPC Indices",
        false,
        "Hides the index property in NPC info logs for all NPCs.",
    ),
    NPC_INFO_HIDE_EMPTY(
        SettingGroup.LOGGING,
        SettingCategory.NPC_INFO,
        "Hide Empty Npc Info",
        true,
        "Hides the NPC info packet entry if there are no logged entries to show.",
    ),
    EXACTMOVE_SUBTRACT_FIRST_DELAY(
        SettingGroup.LOGGING,
        SettingCategory.MISC,
        "Exactmove Delays",
        false,
        "Subtracts delay1 from delay2 when logging exactmove. " +
            "The variables will be logged as \"delay\" and \"duration\" afterwards.",
    ),
    WORLDENTITY_INFO_HIDE_EMPTY(
        SettingGroup.LOGGING,
        SettingCategory.WORLDENTITY_INFO,
        "Hide Empty World Entity Info",
        true,
        "Hides the World Entity info packet entry if there are no logged entries to show.",
    ),
    WORLDENTITY_INFO_DECIMAL_COORDS(
        SettingGroup.LOGGING,
        SettingCategory.WORLDENTITY_INFO,
        "World Entity Info Decimal Coords",
        true,
        "Shows decimal coordinates for world entities (e.g. 3200.75 instead of x=3200, finex=96). " +
            "Does not work if Jagex-style coordinates are enabled.",
    ),
    PRIVACY_ACCOUNT_IDENTITY(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Account Hash",
        true,
        "Leaves the account hash out of new recordings' headers and file names.",
    ),
    PRIVACY_DISPLAY_NAMES(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Display Names",
        true,
        "Replaces your display name and other players' names with same-length placeholders " +
            "in recordings and the live view.",
    ),
    PRIVACY_SOCIAL(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Friends, Ignores and Clans",
        true,
        "Leaves friends lists, ignore lists, friends chat, clan and group packets out of recordings, " +
            "and zeroes the clan varps (clan home world, rank, membership).",
    ),
    PRIVACY_CHAT(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Chat",
        true,
        "Leaves public, private, friends chat and clan messages out of recordings, " +
            "blanks overhead chat and text typed into input dialogs.",
    ),
    PRIVACY_OTHER_PLAYERS(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Other Players",
        true,
        "Blanks other players' combat level, total level and colours, and leaves broadcasts out of recordings.",
    ),
    PRIVACY_STATS(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Stats and XP",
        true,
        "Leaves skill levels and experience out of recordings, along with level-up messages, " +
            "your combat level and total level (in appearance and in the side panel scripts).",
    ),
    PRIVACY_QUESTS(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Quest Progress",
        true,
        "Zeroes quest, miniquest, achievement diary and quest point varps in recordings, " +
            "and quest completion messages.",
    ),
    PRIVACY_BOSS_PROGRESS(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Kill Counts, Times and CAs",
        true,
        "Zeroes kill count, raid and boss total, personal best, combat achievement, clue count and " +
            "Slayer varps in recordings, and the matching chat messages.",
    ),
    PRIVACY_PETS(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Pets",
        true,
        "Draws your follower and the pets in houses as an invisible NPC in recordings, without their " +
            "animations, and zeroes the pet varps and pet drop messages.",
    ),
    // The name predates the pets' own setting; it is kept so saved settings still apply.
    PRIVACY_PETS_COLLECTION(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Collection Log",
        true,
        "Zeroes collection log varps (including the last items obtained and their dates) in recordings, " +
            "leaves the collection log inventory out, and redacts collection log messages.",
    ),
    PRIVACY_BANK(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Bank and GE Offers",
        true,
        "Leaves bank, seed vault and group storage inventories and Grand Exchange offers out of recordings.",
    ),
    PRIVACY_TIME_AND_WORLD(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Login Time and World",
        true,
        "Records the login time as the start of its day (UTC) and the world as 0, names the file by date " +
            "only, and shifts the game's date and clock varps to match.",
    ),
    PRIVACY_ACCOUNT_STATE(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Account State",
        true,
        "Zeroes the account's saved state sent at login (every varp but a few combat and interface ones), " +
            "lifetime counters (shown from 0), account age and account credit.",
    ),
    PRIVACY_BEHAVIOUR(
        SettingGroup.LOGGING,
        SettingCategory.RECORDING_PRIVACY,
        "Hide Input and Telemetry",
        true,
        "Leaves mouse, keyboard, camera, focus, window size, ping, telemetry and client-check packets " +
            "out of recordings, and records your own packets at the time of the server packet before them.",
    ),
}
