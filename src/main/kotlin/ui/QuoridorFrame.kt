package ui

import ai.MonteCarloTreeSearch
import ai.PolicyCodec
import ai.QuoridorNetwork
import ai.ReplayBuffer
import ai.SelfPlay
import ai.Trainer
import ai.TrainingDataset
import ai.TrainingSample
import config.GameConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import model.Board
import model.Move
import model.Player
import java.awt.BorderLayout
import java.awt.Dimension
import java.nio.file.Files
import java.nio.file.Paths
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import kotlin.math.min

class QuoridorFrame(mode: ModeSelectionDialog.Mode) : JFrame("Quoridor") {
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val status = JLabel()
    private lateinit var boardPanel: BoardPanel
    private var board = Board()
    private val net by lazy { loadLatestOrCreateModel() }
    private var isHumanAiMode: Boolean = false
    private var humanAiMcts: MonteCarloTreeSearch? = null
    private var aiMoveInProgress: Boolean = false
    private val humanAiHistory = mutableListOf<HumanAiMoveRecord>()
    private var gameOverDialogShown = false
    private val humanPlayer: Player = Player.PLAYER1

    init {
        defaultCloseOperation = EXIT_ON_CLOSE
        layout = BorderLayout()

        when (mode) {
            ModeSelectionDialog.Mode.HUMAN_HUMAN -> setupHumanHuman()
            ModeSelectionDialog.Mode.HUMAN_AI -> setupHumanAI()
            ModeSelectionDialog.Mode.SELF_LEARNING -> setupSelfLearning()
        }

        pack()
        setLocationRelativeTo(null)
        isVisible = true
    }

