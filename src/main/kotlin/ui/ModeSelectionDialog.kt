package ui

import javax.swing.JOptionPane

object ModeSelectionDialog {
    enum class Mode { HUMAN_HUMAN, HUMAN_AI, SELF_LEARNING }

    fun selectMode(): Mode {
        val options = arrayOf("Human vs Human", "Human vs AI", "Self Learning")
        return when (
            JOptionPane.showOptionDialog(
                null,
                "Select Mode",
                "Quoridor",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0],
            )
        ) {
            1 -> Mode.HUMAN_AI
            2 -> Mode.SELF_LEARNING
            else -> Mode.HUMAN_HUMAN
        }
    }
}
