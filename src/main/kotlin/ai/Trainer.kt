package ai

class Trainer(private val net: QuoridorNetwork) {

    fun train(dataset: TrainingDataset, epochs: Int = 3, batchSize: Int = 32) {
        if (dataset.size == 0) {
            println("TRAIN: skipped, empty dataset")
            return
        }

        val shuffled = dataset.shuffled()
        println("TRAIN: datasetSize=${shuffled.size}, epochs=$epochs, batchSize=$batchSize")
        net.train(shuffled, epochs)
    }
}