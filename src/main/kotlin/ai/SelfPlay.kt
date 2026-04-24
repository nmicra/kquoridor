package ai

import kotlinx.coroutines.runBlocking
import model.Board
import model.Move
import model.Player
import model.Position
import java.util.ArrayDeque
import java.util.HashMap
import kotlin.math.pow
import kotlin.math.tanh
import kotlin.random.Random

data class GameData(
    val states: List<Board>,
    val policies: List<FloatArray>,
    val values: List<Float>,
)

class SelfPlay(private val mcts: MonteCarloTreeSearch) {

    fun playOne(
        iteration: Int,
        totalIterations: Int,
        repetitionThreshold: Int = 3,
        maxMoves: Int = 180,
        onNewState: (Board) -> Unit = {},
    ): GameData {
        val states = mutableListOf<Board>()
        val policies = mutableListOf<FloatArray>()
        val values = mutableListOf<Float>()
        val positionHistory = HashMap<String, Int>()
        var board = Board()
        var movesCount = 0

        while (board.winner() == null && movesCount < maxMoves) {
            movesCount++
            val key = board.toString()
            positionHistory[key] = positionHistory.getOrDefault(key, 0) + 1

            val temperature = when {
                iteration < totalIterations / 4 -> 1.0
                iteration < totalIterations / 2 -> 0.5
                else -> 0.15
            }

            val policy = if (positionHistory.getValue(key) >= repetitionThreshold) {
                oneHotRandomLegalPolicy(board)
            } else {
                val basePolicy = runBlocking { mcts.search(board).policy }
                val noisyPolicy = applyDirichletNoise(basePolicy)
                applyTemperature(noisyPolicy, temperature)
            }

            val selectedAction = selectMoveByPolicy(board, policy)
            val move = PolicyCodec.actionIndexToMove(board, selectedAction)

            val updated = board.applyMove(move)
            require(updated != board) {
                "Illegal selected move: move=$move action=$selectedAction board=$board"
            }

            states += board
            policies += policy
            board = updated.switchTurn()
            onNewState(board)
        }

        val outcome = when (board.winner()) {
            Player.PLAYER1 -> 1f
            Player.PLAYER2 -> -1f
            null -> truncatedOutcome(board)
        }

        repeat(states.size) { idx ->
            values += if (idx % 2 == 0) outcome else -outcome
        }

        println(">>>> SELFPLAY: states=${states.size}, policies=${policies.size}, values=${values.size}, winner=${board.winner()}, finalOutcome=$outcome")
        return GameData(states, policies, values)
    }

    private fun oneHotRandomLegalPolicy(board: Board): FloatArray {
        val pawnMoves = board.legalPawnMoves().map {
            Move.PawnMove(board.positions.getValue(board.currentPlayer), it)
        }
        val fenceMoves = board.legalFenceMoves()

        val selectedMove = when {
            pawnMoves.isNotEmpty() && fenceMoves.isNotEmpty() -> {
                // Favor pawn exploration early to avoid fence spam
                if (Random.nextDouble() < 0.70) {
                    pawnMoves.random()
                } else {
                    fenceMoves.random()
                }
            }
            pawnMoves.isNotEmpty() -> pawnMoves.random()
            fenceMoves.isNotEmpty() -> fenceMoves.random()
            else -> error("No legal moves available")
        }

        return FloatArray(QuoridorNetwork.NUM_ACTIONS.toInt()).also {
            it[PolicyCodec.moveToActionIndex(selectedMove)] = 1f
        }
    }

    private fun applyDirichletNoise(
        policy: FloatArray,
        alpha: Double = 0.30,
        epsilon: Double = 0.20,
    ): FloatArray {
        val legalIndices = policy.indices.filter { policy[it] > 0f }
        if (legalIndices.isEmpty()) return policy.copyOf()

        val gammaSamples = DoubleArray(legalIndices.size) { sampleGamma(alpha) }
        val gammaSum = gammaSamples.sum().takeIf { it > 0.0 } ?: 1.0
        val result = policy.copyOf()

        legalIndices.forEachIndexed { pos, actionIndex ->
            val dirichletValue = gammaSamples[pos] / gammaSum
            result[actionIndex] =
                ((1 - epsilon) * policy[actionIndex] + epsilon * dirichletValue).toFloat()
        }

        normalizeInPlace(result)
        return result
    }

