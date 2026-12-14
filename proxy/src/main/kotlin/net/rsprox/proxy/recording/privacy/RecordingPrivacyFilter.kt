package net.rsprox.proxy.recording.privacy

import com.github.michaelbull.logging.InlineLogger
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.compression.HuffmanCodec
import net.rsprot.protocol.Prot
import net.rsprox.cache.api.Cache
import net.rsprox.protocol.exceptions.DecodeError
import net.rsprox.protocol.game.outgoing.model.info.npcinfo.NpcInfoPrivacyListener
import net.rsprox.protocol.game.outgoing.model.info.npcinfo.NpcPrivacyIdKind
import net.rsprox.protocol.game.outgoing.model.info.playerinfo.PlayerInfoPrivacyListener
import net.rsprox.protocol.game.outgoing.model.info.playerinfo.PrivacyDataEncoding
import net.rsprox.protocol.session.AttributeMap
import net.rsprox.protocol.session.Session
import net.rsprox.protocol.session.npcInfoPrivacyListener
import net.rsprox.protocol.session.playerInfoPrivacyListener
import net.rsprox.proxy.binary.BinaryStream
import net.rsprox.proxy.huffman.HuffmanProvider
import net.rsprox.proxy.plugin.RevisionDecoder
import net.rsprox.shared.StreamDirection
import net.rsprox.shared.settings.Setting
import net.rsprox.shared.settings.SettingCategory
import net.rsprox.shared.settings.SettingSet

/**
 * Removes or rewrites personal data in packets before they are recorded or shown in the live view.
 * Forwarding to the game is untouched: this only sees the recorder's copy.
 *
 * Every `PRIVACY_*` setting turns one part on. Packets are rewritten in place where other packets depend
 * on their size, and packet groups are held back until they are complete so their length still matches.
 * Whenever a packet cannot be checked, it is left out rather than recorded as is.
 */
