package com.example.simplesensor.wifi.localization

import com.example.simplesensor.wifi.data.WifiTrainingCsvReader
import com.example.simplesensor.wifi.model.RssReading
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

data class WifiScanSample(
    val cell: String,
    val timestampMs: Long,
    val readings: List<RssReading>
)

data class WifiLocalizationBuildResult(
    val model: WifiLocalizationModel,
    val summary: String
)

data class WifiLocalizationPrediction(
    val bayesCell: String,
    val bayesProbabilities: Map<String, Double>,
    val knnCell: String,
    val knnNeighborSummary: String,
    val bssidSignature: List<String>,
    val bssidSignatureDetails: List<String>
)

class WifiLocalizationModel internal constructor(
    private val bayesModel: BayesianWifiModel,
    private val knnModel: KnnWifiModel,
    val buildSummary: String
) {

    fun predict(scans: List<WifiScanSample>): WifiLocalizationPrediction {
        val averagedReadings = WifiScanAverager.average(scans)
        val bayesPrediction = bayesModel.predict(averagedReadings)
        val knnPrediction = knnModel.predict(averagedReadings)
        return WifiLocalizationPrediction(
            bayesCell = bayesPrediction.cell,
            bayesProbabilities = bayesPrediction.probabilities,
            knnCell = knnPrediction.cell,
            knnNeighborSummary = knnPrediction.neighborSummary,
            bssidSignature = knnModel.signatureBssids,
            bssidSignatureDetails = knnModel.signatureDetails
        )
    }
}

class WifiLocalizationModelBuilder {

    fun build(csvFile: File): WifiLocalizationBuildResult {
        val scansByCell = WifiTrainingCsvReader.readFreshCellScans(csvFile).toSortedMap()
        val cells = scansByCell.keys.toList()
        if (cells.size < MIN_CELLS) {
            throw IllegalStateException(
                "Need fresh scans for at least $MIN_CELLS cells. Found ${cells.size} usable cells."
            )
        }
        val insufficientCells = scansByCell
            .filterValues { scans -> scans.size < MIN_SCANS_PER_CELL }
            .map { (cell, scans) -> "$cell=${scans.size}" }
        if (insufficientCells.isNotEmpty()) {
            throw IllegalStateException(
                "Need at least $MIN_SCANS_PER_CELL fresh scans per collected cell. " +
                    "Collect more for: ${insufficientCells.joinToString()}."
            )
        }

        val split = TrainTestSplitter.split(scansByCell)
        val bayesModel = BayesianWifiModel.train(split.trainScans, cells)
        val knnModel = KnnWifiModel.train(split.trainScans)
        val bayesAccuracy = split.testScans.accuracy { scan -> bayesModel.predict(scan.readings).cell }
        val knnAccuracy = split.testScans.accuracy { scan -> knnModel.predict(scan.readings).cell }
        val summary = buildString {
            appendLine("Wi-Fi model built from fresh scans")
            appendLine("Cells: ${cells.joinToString()}")
            appendLine("Train scans:")
            cells.forEach { cell -> appendLine("  $cell=${split.trainScans.countCell(cell)}") }
            appendLine("Test scans:")
            cells.forEach { cell -> appendLine("  $cell=${split.testScans.countCell(cell)}") }
            appendLine("Bayes test accuracy: ${bayesAccuracy.percentString()}")
            appendLine("KNN test accuracy: ${knnAccuracy.percentString()}")
            appendLine("KNN filter: alpha-trimmed RSS, reliable/discriminative top ${knnModel.signatureBssids.size}")
            appendLine("KNN signature BSSIDs:")
            knnModel.signatureDetails.forEach { detail -> appendLine("  $detail") }
        }

        return WifiLocalizationBuildResult(
            model = WifiLocalizationModel(bayesModel, knnModel, summary),
            summary = summary
        )
    }

    private fun List<WifiScanSample>.accuracy(predict: (WifiScanSample) -> String): Double {
        if (isEmpty()) {
            return 0.0
        }
        val correct = count { scan -> predict(scan) == scan.cell }
        return correct.toDouble() / size.toDouble()
    }

    private fun List<WifiScanSample>.countCell(cell: String): Int {
        return count { scan -> scan.cell == cell }
    }

    private fun Double.percentString(): String {
        return "${(this * 100.0).toInt()}%"
    }

    private companion object {
        const val MIN_CELLS = 2
        const val MIN_SCANS_PER_CELL = 3
    }
}

private data class TrainTestSplit(
    val trainScans: List<WifiScanSample>,
    val testScans: List<WifiScanSample>
)

private object TrainTestSplitter {

    fun split(scansByCell: Map<String, List<WifiScanSample>>): TrainTestSplit {
        val trainScans = mutableListOf<WifiScanSample>()
        val testScans = mutableListOf<WifiScanSample>()
        scansByCell.toSortedMap().forEach { (_, scans) ->
            val sortedScans = scans.sortedBy { scan -> scan.timestampMs }
            sortedScans.forEachIndexed { index, scan ->
                if (index % TEST_INTERVAL == 0) {
                    testScans.add(scan)
                } else {
                    trainScans.add(scan)
                }
            }
        }
        return TrainTestSplit(trainScans = trainScans, testScans = testScans)
    }

