package net.rsprox.proxy.recording.privacy

import net.rsprox.cache.api.Cache
import net.rsprox.cache.api.type.NpcType
import net.rsprox.cache.api.type.VarBitType
import net.rsprox.cache.api.type.util.VarSupplier

/**
 * The NPC types that are pets: those with a "Pick-up" option. That covers every follower pet and its copy
 * in the house menagerie (which is not a follower), along with the menagerie's fishbowls and holiday pets.
 * It also takes in a few quest followers (Gertrude's cat, the stray puppies), which is harmless.
 */
internal class PetTypes(
    private val ids: Set<Int>,
) {
    fun isPet(id: Int): Boolean = id in ids

    internal companion object {
        /** An NPC type with no model, name or options, drawn in a pet's place (`desert_treasure_invisible_npc`). */
        const val PLACEHOLDER: Int = 716

        val NONE: PetTypes = PetTypes(emptySet())

        private const val PICK_UP: String = "Pick-up"
        private const val OP_COUNT: Int = 5

        fun of(cache: Cache): PetTypes {
            val types = cache.listNpcTypes()
            val pets = types.filter(::canPickUp).mapTo(HashSet()) { it.id }
            // A type that shows as a pet through its multinpc varbit is one too.
            val shown = types.filter { type -> type.multinpc.any { it in pets } }.map { it.id }
            return PetTypes(pets + shown)
        }

        private fun canPickUp(type: NpcType): Boolean =
            (0..<OP_COUNT).any { op ->
                val label =
                    try {
                        type.ops.getOpLabel(op, NoVars)
                    } catch (_: Exception) {
                        null
                    }
                PICK_UP.equals(label, ignoreCase = true)
            }

        /** Every varp at 0: the labels as the cache defines them, before any multiop override. */
        private object NoVars : VarSupplier {
            private val varps = IntArray(65536)

            override fun getVarps(): IntArray = varps

            override fun getVarBitType(id: Int): VarBitType? = null
        }
    }
}
