# CUTE

Chess Up to 11 pairs chess with a doubling cube. Cute is its codename: players see Chess Up to 11, and "Up to 11" under the app icon.

## Language

**Game**:
One contest between White and Black on a single chessboard.
_Avoid_: Round

**Match**:
A contest between two players whose points accumulate across **Games** until one or both reach the **Target**, or a player concedes the contest.
_Avoid_: Game (when referring to the whole match)

**Target**:
The points total that ends a **Match** once a player reaches it or goes past it. Both players play to the same target throughout the match.
_Avoid_: Goal, match length

**Match score**:
The two players' point totals in the current **Match**, each the sum of awards earned by that player across its **Games**, regardless of colour.
_Avoid_: Score (alone), tally

**Automatic double**:
A decision triggered by a position milestone in a **Game**, asking both players privately whether to continue at twice the current stake. Both continuing raises the stake; one continuing wins the old stake; neither continuing draws at the old stake.

**Pass-and-play**:
Two people taking turns on the same device in the same game.

**Online match**:
A **Match** in which two **Players** play from separate devices.

**Online game**:
A **Game** in an **Online match**.

**Draw offer**:
One player's proposal, made on their turn, to end an **Online game** in an **Agreed draw**. Play goes on while it is open. It stays open when the player who made it moves, and is declined when the opponent says so, moves or doubles.

**Agreed draw**:
A **Game** result both players agree to, in which each earns half the current stake.

**Player**:
A person known to the online game service by signing in with Google, shown to an opponent by a chosen name. A Player has at most one current **Online match**.
_Avoid_: Account, user, installation

**Seat**:
A **Player**’s right to play as White or Black in one **Online game**. Leaving the board does not give up the Seat.

**Open match**:
An **Online match** that has not ended. This includes a **Waiting match** and a match between **Games**. Only a **Waiting match** is open to join.
_Avoid_: Open game

**Waiting match**:
An unmatched **Online match** open for a second **Player** to join.

**Pending join**:
A **Player**’s saved join request whose outcome the online game service has not yet confirmed. At most one per **Player**; it remains pending until confirmed.

**Clock**:
One **Player**'s remaining time in one **Online game**, at every **Target**: 10 minutes at the start of every **Game**, with nothing added per move and nothing carried between **Games**. No **Clock** runs until both **Players** have made their first move in the **Game**. After that it runs only while it is that **Player**'s move. It stops while a double or an **Automatic double** waits for an answer, but not for a **Draw offer**, and keeps running when that **Player** is away. A **Player** whose **Clock** reaches zero loses the **Game** at the current stake.
_Avoid_: Timer, time bank, match clock

**Move history**:
The confirmed moves of one **Online game**, in the order they were played.
_Avoid_: Move list, notation, log

**Latest position**:
The position after the last confirmed move of an **Online game**, and the only one a **Player** can act on.
_Avoid_: Live position (live describes a cube that can be used), current position

**Looking back**:
A **Player** viewing an earlier position from the **Move history** on their own phone, while the **Game** itself goes on.
_Avoid_: Review, replay, undo

**Captures**:
The opponent's pieces one colour has taken in the current game, each as the piece that stood on the captured square.
_Avoid_: Graveyard, taken pieces

**Material**:
The total value of one colour's pieces on the board: pawn 1, knight 3, bishop 3, rook 5, queen 9, kings not counted. The colour with more is ahead by the difference.
_Avoid_: Score, points (both belong to the match)