    private const val TEST_RATIO = 0.2
    private const val TEST_INTERVAL = 5
}

internal data class BayesPrediction(
    val cell: String,
    val probabilities: Map<String, Double>
)

internal class BayesianWifiModel(
    private val cells: List<String>,
    private val likelihoods: Map<String, Map<String, Map<Int, Int>>>,
    private val binCountsByBssid: Map<String, Set<Int>>
) {

    fun predict(readings: List<RssReading>): BayesPrediction {
        val logScores = cells.associateWith { cell ->
            var score = ln(1.0 / cells.size.toDouble())
            readings.forEach { reading ->
                val bin = binRssi(reading.rssiDbm)
                val countsByBin = likelihoods[cell]?.get(reading.bssid).orEmpty()
                val totalCount = countsByBin.values.sum()
                val binSpace = maxOf(binCountsByBssid[reading.bssid]?.size ?: 0, MIN_BIN_SPACE)
                val binCount = countsByBin[bin] ?: 0
                val probability = (binCount + SMOOTHING_ALPHA) / (totalCount + SMOOTHING_ALPHA * binSpace)
                score += ln(probability)
            }
            score
        }

        val maxLog = logScores.values.max()
        val expScores = logScores.mapValues { (_, logScore) -> exp(logScore - maxLog) }
        val normalizer = expScores.values.sum()
        val probabilities = expScores.mapValues { (_, score) -> score / normalizer }
        val predictedCell = probabilities.maxWith(
            compareBy<Map.Entry<String, Double>> { entry -> entry.value }.thenByDescending { entry -> entry.key }
        ).key
        return BayesPrediction(
            cell = predictedCell,
            probabilities = probabilities.toSortedMap()
        )
    }

    companion object {
        fun train(scans: List<WifiScanSample>, cells: List<String>): BayesianWifiModel {
            val likelihoods = mutableMapOf<String, MutableMap<String, MutableMap<Int, Int>>>()
            val binsByBssid = mutableMapOf<String, MutableSet<Int>>()
            scans.forEach { scan ->
                val cellMap = likelihoods.getOrPut(scan.cell) { mutableMapOf() }
                scan.readings.forEach { reading ->
                    val bin = binRssi(reading.rssiDbm)
                    binsByBssid.getOrPut(reading.bssid) { mutableSetOf() }.add(bin)
                    val bssidMap = cellMap.getOrPut(reading.bssid) { mutableMapOf() }
                    bssidMap[bin] = (bssidMap[bin] ?: 0) + 1
                }
            }
            return BayesianWifiModel(cells = cells, likelihoods = likelihoods, binCountsByBssid = binsByBssid)
        }

        private const val RSS_BIN_SIZE_DBM = 5
        private const val MIN_BIN_SPACE = 12
        private const val SMOOTHING_ALPHA = 1.0

        fun binRssi(rssiDbm: Int): Int {
            return Math.floorDiv(rssiDbm, RSS_BIN_SIZE_DBM) * RSS_BIN_SIZE_DBM
        }
    }
}

internal data class KnnPrediction(
    val cell: String,
    val neighborSummary: String
)

