package model

import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import java.util.ArrayDeque

/**
 * Immutable Quoridor board with full legal pawn movement:
 * - orthogonal movement
 * - jump over adjacent opponent when possible
 * - diagonal sidestep when opponent is adjacent but blocked behind
 */
data class Board(
    val positions: PersistentMap<Player, Position> = persistentMapOf(
        Player.PLAYER1 to Position(4, 8),
        Player.PLAYER2 to Position(4, 0),
    ),
    val fences: PersistentSet<Triple<Char, Int, Int>> = persistentSetOf(),
    val blockedEdges: PersistentSet<Edge> = persistentSetOf(),
    val fencesLeft: PersistentMap<Player, Int> = persistentMapOf(
        Player.PLAYER1 to MAX_FENCES,
        Player.PLAYER2 to MAX_FENCES,
    ),
    val currentPlayer: Player = Player.PLAYER1,
) {
    companion object {
        const val SIZE = 9
        const val MAX_FENCES = 10
        private val ORTHOGONAL_DELTAS = listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0)
    }

    fun switchTurn(): Board = copy(currentPlayer = currentPlayer.opponent())

    fun inBounds(p: Position): Boolean = p.x in 0 until SIZE && p.y in 0 until SIZE

    fun winner(): Player? = when {
        positions.getValue(Player.PLAYER1).y == 0 -> Player.PLAYER1
        positions.getValue(Player.PLAYER2).y == SIZE - 1 -> Player.PLAYER2
        else -> null
    }

    fun applyMove(move: Move): Board {
        return when (move) {
            is Move.PawnMove -> {
                val currentPos = positions.getValue(currentPlayer)
                if (move.from != currentPos) this
                else if (move.to !in legalPawnMoves()) this
                else copy(positions = positions.put(currentPlayer, move.to))
            }

            is Move.FenceMove -> {
                if (fencesLeft.getValue(currentPlayer) <= 0) this
                else if (!canPlaceFence(move.orientation, move.row, move.col)) this
                else {
                    val newFence = Triple(move.orientation, move.row, move.col)
                    val newBlockedEdges = fenceSegments(move.orientation, move.row, move.col).fold(blockedEdges) { acc, edge -> acc.add(edge) }
                    copy(
                        fences = fences.add(newFence),
                        blockedEdges = newBlockedEdges,
                        fencesLeft = fencesLeft.put(currentPlayer, fencesLeft.getValue(currentPlayer) - 1),
                    )
                }
            }
        }
    }

    fun legalPawnMoves(): List<Position> {
        val own = positions.getValue(currentPlayer)
        val opponent = positions.getValue(currentPlayer.opponent())
        val moves = LinkedHashSet<Position>()

        for ((dx, dy) in ORTHOGONAL_DELTAS) {
            val adjacent = own.offset(dx, dy)
            if (!inBounds(adjacent) || isBlocked(own, adjacent)) continue

            if (adjacent != opponent) {
                moves += adjacent
                continue
            }

            val jump = adjacent.offset(dx, dy)
            if (inBounds(jump) && !isBlocked(adjacent, jump)) {
                moves += jump
                continue
            }

            val sideSteps = if (dx == 0) {
                listOf(-1 to 0, 1 to 0)
            } else {
                listOf(0 to -1, 0 to 1)
            }

            for ((sdx, sdy) in sideSteps) {
                val side = adjacent.offset(sdx, sdy)
                if (inBounds(side) && !isBlocked(adjacent, side)) {
                    moves += side
                }
            }
        }

        return moves.toList()
    }

    fun legalFenceMoves(): List<Move.FenceMove> {
        if (fencesLeft.getValue(currentPlayer) <= 0) return emptyList()

        val moves = ArrayList<Move.FenceMove>((SIZE - 1) * (SIZE - 1) * 2)
        for (row in 0 until SIZE - 1) {
            for (col in 0 until SIZE - 1) {
                if (canPlaceFence('H', row, col)) {
                    moves += Move.FenceMove('H', row, col)
                }
                if (canPlaceFence('V', row, col)) {
                    moves += Move.FenceMove('V', row, col)
                }
            }
        }
        return moves
    }

    fun isBlocked(a: Position, b: Position): Boolean =
        !inBounds(a) || !inBounds(b) || blockedEdges.contains(Edge(a, b))

    private fun canPlaceFence(orientation: Char, row: Int, col: Int): Boolean {
        if (orientation != 'H' && orientation != 'V') return false
        if (row !in 0 until SIZE - 1 || col !in 0 until SIZE - 1) return false

        val key = Triple(orientation, row, col)
        if (fences.contains(key)) return false

        val segments = fenceSegments(orientation, row, col)
        if (segments.any { it in blockedEdges }) return false

        val trialBlocked = segments.fold(blockedEdges) { acc, edge -> acc.add(edge) }
        return hasPath(Player.PLAYER1, trialBlocked) && hasPath(Player.PLAYER2, trialBlocked)
    }

    private fun fenceSegments(orientation: Char, row: Int, col: Int): List<Edge> =
        if (orientation == 'H') {
            listOf(
                Edge(Position(col, row), Position(col, row + 1)),
                Edge(Position(col + 1, row), Position(col + 1, row + 1)),
            )
        } else {
            listOf(
                Edge(Position(col, row), Position(col + 1, row)),
                Edge(Position(col, row + 1), Position(col + 1, row + 1)),
            )
        }

    private fun hasPath(player: Player, blocked: PersistentSet<Edge>): Boolean {
        val start = positions.getValue(player)
        val targetY = if (player == Player.PLAYER1) 0 else SIZE - 1
        val queue = ArrayDeque<Position>()
        val visited = HashSet<Position>()
        queue += start
        visited += start

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current.y == targetY) return true

            for ((dx, dy) in ORTHOGONAL_DELTAS) {
                val next = current.offset(dx, dy)
                if (!inBounds(next)) continue
                if (Edge(current, next) in blocked) continue
                if (visited.add(next)) {
                    queue += next
                }
            }
        }
        return false
    }

    override fun toString(): String {
        val sb = StringBuilder()
        sb.append(currentPlayer).append('|')
        sb.append(positions.getValue(Player.PLAYER1)).append('|')
        sb.append(positions.getValue(Player.PLAYER2)).append('|')
        sb.append(fencesLeft.getValue(Player.PLAYER1)).append('|')
        sb.append(fencesLeft.getValue(Player.PLAYER2)).append('|')
        fences.sortedWith(compareBy({ it.first }, { it.second }, { it.third })).forEach {
            sb.append(it.first).append(':').append(it.second).append(',').append(it.third).append(';')
        }
        return sb.toString()
    }
}

data class Edge(val p1: Position, val p2: Position) {
    override fun equals(other: Any?): Boolean =
        other is Edge && ((p1 == other.p1 && p2 == other.p2) || (p1 == other.p2 && p2 == other.p1))

    override fun hashCode(): Int = p1.hashCode() xor p2.hashCode()
}

enum class Player {
    PLAYER1,
    PLAYER2;

    fun opponent(): Player = if (this == PLAYER1) PLAYER2 else PLAYER1
}