    private fun setupHumanHuman() {
        isHumanAiMode = false
        humanAiMcts = null
        aiMoveInProgress = false

        board = Board()
        boardPanel = BoardPanel(
            getBoard = { board },
            onHumanMove = { move ->
                applyMoveAndRefresh(move)
            },
        )

        add(boardPanel, BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        updateStatus()
    }

    private fun addFenceControls() {
        val controlPanel = JPanel()
        val orientationBox = JComboBox(arrayOf("H", "V"))
        val rowSpinner = JSpinner(SpinnerNumberModel(0, 0, Board.SIZE - 2, 1))
        val colSpinner = JSpinner(SpinnerNumberModel(0, 0, Board.SIZE - 2, 1))
        val placeFenceBtn = JButton("Place Fence")

        controlPanel.add(JLabel("Orientation:"))
        controlPanel.add(orientationBox)
        controlPanel.add(JLabel("Row:"))
        controlPanel.add(rowSpinner)
        controlPanel.add(JLabel("Col:"))
        controlPanel.add(colSpinner)
        controlPanel.add(placeFenceBtn)

        add(controlPanel, BorderLayout.NORTH)

        placeFenceBtn.addActionListener {
            val orientation = (orientationBox.selectedItem as String).first()
            val row = rowSpinner.value as Int
            val col = colSpinner.value as Int
            val fenceMove = Move.FenceMove(orientation, row, col)

            if (isHumanAiMode) {
                if (!handleHumanMoveInHumanAi(fenceMove)) {
                    JOptionPane.showMessageDialog(this, "Invalid fence placement")
                }
            } else {
                if (!applyMoveAndRefresh(fenceMove)) {
                    JOptionPane.showMessageDialog(this, "Invalid fence placement")
                }
            }
        }
    }

    fun latestModelDir(basePath: String = "models"): String {
        val root = Paths.get(basePath)
        if (!Files.exists(root)) throw IllegalStateException("No models found in $basePath")

        return Files.list(root).use { stream ->
            stream
                .filter { Files.isDirectory(it) && it.fileName.toString().startsWith("quoridor_iter_") }
                .max(compareBy { it.fileName.toString().substringAfter("quoridor_iter_").toIntOrNull() ?: -1 })
                .orElseThrow { IllegalStateException("No models found in $basePath") }
                .toString()
        }
    }

    private fun setupHumanAI() {
        board = Board()
        isHumanAiMode = true
        humanAiHistory.clear()
        aiMoveInProgress = false
        gameOverDialogShown = false

        val modelDir = latestModelDir("models")
        val loadedNet = try {
            println("HUMAN_AI: loading trained model from $modelDir")
            QuoridorNetwork.loadTrainedModel(modelDir)
        } catch (e: Exception) {
            println("HUMAN_AI: failed to load model from $modelDir, falling back to fresh model: ${e.message}")
            QuoridorNetwork.create()
        }

        val mcts = MonteCarloTreeSearch(loadedNet)
        humanAiMcts = mcts

        println("HUMAN_AI: starting")
        println("HUMAN_AI: latest model dir = $modelDir")
        println("HUMAN_AI: evaluator class = ${mcts.javaClass.name}")

        boardPanel = BoardPanel(
            getBoard = { board },
            onHumanMove = { move ->
                handleHumanMoveInHumanAi(move)
            },
        )

        add(boardPanel, BorderLayout.CENTER)
        addFenceControls()
        add(status, BorderLayout.SOUTH)
        updateStatus()
    }

    private fun handleHumanMoveInHumanAi(move: Move): Boolean {
        if (aiMoveInProgress) return false
        if (board.winner() != null) return false

        val beforeHumanMove = board
        val applied = applyMoveAndRefresh(move)
        if (!applied) return false

        humanAiHistory += HumanAiMoveRecord(
            boardBefore = beforeHumanMove,
            move = move,
            mover = beforeHumanMove.currentPlayer,
            isHuman = true,
        )

        if (board.winner() != null) return true

        val mcts = humanAiMcts ?: return true
        aiMoveInProgress = true

        uiScope.launch {
            val boardBeforeAiMove = board
            val aiMove = mcts.selectMove(boardBeforeAiMove)

            SwingUtilities.invokeLater {
                try {
                    val aiApplied = applyMoveAndRefresh(aiMove)
                    if (aiApplied) {
                        humanAiHistory += HumanAiMoveRecord(
                            boardBefore = boardBeforeAiMove,
                            move = aiMove,
                            mover = boardBeforeAiMove.currentPlayer,
                            isHuman = false,
                        )
                    }
                } finally {
                    aiMoveInProgress = false
                }
            }
        }

        return true
    }

    private fun setupSelfLearning() {
        isHumanAiMode = false
        humanAiMcts = null
        aiMoveInProgress = false

        board = Board()
        boardPanel = BoardPanel(getBoard = { board }, null, null)
        add(boardPanel, BorderLayout.CENTER)

        status.horizontalAlignment = SwingConstants.CENTER
        status.preferredSize = Dimension(400, 200)
        add(status, BorderLayout.SOUTH)
        updateStatus()

        val replayBuffer = ReplayBuffer(20_000)
        val mcts = MonteCarloTreeSearch(net)
        val selfPlay = SelfPlay(mcts)
        val trainer = Trainer(net)

        val totalGamesToRun = GameConfig.config.getInt("selflearning.gamesToPlay")
        val batchSize = GameConfig.config.getInt("selflearning.batchSize")
        val repetitionThreshold = GameConfig.config.getInt("selflearning.boardRepetitionThreshold")

        val previousIteration = latestModelIteration("models") ?: 0
        val startIteration = previousIteration + 1
        val endIteration = previousIteration + totalGamesToRun

        println("SELF_LEARNING: previousIteration=$previousIteration")
        println("SELF_LEARNING: startIteration=$startIteration")
        println("SELF_LEARNING: endIteration=$endIteration")

        uiScope.launch {
            for (iteration in startIteration..endIteration) {
                val progressIndex = iteration - previousIteration

                SwingUtilities.invokeLater {
                    status.text = "Game $progressIndex/$totalGamesToRun: playing..."
                }

                val gameData = selfPlay.playOne(
                    iteration = iteration,
                    totalIterations = endIteration,
                    repetitionThreshold = repetitionThreshold,
                ) { newBoard ->
                    SwingUtilities.invokeLater {
                        board = newBoard
                        boardPanel.updateBoard(board)
                    }
                }

                replayBuffer.addGame(gameData)
                println(">>> REPLAY: after addGame, buffer size=${replayBuffer.size()}")

                val samples = replayBuffer.sample(min(batchSize, replayBuffer.size()))
                println(">>> TRAIN: sampled ${samples.size} replay items")

                val dataset = TrainingDataset.fromReplaySamples(samples)

                SwingUtilities.invokeLater {
                    status.text = "Game $progressIndex/$totalGamesToRun: training..."
                }

                println(">>> TRAIN: starting iteration=$iteration, sampleCount=${samples.size}")
                trainer.train(dataset, epochs = 3, batchSize = batchSize)
                println(">>> TRAIN: completed iteration=$iteration")

                val modelDir = "models/quoridor_iter_$iteration"
                net.save(modelDir)
                cleanupOldModels("models", keep = 2)

                SwingUtilities.invokeLater {
                    status.text =
                        "Completed $progressIndex/$totalGamesToRun | Winner=${gameData.states.lastOrNull()?.winner() ?: board.winner()} | Replay=${replayBuffer.size()}"
                }
            }

            SwingUtilities.invokeLater {
                status.text = "Self-learning complete."
            }
        }
    }

    private fun cleanupOldModels(basePath: String = "models", keep: Int = 2) {
        val root = Paths.get(basePath)
        if (!Files.exists(root)) return

        val dirs = Files.list(root).use { stream ->
            stream
                .filter { Files.isDirectory(it) && it.fileName.toString().startsWith("quoridor_iter_") }
                .toList()
                .sortedByDescending {
                    it.fileName.toString().substringAfter("quoridor_iter_").toIntOrNull() ?: -1
                }
        }

        dirs.drop(keep).forEach { dir ->
            Files.walk(dir)
                .sorted(Comparator.reverseOrder())
                .forEach { path -> Files.deleteIfExists(path) }
            println("MODEL CLEANUP: deleted $dir")
        }
    }

    private fun applyMoveAndRefresh(move: Move): Boolean {
        val updated = board.applyMove(move)
        if (updated == board) return false

        board = updated.switchTurn()
        boardPanel.updateBoard(board)
        boardPanel.repaint()
        updateStatus()
        showWinnerIfAny()
        return true
    }

    private fun updateStatus() {
        status.text = "Turn: ${board.currentPlayer} | Walls: P1=${board.fencesLeft.getValue(Player.PLAYER1)} P2=${board.fencesLeft.getValue(Player.PLAYER2)}"
    }

    private fun showWinnerIfAny() {
        val winner = board.winner() ?: return
        if (gameOverDialogShown) return
        gameOverDialogShown = true

        if (isHumanAiMode) {
            showHumanAiGameOverDialog(winner)
        } else {
            JOptionPane.showMessageDialog(
                this,
                "$winner wins!",
                "Game Over",
                JOptionPane.INFORMATION_MESSAGE,
            )
        }
    }

    private fun showHumanAiGameOverDialog(winner: Player) {
        val winnerText = if (winner == humanPlayer) "You win!" else "AI wins!"
        val options = arrayOf(
            "New Game",
            "Exit",
            "Train New Model From This Game",
        )

        val choice = JOptionPane.showOptionDialog(
            this,
            "$winnerText\nWhat would you like to do?",
            "Game Over",
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[0],
        )

        when (choice) {
            0 -> restartHumanAiGame()
            1 -> dispose()
            2 -> trainNewModelFromHumanGame(winner)
            else -> restartHumanAiGame()
        }
    }


    private fun restartHumanAiGame() {
        board = Board()
        humanAiHistory.clear()
        aiMoveInProgress = false
        gameOverDialogShown = false
        boardPanel.updateBoard(board)
        boardPanel.repaint()
        updateStatus()
    }

    private fun trainNewModelFromHumanGame(winner: Player) {
        if (humanAiHistory.isEmpty()) {
            JOptionPane.showMessageDialog(
                this,
                "No recorded moves were found for this game.",
                "Training Skipped",
                JOptionPane.WARNING_MESSAGE,
            )
            restartHumanAiGame()
            return
        }

        val loadedNet = humanAiMcts?.let { currentMcts ->
            // humanAiMcts wraps the currently loaded network; use the frame-level model instead if desired
            // for now we train the frame-level net if it exists, otherwise reload latest
            runCatching { loadLatestOrCreateModel() }.getOrElse { QuoridorNetwork.create() }
        } ?: loadLatestOrCreateModel()

        val dataset = buildTrainingDatasetFromHumanGame(winner)

        uiScope.launch {
            SwingUtilities.invokeLater {
                status.text = "Training a new model from the finished human game..."
            }

            println("HUMAN_GAME_TRAIN: samples=${dataset.size}, winner=$winner, history=${humanAiHistory.size}")

            val trainer = Trainer(loadedNet)
            trainer.train(dataset, epochs = 6, batchSize = min(64, dataset.size))

            val nextIteration = (latestModelIteration("models") ?: 0) + 1
            val modelDir = "models/quoridor_iter_$nextIteration"
            loadedNet.save(modelDir)
            cleanupOldModels("models", keep = 2)

            saveHumanGameTranscript(nextIteration, winner)

            SwingUtilities.invokeLater {
                JOptionPane.showMessageDialog(
                    this@QuoridorFrame,
                    "New model trained from this game and saved as quoridor_iter_$nextIteration.",
                    "Training Complete",
                    JOptionPane.INFORMATION_MESSAGE,
                )
                restartHumanAiGame()
            }
        }
    }

    private fun buildTrainingDatasetFromHumanGame(winner: Player): TrainingDataset {
        val samples = mutableListOf<TrainingSample>()

        for (entry in humanAiHistory) {
            val policy = FloatArray(QuoridorNetwork.NUM_ACTIONS.toInt())
            val actionIndex = PolicyCodec.moveToActionIndex(entry.move)
            policy[actionIndex] = 1f

            val value = when (winner) {
                entry.boardBefore.currentPlayer -> 1f
                else -> -1f
            }

            val baseSample = TrainingSample(
                board = entry.boardBefore,
                policy = policy,
                value = value,
            )
            samples += baseSample

            // If human won, duplicate human moves to bias learning toward them
            if (winner == humanPlayer && entry.isHuman) {
                repeat(2) {
                    samples += TrainingSample(
                        board = entry.boardBefore,
                        policy = policy.copyOf(),
                        value = value,
                    )
                }
            }
        }

        return TrainingDataset(samples)
    }

    private fun saveHumanGameTranscript(iteration: Int, winner: Player) {
        val transcriptsDir = Paths.get("models", "human_games")
        if (!Files.exists(transcriptsDir)) {
            Files.createDirectories(transcriptsDir)
        }

        val file = transcriptsDir.resolve("human_game_iter_$iteration.txt")
        val content = buildString {
            appendLine("winner=$winner")
            appendLine("moves=${humanAiHistory.size}")
            appendLine()

            humanAiHistory.forEachIndexed { index, entry ->
                appendLine(
                    "${index + 1}. mover=${entry.mover} human=${entry.isHuman} move=${entry.move}"
                )
                appendLine("boardBefore=${entry.boardBefore}")
                appendLine()
            }
        }

        Files.writeString(file, content)
        println("HUMAN_GAME_TRAIN: transcript saved to $file")
    }

    private fun latestModelIteration(basePath: String = "models"): Int? {
        val root = Paths.get(basePath)
        if (!Files.exists(root)) return null

        return Files.list(root).use { stream ->
            stream
                .filter { Files.isDirectory(it) && it.fileName.toString().startsWith("quoridor_iter_") }
                .map { it.fileName.toString().substringAfter("quoridor_iter_").toIntOrNull() ?: -1 }
                .filter { it >= 0 }
                .max(Int::compareTo)
                .orElse(null)
        }
    }

    private fun loadLatestOrCreateModel(basePath: String = "models"): QuoridorNetwork {
        val latestIteration = latestModelIteration(basePath)
        return if (latestIteration != null) {
            val dir = Paths.get(basePath, "quoridor_iter_$latestIteration").toString()
            println("MODEL: loading latest checkpoint from $dir")
            QuoridorNetwork.loadTrainedModel(dir)
        } else {
            println("MODEL: no checkpoint found, creating fresh model")
            QuoridorNetwork.create()
        }
    }
}

private data class HumanAiMoveRecord(
    val boardBefore: Board,
    val move: Move,
    val mover: Player,
    val isHuman: Boolean,
)