package fi.opendefence.atak.matrix.core

/**
 * How tall the chat pane stands upright, in steps of 1/50 of the room ATAK splits between the map and its panes
 * (docs/ux.md, UX-2): what its screen needs, rounded up, at least [FLOOR] and at most [CAP]. Whole steps keep a fitted
 * pane from cutting its content by a pixel, and keep ATAK's panes few: one per step.
 */
object PaneFit {
    /** The steps in the whole room. */
    const val STEPS = 50

    /** The least the pane takes: half the room, so a short list or an empty room is not a strip. */
    const val FLOOR = 25

    /** The most the pane takes: 72% of the room, which a message's action card needs on a phone. */
    const val CAP = 36

    /** The steps for a screen [need] px tall in a room [room] px tall; [CAP] where either is unknown (0 or less). */
    fun steps(
        need: Int,
        room: Int,
    ): Int {
        if (need <= 0 || room <= 0) return CAP
        val up = (need.toLong() * STEPS + room - 1) / room
        return up.coerceIn(FLOOR.toLong(), CAP.toLong()).toInt()
    }

    /** The share of the room [steps] make, for ATAK's PREFERRED_HEIGHT_RATIO. */
    fun share(steps: Int): Double = steps.toDouble() / STEPS
}
