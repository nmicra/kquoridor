package ai

/**
 * Utility kept for parity with the original layout.
 * Reports policy cross-entropy plus value MSE on framework-agnostic arrays.
 */
class CombinedLoss(
    private val policyLossWeight: Float = 1.0f,
    private val valueLossWeight: Float = 1.0f,
) {
    fun evaluate(labels: TrainingSample, prediction: QuoridorNetwork.Prediction): Float {
        val policyLoss = crossEntropy(labels.policy, prediction.policy)
        val valueLoss = (labels.value - prediction.value) * (labels.value - prediction.value)
        return policyLossWeight * policyLoss + valueLossWeight * valueLoss
    }

    private fun crossEntropy(target: FloatArray, predicted: FloatArray): Float {
        var loss = 0.0
        for (i in target.indices) {
            val t = target[i].toDouble()
            if (t <= 0.0) continue
            val p = predicted.getOrElse(i) { 1e-8f }.coerceAtLeast(1e-8f).toDouble()
            loss -= t * kotlin.math.ln(p)
        }
        return loss.toFloat()
    }
}
