package ai

import model.Board
import model.Player
import model.Position

/**
 * Lightweight tensor-style encoding kept as FloatArray so the implementation remains framework-agnostic.
 * Shape is [7, 9, 9] flattened in channel-major order.
 */
object TensorUtils {
    const val CHANNELS = 7

    fun boardToTensor(board: Board): FloatArray {
        val size = Board.SIZE
        val data = FloatArray(CHANNELS * size * size)

        fun idx(channel: Int, x: Int, y: Int): Int = channel * size * size + y * size + x

        val p1 = board.positions.getValue(Player.PLAYER1)
        val p2 = board.positions.getValue(Player.PLAYER2)
        data[idx(0, p1.x, p1.y)] = 1f
        data[idx(1, p2.x, p2.y)] = 1f

        for (y in 0 until size) {
            for (x in 0 until size - 1) {
                if (board.isBlocked(Position(x, y), Position(x + 1, y))) {
                    data[idx(2, x, y)] = 1f
                }
            }
        }

        for (y in 0 until size - 1) {
            for (x in 0 until size) {
                if (board.isBlocked(Position(x, y), Position(x, y + 1))) {
                    data[idx(3, x, y)] = 1f
                }
            }
        }

        val turn = if (board.currentPlayer == Player.PLAYER1) 0f else 1f
        val p1Fences = board.fencesLeft.getValue(Player.PLAYER1).toFloat() / Board.MAX_FENCES
        val p2Fences = board.fencesLeft.getValue(Player.PLAYER2).toFloat() / Board.MAX_FENCES
        for (y in 0 until size) {
            for (x in 0 until size) {
                data[idx(4, x, y)] = turn
                data[idx(5, x, y)] = p1Fences
                data[idx(6, x, y)] = p2Fences
            }
        }
        return data
    }
}
