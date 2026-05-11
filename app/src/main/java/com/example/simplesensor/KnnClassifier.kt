package com.example.simplesensor

import java.io.File
import kotlin.math.sqrt

class KnnClassifier(private val k: Int = 3) {

    private val trainingData = mutableListOf<TrainingSample>()
    private val collectedSamples = mutableListOf<TrainingSample>()
    var isTrained = false
        private set

    // STEP 1: add collected sample
    fun addSample(features: FloatArray, label: String) {
        collectedSamples.add(TrainingSample(features, label, isTrained = false))
    }

    // STEP 2: train
    fun train() {
        if (collectedSamples.isEmpty()) return
        trainingData.clear()
        trainingData.addAll(collectedSamples.map { it.copy(isTrained = true) })
        isTrained = true
    }

    // STEP 3+4: classify
    fun classify(query: FloatArray): String {
        val distances = trainingData
            .filter { it.isTrained }
            .map { Pair(euclideanDistance(query, it.features), it.label) }
        val kNearest = distances.sortedBy { it.first }.take(k)
        val votes = kNearest.groupingBy { it.second }.eachCount()
        return votes.maxByOrNull { it.value }?.key ?: "idle"
    }

    fun getWalkingCount() = collectedSamples.count { it.label == "walking" }
    fun getIdleCount()    = collectedSamples.count { it.label == "idle" }
    fun getTrainedWalkingCount() = trainingData.count { it.label == "walking" }
    fun getTrainedIdleCount()    = trainingData.count { it.label == "idle" }
    fun isEmpty() = collectedSamples.isEmpty()

    // Save/load
    fun saveToFile(filesDir: File) {
        val file = File(filesDir, "training_data.csv")
        file.bufferedWriter().use { writer ->
            collectedSamples.forEach { sample ->
                writer.write("${sample.features.joinToString(",")},${sample.label}\n")
            }
        }
    }

    fun loadFromFile(filesDir: File) {
        val file = File(filesDir, "training_data.csv")
        if (!file.exists()) return
        file.forEachLine { line ->
            val parts = line.split(",")
            if (parts.size == 8) {  // 7 features + label
                val features = FloatArray(7) { parts[it].toFloat() }
                val label = parts[7]
                val sample = TrainingSample(features, label, true)
                trainingData.add(sample)
                collectedSamples.add(sample)
            }
        }
        if (trainingData.isNotEmpty()) isTrained = true
    }

    private fun euclideanDistance(a: FloatArray, b: FloatArray): Float {
        return sqrt(a.indices.sumOf { i ->
            ((a[i] - b[i]) * (a[i] - b[i])).toDouble()
        }.toFloat())
    }

    fun trainTestSplit(testRatio: Float = 0.2f): Pair<Float, Map<String, Map<String, Int>>> {
        // STEP 1: Shuffle and split
        val shuffled = collectedSamples.shuffled()
        val testSize = (shuffled.size * testRatio).toInt()
        val testSet  = shuffled.take(testSize)
        val trainSet = shuffled.drop(testSize)

        // STEP 2: Train on train set
        val tempTraining = trainSet.map { it.copy(isTrained = true) }

        // STEP 3: Test on test set
        var correct = 0
        // confusion matrix: actual -> predicted -> count
        val confusion = mutableMapOf<String, MutableMap<String, Int>>()

        testSet.forEach { sample ->
            // classify using tempTraining
            val distances = tempTraining
                .map { Pair(euclideanDistance(sample.features, it.features), it.label) }
            val kNearest = distances.sortedBy { it.first }.take(k)
            val votes = kNearest.groupingBy { it.second }.eachCount()
            val predicted = votes.maxByOrNull { it.value }?.key ?: "idle"
            val actual = sample.label

            if (predicted == actual) correct++

            // update confusion matrix
            confusion.getOrPut(actual) { mutableMapOf() }
                .merge(predicted, 1, Int::plus)
        }

        // STEP 4: Compute accuracy
        val accuracy = if (testSet.isEmpty()) 0f
        else correct.toFloat() / testSet.size

        return Pair(accuracy, confusion)
    }
}