package ai

import config.GameConfig
import core.StateNode
import model.Board
import model.Move
import kotlin.math.ln
import kotlin.math.sqrt

class MonteCarloTreeSearch(private val net: QuoridorNetwork) {
    val moveSimulationNr: Int = GameConfig.config.getInt("selflearning.move.simulations")

    suspend fun selectMove(rootBoard: Board): Move {
        val result = search(rootBoard)
        return result.bestMove
    }

    suspend fun search(rootBoard: Board): SearchResult {
        var root = StateNode(board = rootBoard, move = null, parent = null)

        repeat(moveSimulationNr) {
            val (updatedRoot, _) = simulate(root)
            root = updatedRoot
        }

        val policy = FloatArray(QuoridorNetwork.NUM_ACTIONS.toInt())
        val totalVisits = root.children.sumOf { it.visits }.coerceAtLeast(1)

        for (child in root.children) {
            val move = child.move ?: continue
            policy[PolicyCodec.moveToActionIndex(move)] = child.visits.toFloat() / totalVisits
        }

        val bestMove = root.children.maxByOrNull { it.visits }?.move ?: fallbackLegalMove(rootBoard)
        return SearchResult(bestMove, policy)
    }

    /**
     * Returns:
     *  - updated node
     *  - evaluation from THIS node's current-player perspective
     */
    private suspend fun simulate(node: StateNode): Pair<StateNode, Double> {
        if (node.isTerminal) {
            val winner = node.board.winner()!!
            val value = if (winner == node.board.currentPlayer) 1.0 else -1.0
            val updated = node.copy(
                visits = node.visits + 1,
                valueSum = node.valueSum + value,
            )
            return updated to value
        }

        if (node.isLeaf) {
            val prediction = net.predict(node.board)
            val expanded = expand(node, prediction.policy)
            val value = prediction.value.toDouble()
            val updated = expanded.copy(
                visits = expanded.visits + 1,
                valueSum = expanded.valueSum + value,
            )
            return updated to value
        }

        val selectedIndex = node.children.indices.maxByOrNull { idx ->
            puct(node, node.children[idx])
        } ?: 0

        val selectedChild = node.children[selectedIndex]
        val (updatedChild, childValueFromChildPerspective) = simulate(selectedChild)

        // Switch perspective when backing up to parent
        val valueFromThisNodePerspective = -childValueFromChildPerspective

        val updatedChildren = node.children.toMutableList().also {
            it[selectedIndex] = updatedChild
        }

        val updatedNode = node.copy(
            visits = node.visits + 1,
            valueSum = node.valueSum + valueFromThisNodePerspective,
            children = updatedChildren,
        )

        return updatedNode to valueFromThisNodePerspective
    }

    private fun expand(node: StateNode, priors: FloatArray): StateNode {
        val children = legalMoves(node.board).map { move ->
            val nextBoard = node.board.applyMove(move).switchTurn()
            StateNode(
                board = nextBoard,
                move = move,
                parent = node,
                prior = priors[PolicyCodec.moveToActionIndex(move)].toDouble(),
            )
        }
        return node.copy(children = children)
    }

    private fun puct(parent: StateNode, child: StateNode): Double {
        val q = child.qValue
        val prior = child.prior.coerceAtLeast(1e-6)
        val u = 1.35 * prior * sqrt((parent.visits + 1.0).coerceAtLeast(1.0)) / (1.0 + child.visits)
        val firstVisitBonus = if (child.visits == 0) 0.05 * ln((parent.visits + 2).toDouble()) else 0.0
        return q + u + firstVisitBonus
    }

    private fun legalMoves(board: Board): List<Move> =
        board.legalPawnMoves().map {
            Move.PawnMove(board.positions.getValue(board.currentPlayer), it)
        } + board.legalFenceMoves()

    private fun fallbackLegalMove(board: Board): Move =
        legalMoves(board).firstOrNull() ?: error("No legal moves available")

    data class SearchResult(
        val bestMove: Move,
        val policy: FloatArray,
    )
}