internal class KnnWifiModel(
    private val signatureFeatures: List<KnnAccessPointFeature>,
    private val trainVectors: List<KnnVector>
) {
    val signatureBssids: List<String> = signatureFeatures.map { feature -> feature.bssid }
    val signatureDetails: List<String> = signatureFeatures.map { feature -> feature.format() }

    fun predict(readings: List<RssReading>): KnnPrediction {
        val vector = readings.toVector(signatureBssids)
        val neighbors = trainVectors
            .map { trainVector ->
                trainVector.cell to euclideanDistance(vector, trainVector.values)
            }
            .sortedBy { (_, distance) -> distance }
            .take(K)
        val predictedCell = neighbors
            .groupingBy { (cell, _) -> cell }
            .eachCount()
            .maxWith(compareBy<Map.Entry<String, Int>> { entry -> entry.value }.thenBy { entry -> -neighbors.firstDistance(entry.key) })
            .key
        val summary = neighbors.joinToString(separator = "\n") { (cell, distance) ->
            "$cell distance=${"%.1f".format(distance)}"
        }
        return KnnPrediction(cell = predictedCell, neighborSummary = summary)
    }

    companion object {
        fun train(scans: List<WifiScanSample>): KnnWifiModel {
            val signatureFeatures = selectSignatureFeatures(scans)
            val signatureBssids = signatureFeatures.map { feature -> feature.bssid }
            val trainVectors = scans.map { scan ->
                KnnVector(cell = scan.cell, values = scan.readings.toVector(signatureBssids))
            }
            return KnnWifiModel(signatureFeatures = signatureFeatures, trainVectors = trainVectors)
        }

        private const val SIGNATURE_SIZE = 10
        private const val K = 3
        private const val MISSING_RSSI_DBM = -100
        private const val MIN_OBSERVED_SCANS = 3
        private const val MIN_SINGLE_CELL_SCANS = 4

        private fun List<RssReading>.toVector(signatureBssids: List<String>): List<Double> {
            val readingsByBssid = groupBy { reading -> reading.bssid }
            return signatureBssids.map { bssid ->
                readingsByBssid[bssid]
                    ?.map { reading -> reading.rssiDbm }
                    ?.stableRssi()
                    ?.toDouble()
                    ?: MISSING_RSSI_DBM.toDouble()
            }
        }

        private fun selectSignatureFeatures(scans: List<WifiScanSample>): List<KnnAccessPointFeature> {
            val allBssidReadings = scans
                .flatMap { scan -> scan.readings.map { reading -> scan to reading } }
                .groupBy { (_, reading) -> reading.bssid }

            val features = allBssidReadings.mapNotNull { (bssid, scanReadings) ->
                val scanKeys = scanReadings
                    .map { (scan, _) -> scan.cell to scan.timestampMs }
                    .distinct()
                val cellsSeen = scanKeys.map { (cell, _) -> cell }.distinct().sorted()
                val observedScanCount = scanKeys.size
                val isReliable = observedScanCount >= MIN_OBSERVED_SCANS &&
                    (cellsSeen.size > 1 || observedScanCount >= MIN_SINGLE_CELL_SCANS)
                if (!isReliable) {
                    return@mapNotNull null
                }

                val cellRssi = scanReadings
                    .groupBy { (scan, _) -> scan.cell }
                    .mapValues { (_, values) -> values.map { (_, reading) -> reading.rssiDbm }.stableRssi() }
                val separationScore = if (cellRssi.size > 1) {
                    cellRssi.values.max() - cellRssi.values.min()
                } else {
                    0
                }
                val frequencyMHz = scanReadings
                    .groupingBy { (_, reading) -> reading.frequencyMHz }
                    .eachCount()
                    .maxBy { (_, count) -> count }
                    .key

                KnnAccessPointFeature(
                    bssid = bssid,
                    frequencyMHz = frequencyMHz,
                    observedScanCount = observedScanCount,
                    cellsSeen = cellsSeen,
                    separationScore = separationScore
                )
            }

            if (features.isEmpty()) {
                throw IllegalStateException("No reliable BSSIDs found for KNN. Collect more fresh scans per cell.")
            }

            return features
                .sortedWith(
                    compareByDescending<KnnAccessPointFeature> { feature -> feature.separationScore }
                        .thenByDescending { feature -> feature.observedScanCount }
                        .thenBy { feature -> feature.bssid }
                )
                .take(SIGNATURE_SIZE)
        }

        private fun euclideanDistance(left: List<Double>, right: List<Double>): Double {
            return sqrt(left.zip(right).sumOf { (l, r) -> (l - r).pow(2.0) })
        }

        private fun List<Pair<String, Double>>.firstDistance(cell: String): Double {
            return firstOrNull { (neighborCell, _) -> neighborCell == cell }?.second ?: Double.MAX_VALUE
        }
    }
}

internal data class KnnAccessPointFeature(
    val bssid: String,
    val frequencyMHz: Int,
    val observedScanCount: Int,
    val cellsSeen: List<String>,
    val separationScore: Int
) {
    fun format(): String {
        val band = if (frequencyMHz >= FIVE_GHZ_MIN_MHZ) "5 GHz" else "2.4 GHz"
        return "$bssid $band scans=$observedScanCount sep=${separationScore}dB cells=${cellsSeen.joinToString("/")}"
    }

    private companion object {
        const val FIVE_GHZ_MIN_MHZ = 4_900
    }
}

internal data class KnnVector(
    val cell: String,
    val values: List<Double>
)

private object WifiScanAverager {

    fun average(scans: List<WifiScanSample>): List<RssReading> {
        return scans
            .flatMap { scan -> scan.readings }
            .groupBy { reading -> reading.bssid }
            .map { (_, readings) ->
                val latest = readings.maxBy { reading -> reading.timestampMs }
                latest.copy(rssiDbm = readings.map { reading -> reading.rssiDbm }.stableRssi())
            }
            .sortedByDescending { reading -> reading.rssiDbm }
    }
}

internal fun List<Int>.stableRssi(): Int {
    if (isEmpty()) {
        return -100
    }

    val sortedValues = sorted()
    if (sortedValues.size < MIN_ALPHA_TRIM_SAMPLE_COUNT) {
        return sortedValues[sortedValues.size / 2]
    }

    val trimCount = (sortedValues.size * ALPHA_TRIM_FRACTION).toInt()
    val trimmedValues = sortedValues.drop(trimCount).dropLast(trimCount).ifEmpty { sortedValues }
    return trimmedValues.average().toInt()
}

private const val ALPHA_TRIM_FRACTION = 0.2
private const val MIN_ALPHA_TRIM_SAMPLE_COUNT = 5
