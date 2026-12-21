package md.alasdair.cute.onlinegame

/**
 * The points target a Player chooses before Play (online-game#C59): exactly 15, 7, 3 or 1, in
 * that order, with 15 selected for every fresh choice. Never saved: a match's confirmed target
 * comes from the service in [OnlineMatch.target].
 */
enum class OnlineTarget(val points: Int) {
    Fifteen(15),
    Seven(7),
    Three(3),
    One(1);

    companion object {
        /** The choice every fresh selection starts at. */
        val default: OnlineTarget = Fifteen

        /** The choice for a confirmed [points] target, or null when unsupported. */
        fun of(points: Int): OnlineTarget? = entries.firstOrNull { it.points == points }
    }
}
