package ai

import model.Board
import model.Move
import model.Player
import model.Position
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

class QuoridorNetwork private constructor(
    private val modelName: String,
    private val modelPath: Path? = null,
) : AutoCloseable {

    data class Prediction(val policy: FloatArray, val value: Float)

    private data class Weights(
        var pathDiffWeight: Double = 1.20,
        var fenceDiffWeight: Double = 0.18,
        var forwardMoveWeight: Double = 1.25,
        var jumpMoveWeight: Double = 0.35,
        var sideStepMoveWeight: Double = 0.20,
        var fencePlacementWeight: Double = 0.22,
        var centerWeight: Double = 0.10,
        var progressWeight: Double = 1.10,
        var blockOpponentWeight: Double = 0.35,
    )

    private val weights = Weights()

    init {
        if (modelPath != null) {
            loadWeightsIfPresent(modelPath)
        }
    }

    fun predict(board: Board): Prediction = evaluate(board)

    fun train(dataset: TrainingDataset, epochs: Int) {
        if (dataset.size == 0) return

        val checksumBefore = checksum()
        println("MODEL: checksum before=$checksumBefore")

        repeat(epochs) { epochIndex ->
            var valueMse = 0.0
            var policyHitCount = 0
            var policyCount = 0

            for (sample in dataset.samples) {
                val prediction = evaluate(sample.board)

                val valueError = sample.value - prediction.value
                valueMse += valueError * valueError

                val myPath = shortestPathLength(sample.board, sample.board.currentPlayer)
                val oppPath = shortestPathLength(sample.board, sample.board.currentPlayer.opponent())
                val pathDiff = (oppPath - myPath).toDouble()

                val fenceDiff = (
                        sample.board.fencesLeft.getValue(sample.board.currentPlayer) -
                                sample.board.fencesLeft.getValue(sample.board.currentPlayer.opponent())
                        ).toDouble()

                weights.pathDiffWeight += 0.0012 * valueError * pathDiff
                weights.fenceDiffWeight += 0.0005 * valueError * fenceDiff

                val legalMoves = legalMoves(sample.board)
                if (legalMoves.isNotEmpty()) {
                    val predictedBest = legalMoves.maxByOrNull {
                        prediction.policy[PolicyCodec.moveToActionIndex(it)]
                    }!!
                    val targetBest = legalMoves.maxByOrNull {
                        sample.policy[PolicyCodec.moveToActionIndex(it)]
                    }!!

                    if (predictedBest == targetBest) {
                        policyHitCount++
                    } else {
                        adjustMoveBias(targetBest, +0.0035)
                        adjustMoveBias(predictedBest, -0.0025)
                    }
                    policyCount++
                }

                clipWeights()
            }

            val avgMse = valueMse / dataset.size.coerceAtLeast(1)
            val policyHitRate = policyHitCount.toDouble() / policyCount.coerceAtLeast(1)
            println("TRAIN: epoch=${epochIndex + 1} valueMse=$avgMse policyHitRate=$policyHitRate checksum=${checksum()}")
        }

        val checksumAfter = checksum()
        println("MODEL: checksum after=$checksumAfter")
    }

    fun save(path: String) {
        val folder = Paths.get(path)
        if (Files.notExists(folder)) {
            Files.createDirectories(folder)
        }

        val file = folder.resolve("$modelName.bin")
        DataOutputStream(BufferedOutputStream(Files.newOutputStream(file))).use { out ->
            out.writeUTF(modelName)
            out.writeDouble(weights.pathDiffWeight)
            out.writeDouble(weights.fenceDiffWeight)
            out.writeDouble(weights.forwardMoveWeight)
            out.writeDouble(weights.jumpMoveWeight)
            out.writeDouble(weights.sideStepMoveWeight)
            out.writeDouble(weights.fencePlacementWeight)
            out.writeDouble(weights.centerWeight)
            out.writeDouble(weights.progressWeight)
            out.writeDouble(weights.blockOpponentWeight)
        }

        println("SAVE: path=$file exists=${Files.exists(file)} size=${Files.size(file)} checksum=${checksum()}")
    }

    override fun close() = Unit

    private fun loadWeightsIfPresent(path: Path) {
        val file = path.resolve("$modelName.bin")
        if (!Files.exists(file)) return

        DataInputStream(BufferedInputStream(Files.newInputStream(file))).use { input ->
            input.readUTF()
            weights.pathDiffWeight = input.readDouble()
            weights.fenceDiffWeight = input.readDouble()
            weights.forwardMoveWeight = input.readDouble()
            weights.jumpMoveWeight = input.readDouble()

            try {
                weights.sideStepMoveWeight = input.readDouble()
                weights.fencePlacementWeight = input.readDouble()
                weights.centerWeight = input.readDouble()
                weights.progressWeight = input.readDouble()
                weights.blockOpponentWeight = input.readDouble()
            } catch (_: EOFException) {
                // backward compatibility with older bin format
            }
        }
    }

    private fun evaluate(board: Board): Prediction {
        val legalMoves = legalMoves(board)
        val logits = FloatArray(NUM_ACTIONS.toInt()) { Float.NEGATIVE_INFINITY }

        for (move in legalMoves) {
            val idx = PolicyCodec.moveToActionIndex(move)
            logits[idx] = moveHeuristic(board, move).toFloat()
        }

        val policy = softmaxMasked(logits)

        val myPath = shortestPathLength(board, board.currentPlayer)
        val oppPath = shortestPathLength(board, board.currentPlayer.opponent())
        val fenceDiff = board.fencesLeft.getValue(board.currentPlayer) -
                board.fencesLeft.getValue(board.currentPlayer.opponent())

        val rawValue =
            weights.pathDiffWeight * (oppPath - myPath) +
                    weights.fenceDiffWeight * fenceDiff

        val value = tanh(rawValue / 7.5).toFloat()
        return Prediction(policy, value)
    }

    private fun moveHeuristic(board: Board, move: Move): Double {
        val own = board.positions.getValue(board.currentPlayer)
        val opponent = board.positions.getValue(board.currentPlayer.opponent())

        return when (move) {
            is Move.PawnMove -> {
                val afterBoard = board.applyMove(move)
                if (afterBoard == board) return Double.NEGATIVE_INFINITY

                val beforeMyPath = shortestPathLength(board, board.currentPlayer)
                val afterMyPath = shortestPathLength(afterBoard, board.currentPlayer)
                val beforeOppPath = shortestPathLength(board, board.currentPlayer.opponent())

                val dx = abs(move.to.x - move.from.x)
                val dy = abs(move.to.y - move.from.y)

                val forwardProgress = when (board.currentPlayer) {
                    Player.PLAYER1 -> (own.y - move.to.y).toDouble()
                    Player.PLAYER2 -> (move.to.y - own.y).toDouble()
                }

                val jumpBonus = if (dx == 2 || dy == 2) weights.jumpMoveWeight else 0.0
                val sideStepBonus = if (dx == 1 && dy == 1) weights.sideStepMoveWeight else 0.0
                val centerBonus = (4 - abs(move.to.x - 4)) * weights.centerWeight
                val progressBonus = (beforeMyPath - afterMyPath) * weights.progressWeight
                val pressureBonus = -0.03 * manhattan(move.to, opponent)
                val tempoBonus = -0.01 * beforeOppPath

                weights.forwardMoveWeight * forwardProgress +
                        jumpBonus +
                        sideStepBonus +
                        centerBonus +
                        progressBonus +
                        pressureBonus +
                        tempoBonus
            }

            is Move.FenceMove -> {
                val afterBoard = board.applyMove(move)
                if (afterBoard == board) return Double.NEGATIVE_INFINITY

                val beforeOppPath = shortestPathLength(board, board.currentPlayer.opponent())
                val afterOppPath = shortestPathLength(afterBoard, board.currentPlayer.opponent())
                val beforeMyPath = shortestPathLength(board, board.currentPlayer)
                val afterMyPath = shortestPathLength(afterBoard, board.currentPlayer)

                val oppBlocked = (afterOppPath - beforeOppPath).toDouble()
                val selfCost = (afterMyPath - beforeMyPath).toDouble()

                weights.fencePlacementWeight * oppBlocked -
                        0.35 * selfCost +
                        weights.blockOpponentWeight * oppBlocked
            }
        }
    }

    private fun softmaxMasked(logits: FloatArray): FloatArray {
        val finite = logits.filter { it.isFinite() }
        if (finite.isEmpty()) {
            return FloatArray(logits.size) { 1f / logits.size }
        }

        val max = finite.maxOrNull() ?: 0f
        val exps = FloatArray(logits.size)
        var sum = 0.0

        for (i in logits.indices) {
            if (logits[i].isFinite()) {
                val value = exp((logits[i] - max).toDouble())
                exps[i] = value.toFloat()
                sum += value
            }
        }

        if (sum <= 0.0) return FloatArray(logits.size) { 0f }
        return FloatArray(logits.size) { i -> (exps[i] / sum).toFloat() }
    }

    private fun legalMoves(board: Board): List<Move> =
        board.legalPawnMoves().map { destination ->
            Move.PawnMove(board.positions.getValue(board.currentPlayer), destination)
        } + board.legalFenceMoves()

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

    private fun manhattan(a: Position, b: Position): Int =
        abs(a.x - b.x) + abs(a.y - b.y)

    private fun adjustMoveBias(move: Move, delta: Double) {
        when (move) {
            is Move.PawnMove -> {
                val dx = abs(move.to.x - move.from.x)
                val dy = abs(move.to.y - move.from.y)
                when {
                    dx == 2 || dy == 2 -> weights.jumpMoveWeight += delta
                    dx == 1 && dy == 1 -> weights.sideStepMoveWeight += delta
                    else -> weights.forwardMoveWeight += delta * 0.5
                }
            }
            is Move.FenceMove -> weights.fencePlacementWeight += delta
        }
    }

    private fun clipWeights() {
        weights.pathDiffWeight = weights.pathDiffWeight.coerceIn(-4.0, 4.0)
        weights.fenceDiffWeight = weights.fenceDiffWeight.coerceIn(-2.0, 2.0)
        weights.forwardMoveWeight = weights.forwardMoveWeight.coerceIn(-3.0, 3.0)
        weights.jumpMoveWeight = weights.jumpMoveWeight.coerceIn(-2.0, 2.0)
        weights.sideStepMoveWeight = weights.sideStepMoveWeight.coerceIn(-2.0, 2.0)
        weights.fencePlacementWeight = weights.fencePlacementWeight.coerceIn(-3.0, 3.0)
        weights.centerWeight = weights.centerWeight.coerceIn(-1.0, 1.0)
        weights.progressWeight = weights.progressWeight.coerceIn(-3.0, 3.0)
        weights.blockOpponentWeight = weights.blockOpponentWeight.coerceIn(-3.0, 3.0)
    }

    fun checksum(): Double =
        weights.pathDiffWeight * 11.0 +
                weights.fenceDiffWeight * 13.0 +
                weights.forwardMoveWeight * 17.0 +
                weights.jumpMoveWeight * 19.0 +
                weights.sideStepMoveWeight * 23.0 +
                weights.fencePlacementWeight * 29.0 +
                weights.centerWeight * 31.0 +
                weights.progressWeight * 37.0 +
                weights.blockOpponentWeight * 41.0

    companion object {
        const val NUM_ACTIONS = 140L

        fun create(): QuoridorNetwork =
            QuoridorNetwork("quoridor", null)

        fun loadTrainedModel(modelDir: String): QuoridorNetwork =
            QuoridorNetwork("quoridor", Paths.get(modelDir))
    }
}