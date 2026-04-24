package ai

import model.Board
import kotlin.random.Random

data class TrainingSample(
    val board: Board,
    val policy: FloatArray,
    val value: Float,
)

class TrainingDataset(val samples: List<TrainingSample>) {
    val size: Int get() = samples.size

    fun shuffled(): TrainingDataset =
        TrainingDataset(samples.shuffled(Random.Default))

    companion object {
        fun fromReplaySamples(samples: List<ReplaySample>): TrainingDataset =
            TrainingDataset(samples.map { TrainingSample(it.board, it.policy, it.value) })
    }
}