public class RecordingPrivacyFilter internal constructor(
    private val revision: Int,
    private val localPlayerIndex: Int,
    private val settings: () -> SettingSet,
    private val progressVars: ProgressVars,
    private val huffman: () -> HuffmanCodec,
    private val minuteShift: Int,
) {
    /**
     * [minuteShift] is how many minutes earlier the recording's header says the login was (see
     * [RecordedHeader]); the game's date varp is moved by as much.
     */
    public constructor(
        revision: Int,
        localPlayerIndex: Int,
        settings: () -> SettingSet,
        minuteShift: Int = 0,
    ) : this(revision, localPlayerIndex, settings, ProgressVars.DEFAULT, { HuffmanProvider.get() }, minuteShift)

    private val layout = PrivacyLayout.of(revision)
    private val names = NamePseudonyms()
    private val listener = Listener()
    private val npcListener = NpcListener()
    private var decoder: RevisionDecoder? = null
    private var session: Session? = null
    private var playerInfoBroken = false
    private var npcInfoBroken = false
    private var pets: Lazy<PetTypes?> = lazyOf(null)
    private var varpBits: Lazy<VarpBits> = lazyOf(VarpBits.WHOLE_VARPS)
    private var group: PendingGroup? = null
    private var active: SettingSet? = null
    private val warned = mutableSetOf<String>()

    /** Whether the first tick has passed: the varps before it are the account's saved state. */
    private var loginStateSent = false

    /** The first `map_clock` value seen, so the clock starts at 0. */
    private var clockBase: Int? = null

    /** The first value of each lifetime counter. */
    private val counterBases = mutableMapOf<Int, Int>()

    /**
     * The last value sent and the value recorded for each varp hidden in the login state. A varp is often
     * sent again with only some of its varbits changed (or none); only those show their real value.
     */
    private val sentVarps = mutableMapOf<Int, Int>()
    private val recordedVarps = mutableMapOf<Int, Int>()

    /**
     * Gives the filter the revision's decoders; until then, packets are left out while any part is on.
     * The [cache] tells which NPCs are pets (without it, NPC info is left out while pets are hidden) and
     * where varbits sit in their varps (without it, a varp sent again shows all of it if any bit changed).
     */
    public fun attach(
        decoder: RevisionDecoder,
        cache: Cache? = null,
    ) {
        if (cache == null) {
            attach(decoder, lazyOf(null))
        } else {
            attach(decoder, lazy { PetTypes.of(cache) }, lazy { VarpBits.of(cache) })
        }
    }

    internal fun attach(
        decoder: RevisionDecoder,
        pets: Lazy<PetTypes?>,
        varpBits: Lazy<VarpBits> = lazyOf(VarpBits.WHOLE_VARPS),
    ) {
        this.decoder = decoder
        this.pets = pets
        this.varpBits = varpBits
        this.session =
            Session(localPlayerIndex, AttributeMap()).also {
                it.playerInfoPrivacyListener = listener
                it.npcInfoPrivacyListener = npcListener
            }
    }

    /** Whether client packets should be recorded at the time of the server packet before them. */
    public fun hidesInputTiming(): Boolean = settings()[Setting.PRIVACY_BEHAVIOUR]

    /**
     * Takes ownership of [packet] (its opcode, size and payload, as recorded) and returns what to record
     * in its place, in order. The list can be empty, or hold packets held back from earlier calls.
     */
    public fun filter(
        direction: StreamDirection,
        packet: ByteBuf,
    ): List<ByteBuf> {
        val bytes = ByteArray(packet.readableBytes())
        packet.getBytes(packet.readerIndex(), bytes)
        packet.release()
        val active = settings()
        this.active = active
        val anyEnabled = PACKET_SETTINGS.any { active[it] }
        val decoder = this.decoder
        if (decoder == null) {
            if (!anyEnabled) return listOf(Unpooled.wrappedBuffer(bytes))
            warnOnce("no-decoder") {
                "No decoder for revision $revision: packets are left out of the recording while " +
                    "recording privacy settings are on."
            }
            return emptyList()
        }
        val output =
            try {
                filterPacket(decoder, direction, bytes, anyEnabled)
            } catch (error: Exception) {
                if (!anyEnabled) return listOf(Unpooled.wrappedBuffer(bytes))
                // Never log the packet: it is what the filter was meant to keep out.
                warnOnce("filter-${error.javaClass.name}") {
                    "Recording privacy could not check a packet and left it out: ${error.javaClass.simpleName}"
                }
                Output.Dropped(bytes.size)
            }
        return if (direction == StreamDirection.SERVER_TO_CLIENT) group(output) else output.packets()
    }

    /** Releases anything held back, for the end of a recording. */
    public fun close(): List<ByteBuf> {
        val pending = group ?: return emptyList()
        group = null
        return pending.flush()
    }

    private fun filterPacket(
        decoder: RevisionDecoder,
        direction: StreamDirection,
        bytes: ByteArray,
        anyEnabled: Boolean,
    ): Output {
        val buffer = Unpooled.wrappedBuffer(bytes)
        val opcode = BinaryStream.decodeOpcode(buffer, direction)
        val provider =
            if (direction == StreamDirection.CLIENT_TO_SERVER) {
                decoder.gameClientProtProvider
            } else {
                decoder.gameServerProtProvider
            }
        val prot = provider[opcode]
        val opcodeLength = if (direction == StreamDirection.CLIENT_TO_SERVER || opcode < 0x80) 1 else 2
        val size = BinaryStream.decodeSize(buffer, prot)
        val payloadStart = buffer.readerIndex()
        val payload = bytes.copyOfRange(payloadStart, payloadStart + size)
        val name = prot.toString()
        val packet = Packet(name, prot, bytes.copyOfRange(0, opcodeLength), payload, bytes.size)

        if (direction == StreamDirection.SERVER_TO_CLIENT) {
            // The decoders are run on every server packet, so player info always has the state it needs.
            val edits = decodeForState(decoder, opcode, packet)
            if (name == "SERVER_TICK_END") loginStateSent = true
            if (name == "VARP_RESET") resetVarps()
            if (!anyEnabled) return Output.Kept(packet, payload)
            if (name == "PACKET_GROUP_START") return Output.GroupStart(packet)
            return filterServer(packet, edits)
        }
        if (!anyEnabled) return Output.Kept(packet, payload)
        return filterClient(packet)
    }

    private fun decodeForState(
        decoder: RevisionDecoder,
        opcode: Int,
        packet: Packet,
    ): List<Edit>? {
        val session = checkNotNull(session)
        val playerInfo = packet.name.startsWith("PLAYER_INFO")
        listener.begin()
        npcListener.begin()
        try {
            decoder.decodeServerPacket(opcode, Unpooled.wrappedBuffer(packet.payload).toJagByteBuf(), session)
        } catch (error: Throwable) {
            if (packet.name.startsWith("NPC_INFO")) {
                npcInfoBroken = true
                warnOnce("npc-info-state") {
                    "Recording privacy lost track of NPC info (${error.javaClass.simpleName}); " +
                        "NPC info is left out of the rest of this recording while pets are hidden."
                }
            }
            if (playerInfo || error is DecodeError) {
                playerInfoBroken = true
                warnOnce("player-info-state") {
                    "Recording privacy lost track of player info (${error.javaClass.simpleName}); " +
                        "player info is left out of the rest of this recording."
                }
            }
            return null
        }
        return if (playerInfo) listener.end() else null
    }

    private fun filterServer(
        packet: Packet,
        playerInfoEdits: List<Edit>?,
    ): Output {
        val name = packet.name
        val payload = packet.payload
        return when {
            name.startsWith("PLAYER_INFO") -> filterPlayerInfo(packet, playerInfoEdits)
            name.startsWith("NPC_INFO") -> filterNpcInfo(packet)
            on(Setting.PRIVACY_SOCIAL) && isServerSocial(name) -> packet.drop()
            on(Setting.PRIVACY_CHAT) && name in SERVER_CHAT -> packet.drop()
            on(Setting.PRIVACY_STATS) && name in SERVER_STATS -> packet.drop()
            on(Setting.PRIVACY_BANK) && name.startsWith("UPDATE_STOCKMARKET_SLOT") -> packet.drop()
            name == "UPDATE_INV_FULL" || name == "UPDATE_INV_PARTIAL" -> {
                // Both start with a 4-byte component and a plain 2-byte inventory id in every revision.
                val inventory = ((payload[4].toInt() and 0xFF) shl 8) or (payload[5].toInt() and 0xFF)
                if (isHiddenInventory(inventory)) packet.drop() else packet.keep()
            }
            name == "UPDATE_INV_STOPTRANSMIT" -> {
                val layout = layout ?: return packet.drop()
                val inventory = PrivacyLayout.read(Unpooled.wrappedBuffer(payload).toJagByteBuf(), layout.invStopTransmit)
                if (isHiddenInventory(inventory)) packet.drop() else packet.keep()
            }
            name == "VARP_SMALL" -> filterVarp(packet, layout?.varpSmall)
            name == "VARP_LARGE" -> filterVarp(packet, layout?.varpLarge)
            name == "MESSAGE_GAME" -> filterGameMessage(packet)
            name == "IF_SETTEXT" -> filterSetText(packet)
            name == "RUNCLIENTSCRIPT" -> filterClientScript(packet)
            else -> packet.keep()
        }
    }

    private fun filterClient(packet: Packet): Output {
        val name = packet.name
        return when {
            on(Setting.PRIVACY_BEHAVIOUR) && (name.startsWith("EVENT_") || name in CLIENT_BEHAVIOUR) -> packet.drop()
            on(Setting.PRIVACY_SOCIAL) && isClientSocial(name) -> packet.drop()
            on(Setting.PRIVACY_CHAT) && name in CLIENT_CHAT -> packet.drop()
            on(Setting.PRIVACY_DISPLAY_NAMES) && name in CLIENT_NAMES -> packet.drop()
            (on(Setting.PRIVACY_CHAT) || on(Setting.PRIVACY_DISPLAY_NAMES)) && name in CLIENT_TYPED_TEXT -> {
                // A single string: keep its length, blank its contents.
                val text = Unpooled.wrappedBuffer(packet.payload).toJagByteBuf().gjstr()
                val output = Unpooled.buffer(text.length + 1).toJagByteBuf()
                output.pjstr("*".repeat(text.length))
                packet.keep(output.buffer.toByteArray())
            }
            else -> packet.keep()
        }
    }

    private fun filterPlayerInfo(
        packet: Packet,
        edits: List<Edit>?,
    ): Output {
        if (!PLAYER_INFO_SETTINGS.any(::on)) return packet.keep()
        if (playerInfoBroken || edits == null || listener.failed) return packet.drop()
        if (edits.isEmpty()) return packet.keep()
        val payload = packet.payload.copyOf()
        for (edit in edits) {
            edit.bytes.copyInto(payload, edit.offset)
        }
        return packet.keep(payload)
    }

    /** Pets become an NPC with no model, and their animations and spot animations are cleared. */
    private fun filterNpcInfo(packet: Packet): Output {
        if (!on(Setting.PRIVACY_PETS)) return packet.keep()
        if (npcInfoBroken || npcListener.failed || pets.value == null) return packet.drop()
        val edits = npcListener.end()
        if (edits.isEmpty()) return packet.keep()
        val payload = packet.payload.copyOf()
        for (edit in edits) edit.apply(payload)
        return packet.keep(payload)
    }

    private fun filterVarp(
        packet: Packet,
        fields: List<String>?,
    ): Output {
        if (fields == null) return packet.drop()
        val input = Unpooled.wrappedBuffer(packet.payload).toJagByteBuf()
        val values = fields.map { PrivacyLayout.read(input, it) }
        val idIndex = fields.indexOfFirst { PrivacyLayout.width(it) == 2 }
        val valueIndex = 1 - idIndex
        val id = values[idIndex]
        val value = values[valueIndex]
        var scrubbed = varpValue(id, value) and progressVars.mask(id, ::on).inv()
        if (PrivacyLayout.width(fields[valueIndex]) == 1) {
            // A rebased value can leave the byte range; keep it in the packet's 1-byte field.
            scrubbed = scrubbed.coerceIn(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt())
        }
        if (scrubbed == value) return packet.keep()
        val output = Unpooled.buffer(packet.payload.size).toJagByteBuf()
        for ((index, field) in fields.withIndex()) {
            PrivacyLayout.write(output, field, if (index == valueIndex) scrubbed else values[index])
        }
        return packet.keep(output.buffer.toByteArray())
    }

    /** The value to record for varp [id], before the progress masks. */
    private fun varpValue(
        id: Int,
        value: Int,
    ): Int {
        if (on(Setting.PRIVACY_TIME_AND_WORLD)) {
            if (id == AccountVars.DATE_MINUTES) return if (value == 0) 0 else value - minuteShift
            if (id in AccountVars.CLOCK) return clock(value)
        }
        if (on(Setting.PRIVACY_SOCIAL) && id in AccountVars.CLAN) return 0
        if (on(Setting.PRIVACY_ACCOUNT_STATE)) {
            if (id in AccountVars.COUNTERS) return value - counterBases.getOrPut(id) { value }
            if (id in AccountVars.HIDDEN) return 0
            if (id !in AccountVars.KEPT_AT_LOGIN) return accountState(id, value)
        }
        return value
    }

    /**
     * A varp hidden in the login state: 0 until the first tick, then only the varbits that change take their
     * new value. A varp sent again unchanged, or with one varbit changed, keeps the rest hidden.
     */
    private fun accountState(
        id: Int,
        value: Int,
    ): Int {
        val previous = sentVarps.put(id, value) ?: 0
        val recorded =
            if (!loginStateSent) {
                0
            } else {
                val changed = varpBits.value.changed(id, value xor previous)
                (recordedVarps[id] ?: 0) and changed.inv() or (value and changed)
            }
        recordedVarps[id] = recorded
        return recorded
    }

    /** The client sets every varp to 0, and the server usually sends the account's state again. */
    private fun resetVarps() {
        sentVarps.clear()
        recordedVarps.clear()
        loginStateSent = false
    }

    /** A `map_clock` value counted from the first one seen. */
    private fun clock(value: Int): Int {
        if (value == 0) return 0
        val base = clockBase ?: value.also { clockBase = it }
        return value - base
    }

    private fun filterGameMessage(packet: Packet): Output {
        val input = Unpooled.wrappedBuffer(packet.payload)
        val buffer = input.toJagByteBuf()
        val type = buffer.gSmart1or2()
        val hasName = buffer.g1()
        val name = if (hasName == 1) buffer.gjstr() else null
        val text = buffer.gjstr()
        val trailing = ByteArray(input.readableBytes()).also(input::readBytes)

        if (on(Setting.PRIVACY_CHAT) && type in CHAT_MESSAGE_TYPES) return packet.drop()
        if (on(Setting.PRIVACY_SOCIAL) && type in SOCIAL_MESSAGE_TYPES) return packet.drop()
        if (on(Setting.PRIVACY_OTHER_PLAYERS) && type == BROADCAST_MESSAGE_TYPE) return packet.drop()

        var newText = text
        for ((setting, pattern) in REDACTED_MESSAGES) {
            if (on(setting) && pattern.containsMatchIn(text)) {
                newText = REDACTED
                break
            }
        }
        var newName = name
        if (on(Setting.PRIVACY_DISPLAY_NAMES)) {
            newName = name?.let(::replaceName)
            newText = names.replaceKnown(newText)
        }
        if (newText == text && newName == name) return packet.keep()
        val output = Unpooled.buffer(packet.payload.size).toJagByteBuf()
        output.pSmart1or2(type)
        output.p1(hasName)
        if (newName != null) output.pjstr(newName)
        output.pjstr(newText)
        output.pdata(trailing)
        return packet.keep(output.buffer.toByteArray())
    }

    private fun filterSetText(packet: Packet): Output {
        if (!on(Setting.PRIVACY_DISPLAY_NAMES)) return packet.keep()
        val layout = layout ?: return packet.drop()
        val payload = packet.payload
        val textStart = if (layout.textFirst) 0 else 4
        val textEnd = if (layout.textFirst) payload.size - 4 else payload.size
        val text = Unpooled.wrappedBuffer(payload, textStart, textEnd - textStart).toJagByteBuf().gjstr()
        val newText = names.replaceKnown(text)
        if (newText == text) return packet.keep()
        val output = Unpooled.buffer(payload.size).toJagByteBuf()
        if (!layout.textFirst) output.pdata(payload, 0, 4)
        output.pjstr(newText)
        if (layout.textFirst) output.pdata(payload, payload.size - 4, 4)
        return packet.keep(output.buffer.toByteArray())
    }

    private fun filterClientScript(packet: Packet): Output {
        val input = Unpooled.wrappedBuffer(packet.payload)
        val buffer = input.toJagByteBuf()
        val types = buffer.gjstr()
        // The script id is the last field.
        val scriptId = Unpooled.wrappedBuffer(packet.payload, packet.payload.size - 4, 4).readInt()
        val rule = AccountVars.SCRIPTS[scriptId]?.takeIf { it.types == types && on(it.setting) }
        val hideNames = on(Setting.PRIVACY_DISPLAY_NAMES)
        if (!hideNames && rule == null) return packet.keep()
        val output = Unpooled.buffer(packet.payload.size).toJagByteBuf()
        output.pjstr(types)
        var changed = false
        fun copy(from: Int) {
            output.pdata(packet.payload, from, input.readerIndex() - from)
        }
        fun string(text: String) {
            val replaced = if (hideNames) names.replaceKnown(text) else text
            if (replaced != text) changed = true
            output.pjstr(replaced)
        }
        // Arguments follow in reverse order of their type characters, as the decoders read them.
        for ((position, char) in types.withIndex().reversed()) {
            val start = input.readerIndex()
            when (char) {
                'W' -> {
                    repeat(buffer.gVarInt2()) { buffer.gVarInt2s() }
                    copy(start)
                }
                'X' -> {
                    val count = buffer.gVarInt2()
                    output.pVarInt2(count)
                    repeat(count) { string(buffer.gjstr()) }
                }
                's' -> string(buffer.gjstr())
                'Ï' -> {
                    buffer.g8()
                    copy(start)
                }
                else -> {
                    val value = buffer.g4()
                    if (rule != null && rule.index == position) {
                        val replaced =
                            when (rule.action) {
                                AccountVars.ScriptArgument.ZERO -> 0
                                AccountVars.ScriptArgument.CLOCK -> clock(value)
                            }
                        if (replaced != value) changed = true
                        output.p4(replaced)
                    } else {
                        copy(start)
                    }
                }
            }
        }
        val rest = input.readerIndex()
        input.readerIndex(input.writerIndex())
        copy(rest)
        return if (changed) packet.keep(output.buffer.toByteArray()) else packet.keep()
    }

    private fun isHiddenInventory(inventory: Int): Boolean =
        (on(Setting.PRIVACY_BANK) && inventory in BANK_INVENTORIES) ||
            (on(Setting.PRIVACY_PETS_COLLECTION) && inventory == COLLECTION_LOG_INVENTORY)

    /** A name as messages carry it: chat icons such as `<img=2>` are kept and the name after them replaced. */
    private fun replaceName(name: String): String {
        val match = ICON_PREFIX.matchEntire(name) ?: return names.replace(name)
        val (icons, rest) = match.destructured
        return icons + names.replace(rest)
    }

    private fun on(setting: Setting): Boolean = checkNotNull(active)[setting]

    private fun group(output: Output): List<ByteBuf> {
        if (output is Output.GroupStart) {
            val earlier = close()
            val length =
                Unpooled
                    .wrappedBuffer(output.packet.payload)
                    .toJagByteBuf()
                    .g2s()
            group = PendingGroup(output.packet, length)
            return earlier
        }
        val pending = group ?: return output.packets()
        pending.remaining -= output.originalLength
        if (output is Output.Kept) pending.packets += output.encode()
        if (pending.remaining > 0) return emptyList()
        group = null
        return pending.flush()
    }

    private inline fun warnOnce(
        key: String,
        message: () -> String,
    ) {
        if (warned.add(key)) logger.warn(message)
    }

    private inner class Listener : PlayerInfoPrivacyListener {
        private var edits = mutableListOf<Edit>()
        var failed: Boolean = false
            private set

        fun begin() {
            edits = mutableListOf()
            failed = false
        }

        fun end(): List<Edit> = edits

        override fun appearance(
            playerIndex: Int,
            offset: Int,
            data: ByteArray,
            encoding: PrivacyDataEncoding,
        ) {
            val active = active ?: return
            try {
                val block = data.copyOf()
                if (scrubAppearance(playerIndex, block, active)) {
                    edits += Edit(offset, encode(block, encoding))
                }
            } catch (_: Exception) {
                failed = true
            }
        }

        override fun chat(
            playerIndex: Int,
            offset: Int,
            data: ByteArray,
            encoding: PrivacyDataEncoding,
        ) {
            val active = active ?: return
            if (!active[Setting.PRIVACY_CHAT]) return
            try {
                edits += Edit(offset, encode(blankChat(data), encoding))
            } catch (_: Exception) {
                failed = true
            }
        }
    }

    /** Follows which NPCs are pets, and where their types and animations are in the payload being decoded. */
    private inner class NpcListener : NpcInfoPrivacyListener {
        private val petIndices = mutableSetOf<Int>()
        private var edits = mutableListOf<NpcEdit>()
        var failed: Boolean = false
            private set

        fun begin() {
            edits = mutableListOf()
            failed = false
        }

        fun end(): List<NpcEdit> = edits

        private fun isPet(id: Int): Boolean = pets.value?.isPet(id) ?: false

        override fun type(
            npcIndex: Int,
            id: Int,
            bitOffset: Int,
            bitCount: Int,
        ) {
            if (!isPet(id)) {
                petIndices -= npcIndex
                return
            }
            petIndices += npcIndex
            if (PetTypes.PLACEHOLDER >= 1 shl bitCount) {
                failed = true
                return
            }
            edits += NpcEdit.Bits(bitOffset, bitCount, PetTypes.PLACEHOLDER)
        }

        override fun extendedId(
            npcIndex: Int,
            kind: NpcPrivacyIdKind,
            id: Int,
            offset: Int,
            field: String,
        ) {
            if (kind == NpcPrivacyIdKind.TRANSFORMATION && isPet(id)) petIndices += npcIndex
            if (npcIndex !in petIndices) return
            val replacement = if (kind == NpcPrivacyIdKind.TRANSFORMATION) PetTypes.PLACEHOLDER else NO_ID
            val output = Unpooled.buffer(2).toJagByteBuf()
            PrivacyLayout.write(output, field, replacement)
            edits += NpcEdit.Bytes(offset, output.buffer.toByteArray())
        }
    }

    /** Rewrites a decoded appearance block in place; true if anything changed. */
    private fun scrubAppearance(
        playerIndex: Int,
        block: ByteArray,
        active: SettingSet,
    ): Boolean {
        val self = playerIndex == localPlayerIndex
        val fields = AppearanceFields.parse(block)
        var changed = false
        val name = String(block, fields.nameStart, fields.nameLength, Charsets.ISO_8859_1)
        if (self) names.registerSelf(name)
        if (active[Setting.PRIVACY_DISPLAY_NAMES] && name.isNotEmpty()) {
            val placeholder = names.replace(name).toByteArray(Charsets.ISO_8859_1)
            check(placeholder.size == fields.nameLength)
            placeholder.copyInto(block, fields.nameStart)
            changed = true
        }
        val hideLevels = if (self) active[Setting.PRIVACY_STATS] else active[Setting.PRIVACY_OTHER_PLAYERS]
        if (hideLevels) {
            // Combat level (1 byte) and total skill level (2 bytes) follow the name's terminator.
            block.fill(0, fields.combatLevel, fields.combatLevel + 3)
            changed = true
        }
        if (!self && active[Setting.PRIVACY_OTHER_PLAYERS]) {
            block.fill(0, fields.colours, fields.colours + AppearanceFields.COLOUR_COUNT)
            changed = true
        }
        return changed
    }

    /**
     * Asterisks (and spaces, to make up the length) whose Huffman encoding takes exactly as many bytes
     * as the original text: the decoders reject a block that is not filled exactly.
     */
    private fun blankChat(data: ByteArray): ByteArray {
        val codec = huffman()
        val length = codec.decode(Unpooled.wrappedBuffer(data)).length
        for (stars in length downTo 0) {
            for (spaces in 0..MAX_PADDING_SPACES) {
                val encoded = Unpooled.buffer()
                codec.encode(encoded, "*".repeat(stars) + " ".repeat(spaces))
                if (encoded.readableBytes() == data.size) {
                    return ByteArray(data.size).also(encoded::readBytes)
                }
                if (encoded.readableBytes() > data.size) break
            }
        }
        error("No blank text fits ${data.size} Huffman bytes.")
    }

    private class Packet(
        val name: String,
        val prot: Prot,
        val opcode: ByteArray,
        val payload: ByteArray,
        val originalLength: Int,
    ) {
        fun keep(payload: ByteArray = this.payload): Output = Output.Kept(this, payload)

        fun drop(): Output = Output.Dropped(originalLength)
    }

    private sealed interface Output {
        val originalLength: Int

        class Kept(
            val packet: Packet,
            val payload: ByteArray,
        ) : Output {
            override val originalLength: Int get() = packet.originalLength

            fun encode(): ByteBuf = encodePacket(packet.opcode, packet.prot, payload)
        }

        class Dropped(
            override val originalLength: Int,
        ) : Output

        class GroupStart(
            val packet: Packet,
        ) : Output {
            override val originalLength: Int get() = packet.originalLength
        }

        fun packets(): List<ByteBuf> = if (this is Kept) listOf(encode()) else emptyList()
    }

    /** A packet group held back until its packets have arrived, so its length can be set to what is recorded. */
    private class PendingGroup(
        val start: Packet,
        var remaining: Int,
    ) {
        val packets = mutableListOf<ByteBuf>()

        fun flush(): List<ByteBuf> {
            if (packets.isEmpty()) return emptyList()
            val length = packets.sumOf(ByteBuf::readableBytes)
            val payload = Unpooled.buffer(2).toJagByteBuf()
            payload.p2(length)
            return listOf(encodePacket(start.opcode, start.prot, payload.buffer.toByteArray())) + packets
        }
    }

    private class Edit(
        val offset: Int,
        val bytes: ByteArray,
    )

    private sealed interface NpcEdit {
        fun apply(payload: ByteArray)

        class Bytes(
            val offset: Int,
            val bytes: ByteArray,
        ) : NpcEdit {
            override fun apply(payload: ByteArray) {
                bytes.copyInto(payload, offset)
            }
        }

        /** [count] bits from [bitOffset], most significant bit first, as bit buffers write them. */
        class Bits(
            val bitOffset: Int,
            val count: Int,
            val value: Int,
        ) : NpcEdit {
            override fun apply(payload: ByteArray) {
                for (i in 0..<count) {
                    val bit = (value ushr (count - 1 - i)) and 1
                    val position = bitOffset + i
                    val mask = 0x80 ushr (position and 7)
                    val byte = payload[position ushr 3].toInt()
                    payload[position ushr 3] = (if (bit == 1) byte or mask else byte and mask.inv()).toByte()
                }
            }
        }
    }

    internal companion object {
        private val logger = InlineLogger()
        private const val REDACTED = "[redacted]"
        private const val MAX_PADDING_SPACES = 64

        /** -1 as an unsigned 2-byte id: no animation. */
        private const val NO_ID = 0xFFFF

        /** The settings that filter packets; the account hash setting only changes the header. */
        private val PACKET_SETTINGS =
            Setting.entries.filter {
                it.category == SettingCategory.RECORDING_PRIVACY && it != Setting.PRIVACY_ACCOUNT_IDENTITY
            }

        private val PLAYER_INFO_SETTINGS =
            listOf(
                Setting.PRIVACY_DISPLAY_NAMES,
                Setting.PRIVACY_CHAT,
                Setting.PRIVACY_OTHER_PLAYERS,
                Setting.PRIVACY_STATS,
            )

        private val SERVER_SOCIAL_PREFIXES =
            listOf(
                "UPDATE_FRIENDCHAT_CHANNEL",
                "MESSAGE_FRIENDCHANNEL",
                "MESSAGE_CLANCHANNEL",
                "CLANCHANNEL_",
                "CLANSETTINGS_",
                "VARCLAN",
                "GROUP_",
            )
        private val SERVER_SOCIAL = setOf("FRIENDLIST_LOADED", "UPDATE_FRIENDLIST", "UPDATE_IGNORELIST")
        private val CLIENT_SOCIAL_PREFIXES =
            listOf("FRIENDCHAT_", "CLANCHANNEL_", "CLANSETTINGS_", "AFFINEDCLANSETTINGS_", "CLAN_")
        private val CLIENT_SOCIAL = setOf("FRIENDLIST_ADD", "FRIENDLIST_DEL", "IGNORELIST_ADD", "IGNORELIST_DEL")

        private val SERVER_CHAT = setOf("MESSAGE_PRIVATE", "MESSAGE_PRIVATE_ECHO")
        private val SERVER_STATS = setOf("UPDATE_STAT", "UPDATE_STAT_V2", "HISCORE_REPLY")
        private val CLIENT_CHAT = setOf("MESSAGE_PUBLIC", "MESSAGE_PRIVATE", "BUG_REPORT", "CLIENT_CHEAT")
        private val CLIENT_NAMES = setOf("SEND_SNAPSHOT", "HISCORE_REQUEST")
        private val CLIENT_TYPED_TEXT = setOf("RESUME_P_NAMEDIALOG", "RESUME_P_STRINGDIALOG")
        private val CLIENT_BEHAVIOUR =
            setOf(
                "WINDOW_STATUS",
                "CONNECTION_TELEMETRY",
                "SEND_PING_REPLY",
                "DETECT_MODIFIED_CLIENT",
                "REFLECTION_CHECK_REPLY",
                "IDLE",
                "RSEVEN_STATUS",
                "MEMBERSHIP_PROMOTION_ELIGIBILITY",
            )

        // Bank, bank holding, seed vault and group storage.
        private val BANK_INVENTORIES = setOf(95, 572, 626, 659)
        private const val COLLECTION_LOG_INVENTORY = 620

        // RuneLite's ChatMessageType ids.
        private val CHAT_MESSAGE_TYPES = setOf(1, 2, 3, 6, 7, 9, 41, 44, 90, 91)
        private val SOCIAL_MESSAGE_TYPES = setOf(5, 11, 30, 31, 43, 46, 104, 109, 110, 111, 112)
        private const val BROADCAST_MESSAGE_TYPE = 14

        private val REDACTED_MESSAGES =
            listOf(
                Setting.PRIVACY_STATS to
                    Regex(
                        "you've just advanced your|you are now level|total level|combat level|" +
                            "\\bexperience\\b|\\bxp\\b",
                        RegexOption.IGNORE_CASE,
                    ),
                Setting.PRIVACY_BOSS_PROGRESS to
                    Regex(
                        "kill ?count|\\bcount is\\b|fight duration|challenge duration|personal best|" +
                            "combat (?:achievement|task)|\\bduration\\b.*\\d:\\d\\d|\\btime\\b.*\\d:\\d\\d|" +
                            // Slayer: points, the task streak and the task being assigned or counted down.
                            "slayer (?:reward )?points?|tasks? in a row|assigned to kill|more to go|" +
                            // A combat achievement failed: it shows which tasks are not done yet.
                            "@ach_comp@",
                        RegexOption.IGNORE_CASE,
                    ),
                Setting.PRIVACY_PETS to
                    Regex(
                        "funny feeling|sneaking into your backpack",
                        RegexOption.IGNORE_CASE,
                    ),
                Setting.PRIVACY_PETS_COLLECTION to
                    Regex(
                        "collection log",
                        RegexOption.IGNORE_CASE,
                    ),
                Setting.PRIVACY_QUESTS to
                    Regex(
                        "quest complete|quest points?|achievement diary|diary tasks?|you have completed",
                        RegexOption.IGNORE_CASE,
                    ),
            )

        private val ICON_PREFIX = Regex("^((?:<img=\\d+>)*)(.*)$", RegexOption.DOT_MATCHES_ALL)

        private fun isServerSocial(name: String): Boolean =
            name in SERVER_SOCIAL || SERVER_SOCIAL_PREFIXES.any(name::startsWith)

        private fun isClientSocial(name: String): Boolean =
            name in CLIENT_SOCIAL || CLIENT_SOCIAL_PREFIXES.any(name::startsWith)

        internal fun encode(
            block: ByteArray,
            encoding: PrivacyDataEncoding,
        ): ByteArray {
            val output = Unpooled.buffer(block.size).toJagByteBuf()
            when (encoding) {
                PrivacyDataEncoding.PLAIN -> output.pdata(block)
                PrivacyDataEncoding.ALT1 -> output.pdataAlt1(block)
                PrivacyDataEncoding.ALT2 -> output.pdataAlt2(block)
                PrivacyDataEncoding.ALT3 -> output.pdataAlt3(block)
            }
            return output.buffer.toByteArray()
        }

        private fun encodePacket(
            opcode: ByteArray,
            prot: Prot,
            payload: ByteArray,
        ): ByteBuf {
            val output = Unpooled.buffer(opcode.size + 2 + payload.size)
            output.writeBytes(opcode)
            when (prot.size) {
                Prot.VAR_BYTE -> output.writeByte(payload.size)
                Prot.VAR_SHORT -> output.writeShort(payload.size)
                else -> check(payload.size == prot.size) { "Fixed-size packet changed size." }
            }
            output.writeBytes(payload)
            return output
        }

        private fun ByteBuf.toByteArray(): ByteArray {
            val bytes = ByteArray(readableBytes())
            getBytes(readerIndex(), bytes)
            return bytes
        }
    }
}