    private fun sampleGamma(alpha: Double): Double {
        val k = alpha.coerceAtLeast(1e-6)
        if (k < 1.0) {
            return sampleGamma(k + 1.0) * Random.nextDouble().pow(1.0 / k)
        }

        while (true) {
            val u1 = Random.nextDouble()
            val u2 = Random.nextDouble()
            val z = kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) *
                    kotlin.math.cos(2.0 * Math.PI * u2)

            val d = k - 1.0 / 3.0
            val c = 1.0 / kotlin.math.sqrt(9.0 * d)
            val v = 1 + c * z
            if (v <= 0) continue

            val v3 = v * v * v
            val u = Random.nextDouble()

            if (u < 1 - 0.0331 * z * z * z * z) return d * v3
            if (kotlin.math.ln(u) < 0.5 * z * z + d * (1 - v3 + kotlin.math.ln(v3))) {
                return d * v3
            }
        }
    }

    private fun applyTemperature(policy: FloatArray, temperature: Double): FloatArray {
        if (temperature <= 0.0) return policy.copyOf()

        val adjusted = FloatArray(policy.size)
        var sum = 0.0

        for (i in policy.indices) {
            adjusted[i] = if (policy[i] > 0f) {
                policy[i].pow((1.0 / temperature).toFloat())
            } else {
                0f
            }
            sum += adjusted[i]
        }

        if (sum <= 0.0) return policy.copyOf()

        for (i in adjusted.indices) {
            adjusted[i] = (adjusted[i] / sum).toFloat()
        }

        return adjusted
    }

    private fun selectMoveByPolicy(board: Board, policy: FloatArray): Int {
        val legalMoves = legalMoves(board)
        val legalIndices = legalMoves.map(PolicyCodec::moveToActionIndex)

        val weights = legalMoves.map { move ->
            val idx = PolicyCodec.moveToActionIndex(move)
            val base = policy[idx].coerceAtLeast(0f).toDouble()

            when (move) {
                is Move.PawnMove -> base * 1.20
                is Move.FenceMove -> base * 0.92
            }
        }

        val sum = weights.sum()
        if (sum <= 0.0) return legalIndices.random()

        val r = Random.nextDouble(sum)
        var cumulative = 0.0
        for (i in legalIndices.indices) {
            cumulative += weights[i]
            if (r <= cumulative) return legalIndices[i]
        }
        return legalIndices.last()
    }

    private fun legalMoves(board: Board): List<Move> =
        board.legalPawnMoves().map {
            Move.PawnMove(board.positions.getValue(board.currentPlayer), it)
        } + board.legalFenceMoves()

    private fun normalizeInPlace(policy: FloatArray) {
        val sum = policy.sum()
        if (sum > 0f) {
            for (i in policy.indices) {
                policy[i] /= sum
            }
        }
    }

    private fun truncatedOutcome(board: Board): Float {
        val myPath = shortestPathLength(board, board.currentPlayer)
        val oppPath = shortestPathLength(board, board.currentPlayer.opponent())
        val diff = (oppPath - myPath).toDouble()
        return tanh(diff / 6.0).toFloat()
    }

    private fun shortestPathLength(board: Board, player: Player): Int {
        val start = board.positions.getValue(player)
        val targetRow = if (player == Player.PLAYER1) 0 else Board.SIZE - 1
        val queue = ArrayDeque<Pair<Position, Int>>()
        val visited = HashSet<Position>()
        queue += start to 0
        visited += start
        val deltas = listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0)

        while (queue.isNotEmpty()) {
            val (current, distance) = queue.removeFirst()
            if (current.y == targetRow) return distance

            for ((dx, dy) in deltas) {
                val next = current.offset(dx, dy)
                if (!board.inBounds(next)) continue
                if (board.isBlocked(current, next)) continue
                if (visited.add(next)) {
                    queue += next to (distance + 1)
                }
            }
        }

        return 99
    }
}