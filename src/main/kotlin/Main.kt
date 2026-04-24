import ui.ModeSelectionDialog
import ui.QuoridorFrame
import javax.swing.SwingUtilities

fun main() {
    SwingUtilities.invokeLater {
        val mode = ModeSelectionDialog.selectMode()
        QuoridorFrame(mode)
    }
}
