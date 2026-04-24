package ui

import model.Board
import model.Move
import model.Position
import model.Player
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Line2D
import javax.swing.JPanel

class BoardPanel(
    private val getBoard: () -> Board,
    private val onHumanMove: ((Move) -> Unit)? = null,
    private val requestAIMove: (() -> Move)? = null,
) : JPanel() {

    private val cellSize = 50
    private val margin = 25

    private val fenceHoverColor = Color(120, 190, 255, 170)
    private val fencePlacedColor = Color.BLACK
    private val moveHighlightColor = Color(255, 255, 0, 128)

    private var highlightedPawnMoves: Set<Position> = emptySet()
    private var hoveredFenceMove: Move.FenceMove? = null

    init {
        preferredSize = Dimension(
            margin + cellSize * Board.SIZE,
            margin + cellSize * Board.SIZE,
        )

        val mouseHandler = object : java.awt.event.MouseAdapter() {
            override fun mouseMoved(e: java.awt.event.MouseEvent) {
                if (onHumanMove == null) return

                val board = getBoard()
                if (board.winner() != null) {
                    hoveredFenceMove = null
                    repaint()
                    return
                }

                val newHoveredFence = detectHoveredFence(e.x, e.y, board)
                if (newHoveredFence != hoveredFenceMove) {
                    hoveredFenceMove = newHoveredFence
                    repaint()
                }
            }

            override fun mouseExited(e: java.awt.event.MouseEvent) {
                hoveredFenceMove = null
                repaint()
            }

            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                if (onHumanMove == null && requestAIMove == null) return

                val board = getBoard()
                if (board.winner() != null) return

                val fenceMove = detectHoveredFence(e.x, e.y, board)
                if (fenceMove != null) {
                    hoveredFenceMove = null
                    highlightedPawnMoves = emptySet()
                    onHumanMove?.invoke(fenceMove)
                    repaint()

                    if (board.winner() == null && requestAIMove != null) {
                        val aiMove = requestAIMove()
                        onHumanMove?.invoke(aiMove)
                    }
                    repaint()
                    return
                }

                val gx = (e.x - margin) / cellSize
                val gy = (e.y - margin) / cellSize
                val clickPos = Position(gx, gy)

                if (gx !in 0 until Board.SIZE || gy !in 0 until Board.SIZE) return

                val pawnPos = board.positions.getValue(board.currentPlayer)

                if (highlightedPawnMoves.isNotEmpty()) {
                    if (clickPos in highlightedPawnMoves) {
                        onHumanMove?.invoke(Move.PawnMove(pawnPos, clickPos))
                    }
                    highlightedPawnMoves = emptySet()
                    repaint()

                    if (board.winner() == null && requestAIMove != null) {
                        val aiMove = requestAIMove()
                        onHumanMove?.invoke(aiMove)
                    }
                    repaint()
                    return
                }

                if (clickPos == pawnPos) {
                    highlightedPawnMoves = board.legalPawnMoves().toSet()
                    repaint()
                    return
                }

                if (clickPos in board.legalPawnMoves()) {
                    onHumanMove?.invoke(Move.PawnMove(pawnPos, clickPos))
                    repaint()

                    if (board.winner() == null && requestAIMove != null) {
                        val aiMove = requestAIMove()
                        onHumanMove?.invoke(aiMove)
                    }
                    repaint()
                }
            }
        }

        addMouseListener(mouseHandler)
        addMouseMotionListener(mouseHandler)
    }

    fun updateBoard(newBoard: Board) {
        highlightedPawnMoves = emptySet()
        hoveredFenceMove = null
        repaint()
    }

    fun clearSelection() {
        highlightedPawnMoves = emptySet()
        hoveredFenceMove = null
        repaint()
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val board = getBoard()
        val g2 = g as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        if (highlightedPawnMoves.isNotEmpty()) {
            g2.color = moveHighlightColor
            for (pos in highlightedPawnMoves) {
                val x = margin + pos.x * cellSize
                val y = margin + pos.y * cellSize
                g2.fillRect(x, y, cellSize, cellSize)
            }
        }

        g2.color = Color.BLACK
        g2.font = Font("Arial", Font.PLAIN, 12)
        for (i in 0 until Board.SIZE) {
            val col = i.toString()
            val cx = margin + i * cellSize + cellSize / 2 - g2.fontMetrics.stringWidth(col) / 2
            g2.drawString(col, cx, margin / 2)

            val row = i.toString()
            val ry = margin + i * cellSize + cellSize / 2 + g2.fontMetrics.ascent / 2
            g2.drawString(row, margin / 4, ry)
        }

        g2.color = Color.BLACK
        g2.stroke = BasicStroke(1f)
        for (i in 0..Board.SIZE) {
            g2.drawLine(
                margin + i * cellSize,
                margin,
                margin + i * cellSize,
                margin + Board.SIZE * cellSize,
            )
            g2.drawLine(
                margin,
                margin + i * cellSize,
                margin + Board.SIZE * cellSize,
                margin + i * cellSize,
            )
        }

        hoveredFenceMove?.let { preview ->
            drawFence(g2, preview, fenceHoverColor)
        }

        for ((orientation, row, col) in board.fences) {
            drawFence(g2, Move.FenceMove(orientation, row, col), fencePlacedColor)
        }

        val diameter = (cellSize * 0.6).toInt()
        for ((player, pos) in board.positions) {
            val cx = margin + pos.x * cellSize + cellSize / 2
            val cy = margin + pos.y * cellSize + cellSize / 2
            g2.color = if (player == Player.PLAYER1) Color.BLUE else Color.RED
            g2.fillOval(
                cx - diameter / 2,
                cy - diameter / 2,
                diameter,
                diameter,
            )

            drawFenceCount(g2, player, pos, board.fencesLeft.getValue(player))
        }
    }

    private fun drawFence(g2: Graphics2D, move: Move.FenceMove, color: Color) {
        g2.color = color
        g2.stroke = BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

        if (move.orientation == 'H') {
            val x1 = margin + move.col * cellSize
            val y1 = margin + move.row * cellSize + cellSize
            g2.drawLine(x1, y1, x1 + 2 * cellSize, y1)
        } else {
            val x1 = margin + move.col * cellSize + cellSize
            val y1 = margin + move.row * cellSize
            g2.drawLine(x1, y1, x1, y1 + 2 * cellSize)
        }
    }

    private fun drawFenceCount(g2: Graphics2D, player: Player, pos: Position, fencesLeft: Int) {
        val label = "F:$fencesLeft"

        val pawnCenterX = margin + pos.x * cellSize + cellSize / 2
        val pawnCenterY = margin + pos.y * cellSize + cellSize / 2

        g2.font = Font("Arial", Font.BOLD, 12)
        val fm = g2.fontMetrics

        val textWidth = fm.stringWidth(label)
        val textHeight = fm.height
        val padX = 6
        val padY = 3

        val boxWidth = textWidth + padX * 2
        val boxHeight = textHeight + padY * 2

        var boxX = pawnCenterX - boxWidth / 2
        var boxY = if (player == Player.PLAYER1) {
            // prefer below the pawn
            pawnCenterY + cellSize / 2 + 4
        } else {
            // prefer above the pawn
            pawnCenterY - cellSize / 2 - boxHeight - 4
        }

        // Keep the badge fully inside the panel
        boxX = boxX.coerceIn(2, width - boxWidth - 2)
        boxY = boxY.coerceIn(2, height - boxHeight - 2)

        val textX = boxX + padX
        val textY = boxY + padY + fm.ascent

        g2.color = Color(255, 255, 255, 220)
        g2.fillRoundRect(boxX, boxY, boxWidth, boxHeight, 12, 12)

        g2.color = Color.DARK_GRAY
        g2.drawRoundRect(boxX, boxY, boxWidth, boxHeight, 12, 12)

        g2.color = if (player == Player.PLAYER1) Color.BLUE.darker() else Color.RED.darker()
        g2.drawString(label, textX, textY)
    }

    private fun detectHoveredFence(mouseX: Int, mouseY: Int, board: Board): Move.FenceMove? {
        val legalFenceMoves = board.legalFenceMoves()
        if (legalFenceMoves.isEmpty()) return null

        var bestMove: Move.FenceMove? = null
        var bestDistance = Double.MAX_VALUE

        for (move in legalFenceMoves) {
            val distance = distanceToFence(mouseX, mouseY, move)
            val threshold = 10.0
            if (distance <= threshold && distance < bestDistance) {
                bestDistance = distance
                bestMove = move
            }
        }

        return bestMove
    }

    private fun distanceToFence(mouseX: Int, mouseY: Int, move: Move.FenceMove): Double {
        return if (move.orientation == 'H') {
            val x1 = (margin + move.col * cellSize).toDouble()
            val y1 = (margin + move.row * cellSize + cellSize).toDouble()
            val x2 = (margin + move.col * cellSize + 2 * cellSize).toDouble()
            val y2 = y1
            Line2D.ptSegDist(x1, y1, x2, y2, mouseX.toDouble(), mouseY.toDouble())
        } else {
            val x1 = (margin + move.col * cellSize + cellSize).toDouble()
            val y1 = (margin + move.row * cellSize).toDouble()
            val x2 = x1
            val y2 = (margin + move.row * cellSize + 2 * cellSize).toDouble()
            Line2D.ptSegDist(x1, y1, x2, y2, mouseX.toDouble(), mouseY.toDouble())
        }
    }
}