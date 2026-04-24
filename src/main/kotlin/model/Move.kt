package model

sealed class Move {
    data class PawnMove(val from: Position, val to: Position) : Move()
    data class FenceMove(
        val orientation: Char, // H or V
        val row: Int,
        val col: Int,
    ) : Move()
}
