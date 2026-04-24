package model

data class Position(val x: Int, val y: Int) {
    fun offset(dx: Int, dy: Int): Position = Position(x + dx, y + dy)
}
