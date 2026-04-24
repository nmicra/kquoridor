package ai

import model.Board
import model.Move
import model.Position

object PolicyCodec {
    fun moveToActionIndex(move: Move): Int = when (move) {
        is Move.PawnMove -> {
            val dx = move.to.x - move.from.x
            val dy = move.to.y - move.from.y
            when {
                dx == 0 && dy == -1 -> 0
                dx == 0 && dy == 1 -> 1
                dx == -1 && dy == 0 -> 2
                dx == 1 && dy == 0 -> 3
                dx == 0 && dy == -2 -> 4
                dx == 0 && dy == 2 -> 5
                dx == -2 && dy == 0 -> 6
                dx == 2 && dy == 0 -> 7
                dx == -1 && dy == -1 -> 8
                dx == 1 && dy == -1 -> 9
                dx == -1 && dy == 1 -> 10
                dx == 1 && dy == 1 -> 11
                else -> error("Unsupported pawn move for policy encoding: $move")
            }
        }
        is Move.FenceMove -> {
            val base = if (move.orientation == 'H') 12 else 76
            base + move.row * (Board.SIZE - 1) + move.col
        }
    }

    fun actionIndexToMove(board: Board, idx: Int): Move {
        val pawnPos = board.positions.getValue(board.currentPlayer)
        return when (idx) {
            0 -> Move.PawnMove(pawnPos, pawnPos.copy(y = pawnPos.y - 1))
            1 -> Move.PawnMove(pawnPos, pawnPos.copy(y = pawnPos.y + 1))
            2 -> Move.PawnMove(pawnPos, pawnPos.copy(x = pawnPos.x - 1))
            3 -> Move.PawnMove(pawnPos, pawnPos.copy(x = pawnPos.x + 1))
            4 -> Move.PawnMove(pawnPos, pawnPos.copy(y = pawnPos.y - 2))
            5 -> Move.PawnMove(pawnPos, pawnPos.copy(y = pawnPos.y + 2))
            6 -> Move.PawnMove(pawnPos, pawnPos.copy(x = pawnPos.x - 2))
            7 -> Move.PawnMove(pawnPos, pawnPos.copy(x = pawnPos.x + 2))
            8 -> Move.PawnMove(pawnPos, Position(pawnPos.x - 1, pawnPos.y - 1))
            9 -> Move.PawnMove(pawnPos, Position(pawnPos.x + 1, pawnPos.y - 1))
            10 -> Move.PawnMove(pawnPos, Position(pawnPos.x - 1, pawnPos.y + 1))
            11 -> Move.PawnMove(pawnPos, Position(pawnPos.x + 1, pawnPos.y + 1))
            in 12 until 76 -> {
                val relativeIdx = idx - 12
                Move.FenceMove('H', relativeIdx / (Board.SIZE - 1), relativeIdx % (Board.SIZE - 1))
            }
            in 76 until 140 -> {
                val relativeIdx = idx - 76
                Move.FenceMove('V', relativeIdx / (Board.SIZE - 1), relativeIdx % (Board.SIZE - 1))
            }
            else -> error("Invalid action index: $idx")
        }
    }
}
