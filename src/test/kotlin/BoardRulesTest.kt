import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import model.Board
import model.Move
import model.Player
import model.Position

class BoardRulesTest {

    @Test
    fun `initial board has correct pawn positions`() {
        val board = Board()
        assertEquals(Position(4, 8), board.positions.getValue(Player.PLAYER1))
        assertEquals(Position(4, 0), board.positions.getValue(Player.PLAYER2))
    }

    @Test
    fun `initial board allows forward move`() {
        val board = Board()
        assertTrue(Position(4, 7) in board.legalPawnMoves())
    }

    @Test
    fun `placing a legal fence reduces fence count`() {
        val board = Board()
        val updated = board.applyMove(Move.FenceMove('H', 0, 0))
        assertEquals(Board.MAX_FENCES - 1, updated.fencesLeft.getValue(Player.PLAYER1))
    }
}
