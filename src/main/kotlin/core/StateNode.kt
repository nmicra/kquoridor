package core

import model.Board
import model.Move

data class StateNode(
    val board: Board,
    val move: Move?,
    val parent: StateNode?,
    val prior: Double = 0.0,
    val visits: Int = 0,
    val valueSum: Double = 0.0,
    val children: List<StateNode> = emptyList(),
) {
    val isLeaf: Boolean get() = children.isEmpty()
    val isTerminal: Boolean get() = board.winner() != null
    val qValue: Double get() = if (visits == 0) 0.0 else valueSum / visits
}
