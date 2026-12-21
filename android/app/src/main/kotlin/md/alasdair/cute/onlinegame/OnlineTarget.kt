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
        /** The choices in their displayed order. */
        val choices: List<OnlineTarget> = listOf(Fifteen, Seven, Three, One)

        /** The choice every fresh selection starts at. */
        val default: OnlineTarget = Fifteen

        /** The choice for a confirmed [points] target, or null when unsupported. */
        fun of(points: Int): OnlineTarget? = choices.firstOrNull { it.points == points }

        /** Whether [points] is one of the supported targets. */
        fun supports(points: Int): Boolean = of(points) != null
    }
}
