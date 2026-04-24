package ai

import model.Board
import kotlin.random.Random

data class ReplaySample(
    val board: Board,
    val policy: FloatArray,
    val value: Float,
)

class ReplayBuffer(private val capacity: Int = 20_000) {
    private val samples = ArrayDeque<ReplaySample>()

    @Synchronized
    fun addGame(gameData: GameData) {
        require(gameData.states.size == gameData.policies.size && gameData.policies.size == gameData.values.size) {
            "ReplayBuffer.addGame size mismatch: states=${gameData.states.size}, policies=${gameData.policies.size}, values=${gameData.values.size}"
        }

        val incoming = gameData.states.indices.map { idx ->
            ReplaySample(gameData.states[idx], gameData.policies[idx], gameData.values[idx])
        }
        addSamples(incoming)
    }

    @Synchronized
    fun addSamples(items: List<ReplaySample>) {
        repeat((samples.size + items.size - capacity).coerceAtLeast(0)) {
            if (samples.isNotEmpty()) samples.removeFirst()
        }
        items.forEach(samples::addLast)
    }

    @Synchronized
    fun sample(batchSize: Int): List<ReplaySample> =
        samples.shuffled(Random.Default).take(batchSize.coerceAtMost(samples.size))

    @Synchronized
    fun size(): Int = samples.size
}
