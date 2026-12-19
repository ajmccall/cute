package md.alasdair.cute.localgame.data

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.automaticResult
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.chess.toFen

/**
 * Keeps the current game in one small text file. A save writes a sibling file, flushes it to
 * the disk and renames it over the old one, so the file always holds either the previous game
 * or the new one, never part of either.
 */
class FileGameRepository @Inject constructor(
    @GameFile private val file: File,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : GameRepository {

    private val settingsFile get() = File(file.parentFile, "automatic-doubles.txt")

    @Volatile private var take: GameRecord? = null

    override fun rememberTake(record: GameRecord?) {
        take = record
    }

    override fun rememberedTake(): GameRecord? = take

    override suspend fun loadAutomaticDoubles(): Boolean = withContext(ioDispatcher) {
        if (Files.notExists(settingsFile.toPath())) {
            false
        } else {
            when (settingsFile.readText()) {
                "true" -> true
                "false" -> false
                else -> error("Invalid automatic doubles setting")
            }
        }
    }

    override suspend fun saveAutomaticDoubles(enabled: Boolean) = withContext(ioDispatcher) {
        val temporary = File(file.parentFile, "automatic-doubles.txt.saving")
        FileOutputStream(temporary).use { stream ->
            stream.write(enabled.toString().toByteArray())
            stream.fd.sync()
        }
        Files.move(
            temporary.toPath(),
            settingsFile.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
        Unit
    }

    override suspend fun load(): GameRecord? = withContext(ioDispatcher) {
        // Only a file known to be absent means no game: one that can't be checked is a failure.
        if (Files.notExists(file.toPath())) null else decode(file.readText())
    }

    override suspend fun save(record: GameRecord) = withContext(ioDispatcher) {
        val temporary = File(file.parentFile, "${file.name}.saving")
        FileOutputStream(temporary).use { stream ->
            stream.write(encode(record).toByteArray())
            stream.fd.sync()
        }
        Files.move(
            temporary.toPath(),
            file.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
        Unit
    }

    companion object {
        const val FILE_NAME = "current-game.txt"

        /** Saves from before the doubling cube: position and result only. Read, never written. */
        private const val HEADER_V1 = "cute-game 1"

        /** Saves from before matches: the game and its cube. Read, never written. */
        private const val HEADER_V2 = "cute-game 2"

        /** Saves from before captures: the game, its cube and the match. Read, never written. */
        private const val HEADER_V3 = "cute-game 3"
        private const val HEADER_V4 = "cute-game 4"
        private const val HEADER_V5 = "cute-game 5"
        private const val PLAYING = "playing"
        private const val NO_STAKE = "none"
        private const val EITHER = "Either"
        private const val PENDING = "pending"
        private const val ANSWERED = "answered"
        private const val NO_CAPTURES = "none"

        /** The letter each kind of captured piece is saved as, as in FEN. Kings aren't taken. */
        private val CAPTURE_LETTERS = mapOf(
            PieceType.Pawn to 'p',
            PieceType.Knight to 'n',
            PieceType.Bishop to 'b',
            PieceType.Rook to 'r',
            PieceType.Queen to 'q'
        )

        /** A side has 15 pieces besides its king, on the board or captured. */
        private const val PIECES_BESIDES_KING = 15

        /**
         * Version 4: the header, then one line each for the position as FEN, the result or
         * `playing`, the stake or `none`, the next doubler or `Either`, whether a double is
         * `pending` or `answered`, White's and Black's match totals in half points, and the
         * pieces White and Black have captured, in the order taken, as letters such as `pnp`, or
         * `none`. The game and the match score are one record, so a game's result and its award,
         * and a move and what it captured, are saved together.
         */
        fun encode(record: GameRecord): String {
            val result = record.result?.let { "${it.winner?.name ?: "Draw"} ${it.reason.name}" }
            return listOf(
                HEADER_V5,
                record.position.toFen(),
                result ?: PLAYING,
                record.cube.stake?.toString() ?: NO_STAKE,
                record.cube.nextDoubler?.name ?: EITHER,
                if (record.cube.pending) PENDING else ANSWERED,
                record.matchScore.whiteHalves.toString(),
                record.matchScore.blackHalves.toString(),
                encodeCaptures(record.captures.white),
                encodeCaptures(record.captures.black),
                record.openingAvailable.toString(),
                record.endgameAvailable.toString(),
                when (record.automaticPending?.firstAnswer) {
                    true -> "continue"
                    false -> "stop"
                    null -> if (record.automaticPending == null) "none" else "first"
                },
                ""
            ).joinToString("\n")
        }

        private fun encodeCaptures(pieces: List<PieceType>): String = if (pieces.isEmpty()) {
            NO_CAPTURES
        } else {
            pieces.joinToString("") { CAPTURE_LETTERS.getValue(it).toString() }
        }

        /** Throws [IllegalArgumentException] for text that isn't a whole saved game. */
        fun decode(text: String): GameRecord {
            val lines = text.split('\n')
            require(lines.isNotEmpty() && lines.last().isEmpty()) { "Not a saved game" }
            return when (lines[0]) {
                HEADER_V1 -> decodeV1(lines)
                HEADER_V2 -> decodeV2(lines)
                HEADER_V3 -> decodeV3(lines)
                HEADER_V4 -> decodeV4(lines)
                HEADER_V5 -> decodeV5(lines)
                else -> throw IllegalArgumentException("Not a saved game")
            }
        }

        /**
         * A save from before the cube, opened as the first game of a match at 0 to 0. A game
         * still in play takes up the cube at one point, with either side free to offer; a
         * finished one keeps its result and has no stake, so no award.
         */
        private fun decodeV1(lines: List<String>): GameRecord {
            require(lines.size == 4) { "Not a saved game" }
            val (position, result) = decodeGame(lines[1], lines[2])
            require(result?.reason != EndReason.DoubleDeclined) { "No double before the cube" }
            return GameRecord(
                position,
                result,
                cube = DoublingCube(stake = if (result == null) 1 else null)
            )
        }

        /**
         * A save from before matches, opened as the first game of a match: an ongoing game at
         * 0 to 0, and a finished one with its award as the match score.
         */
        private fun decodeV2(lines: List<String>): GameRecord {
            require(lines.size == 7) { "Not a saved game" }
            val game = decodeCube(lines)
            return game.copy(matchScore = game.award)
        }

        /** A save of a match from before captures, opened with no captures for either side. */
        private fun decodeV3(lines: List<String>): GameRecord {
            require(lines.size == 9) { "Not a saved game" }
            return decodeMatch(lines)
        }

        /**
         * A save of a match with each side's captures. A side can't have lost more pieces than
         * it has besides its king, counting those still on the board.
         */
        private fun decodeV4(lines: List<String>): GameRecord {
            require(lines.size == 11) { "Not a saved game" }
            val game = decodeMatch(lines)
            val captures = Captures(decodeCaptures(lines[8]), decodeCaptures(lines[9]))
            for (side in Side.entries) {
                val onBoard = game.position.board.values
                    .count { it.side == side && it.type != PieceType.King }
                require(onBoard + captures.of(side.opponent).size <= PIECES_BESIDES_KING) {
                    "Too many of $side's pieces captured"
                }
            }
            return game.copy(captures = captures)
        }

        private fun decodeV5(lines: List<String>): GameRecord {
            require(lines.size == 14) { "Not a saved game" }
            val game = decodeV4(lines.take(10) + "")
            val opening = lines[10].toBooleanStrict()
            val endgame = lines[11].toBooleanStrict()
            val pending = when (lines[12]) {
                "none" -> null
                "first" -> AutomaticDecision()
                "continue" -> AutomaticDecision(true)
                "stop" -> AutomaticDecision(false)
                else -> error("Bad automatic decision")
            }
            require(
                pending == null ||
                    (
                        game.result == null &&
                            !game.cube.pending &&
                            game.cube.stake != null &&
                            game.cube.stake < DoublingCube.MAX_STAKE
                        )
            )
            return game.copy(
                openingAvailable = opening,
                endgameAvailable = endgame,
                automaticPending = pending
            )
        }

        private fun decodeCaptures(text: String): List<PieceType> {
            if (text == NO_CAPTURES) return emptyList()
            require(text.isNotEmpty()) { "Bad captures: $text" }
            return text.map { letter ->
                requireNotNull(CAPTURE_LETTERS.entries.firstOrNull { it.value == letter }?.key) {
                    "Bad captures: $text"
                }
            }
        }

        /**
         * The game, its cube and the match, lines 1 to 7. Each total is whole or half points
         * from 0. The match is under way before this game's award, so a game in play has both
         * totals below the target, and a finished one has each total, less its award, below
         * the target.
         */
        private fun decodeMatch(lines: List<String>): GameRecord {
            val game = decodeCube(lines)
            val matchScore = MatchScore(decodeHalves(lines[6]), decodeHalves(lines[7]))
            val award = game.award
            require(
                matchScore.whiteHalves >= award.whiteHalves &&
                    matchScore.blackHalves >= award.blackHalves &&
                    !MatchScore(
                        matchScore.whiteHalves - award.whiteHalves,
                        matchScore.blackHalves - award.blackHalves
                    ).reachedTarget
            ) { "Bad match score: ${lines[6]} to ${lines[7]}" }
            return game.copy(matchScore = matchScore)
        }

        /** A total in half points, written plainly: digits only, without leading zeros. */
        private fun decodeHalves(text: String): Int =
            requireNotNull(text.toIntOrNull()?.takeIf { it >= 0 && it.toString() == text }) {
                "Bad total: $text"
            }

        /**
         * The game and its cube, lines 1 to 5. The stake is one of 1 to 64 points, doubling
         * each time, or none only for a finished game from before the cube; a side holds the
         * right to offer exactly when a double has been taken; and a double can only be
         * pending in play, offered by a side to move that may offer it.
         */
        private fun decodeCube(lines: List<String>): GameRecord {
            val (position, result) = decodeGame(lines[1], lines[2])
            val stake = if (lines[3] == NO_STAKE && result != null) {
                null
            } else {
                requireNotNull(lines[3].toIntOrNull()?.takeIf(DoublingCube::validStake)) {
                    "Bad stake: ${lines[3]}"
                }
            }
            require(stake != null || result?.reason != EndReason.DoubleDeclined) {
                "A declined double must have a stake"
            }
            val nextDoubler = if (lines[4] == EITHER) null else Side.valueOf(lines[4])
            require(
                if (lines[0] == HEADER_V5) {
                    stake != 1 || nextDoubler == null
                } else {
                    (stake ?: 1) > 1 == (nextDoubler != null)
                }
            ) {
                "Bad right to offer: ${lines[4]}"
            }
            val pending = when (lines[5]) {
                PENDING -> true
                ANSWERED -> false
                else -> throw IllegalArgumentException("Bad offer: ${lines[5]}")
            }
            val record = GameRecord(position, result, DoublingCube(stake, nextDoubler, pending))
            require(
                !pending || record.copy(cube = record.cube.copy(pending = false)).canOfferDouble
            ) {
                "A pending double the side to move couldn't offer"
            }
            return record
        }

        private fun decodeGame(fen: String, resultText: String): Pair<Position, GameResult?> {
            val position = positionFromFen(fen)
            val result = if (resultText == PLAYING) null else decodeResult(resultText)
            require(result != null || position.automaticResult() == null) {
                "A game in play can't already have ended"
            }
            return position to result
        }

        private fun decodeResult(text: String): GameResult {
            val parts = text.split(' ')
            require(parts.size == 2) { "Bad result: $text" }
            val winner = if (parts[0] == "Draw") null else Side.valueOf(parts[0])
            val reason = EndReason.valueOf(parts[1])
            require(reason.decisive == (winner != null)) { "Bad result: $text" }
            return GameResult(winner, reason)
        }
    }
}
