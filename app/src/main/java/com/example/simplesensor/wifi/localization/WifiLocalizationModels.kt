package com.example.simplesensor.wifi.localization

import android.content.Context
import android.util.Log
import com.example.simplesensor.wifi.data.WifiTrainingCsvReader
import com.example.simplesensor.wifi.model.RssReading
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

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
    val bayesMode: String,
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

    fun predict(scans: List<WifiScanSample>, useParallel: Boolean = false): WifiLocalizationPrediction {
        val averagedReadings = WifiScanAverager.average(scans)

        val bayesPrediction = if (useParallel) {
            bayesModel.parallelPredict(scans)
        } else {
            bayesModel.iterativePredict(scans)
        }

        val knnPrediction = knnModel.predict(averagedReadings)
        return WifiLocalizationPrediction(
            bayesCell = bayesPrediction.cell,
            bayesProbabilities = bayesPrediction.probabilities,
            bayesMode = if (useParallel) "parallel" else "serial",
            knnCell = knnPrediction.cell,
            knnNeighborSummary = knnPrediction.neighborSummary,
            bssidSignature = knnModel.signatureBssids,
            bssidSignatureDetails = knnModel.signatureDetails
        )
    }
}

class WifiLocalizationModelBuilder {

    fun build(csvFile: File, context: Context? = null): WifiLocalizationBuildResult {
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

        val existingPmf = if (context != null) {
            val jsonFile = File(context.filesDir, "pmf_tables.json")
            val csvIsNewer = csvFile.lastModified() > jsonFile.lastModified()
            if (!csvIsNewer && BayesianWifiModel.isSavedPmfCurrent(context)) {
                BayesianWifiModel.loadPmfFromJson(context)
            } else {
                null
            }
        } else {
            null
        }

        val bayesModel = if (existingPmf != null) {
            Log.d("WiFi", "CSV unchanged, loaded PMF from JSON")
            BayesianWifiModel(cells = cells, likelihoods = existingPmf)
        } else {
            Log.d("WiFi", "CSV updated, retraining from scratch")
            val trained = BayesianWifiModel.train(split.trainScans, cells)
            if (context != null) BayesianWifiModel.savePmfToJson(context, trained)
            trained
        }

        val knnModel = KnnWifiModel.train(split.trainScans)
        val bayesSerialAccuracy = split.testScans.accuracy { scan ->
            bayesModel.iterativePredict(listOf(scan)).cell
        }
        val bayesParallelAccuracy = split.testScans.accuracy { scan ->
            bayesModel.parallelPredict(listOf(scan)).cell
        }
        val knnAccuracy = split.testScans.accuracy { scan -> knnModel.predict(scan.readings).cell }

        val summary = buildString {
            appendLine("Wi-Fi model built from fresh scans")
            appendLine("Cells: ${cells.joinToString()}")
            appendLine("Train scans:")
            cells.forEach { cell -> appendLine("  $cell=${split.trainScans.countCell(cell)}") }
            appendLine("Test scans:")
            cells.forEach { cell -> appendLine("  $cell=${split.testScans.countCell(cell)}") }
            appendLine("Bayes serial accuracy:   ${bayesSerialAccuracy.percentString()}")
            appendLine("Bayes parallel accuracy: ${bayesParallelAccuracy.percentString()}")
            appendLine("Bayes filter: smoothed PMF, reliable/discriminative top BSSIDs")
            appendLine("KNN accuracy:            ${knnAccuracy.percentString()}")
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

private data class BayesAccessPointFeature(
    val bssid: String,
    val observedScanCount: Int,
    val separationScore: Int
)

internal class BayesianWifiModel(
    private val cells: List<String>,
    internal val likelihoods: Map<String, Map<String, Map<Int, Double>>>
) {
    private val modelBssids: Set<String> = likelihoods.values
        .flatMap { cellLikelihoods -> cellLikelihoods.keys }
        .toSet()

    // applying bayes for testing
    fun predict(readings: List<RssReading>): BayesPrediction {
        val bayesReadings = readings.filterForBayes()
        val logScores = cells.associateWith { cell ->

            //p(cell)
            var score = ln(1.0 / cells.size.toDouble())

            //p(rss/cell)
            bayesReadings.forEach { reading ->
                val bin = binRssi(reading.rssiDbm)
                val probability = probabilityFor(cell, reading.bssid, bin)
                score += ln(probability)
            }
            score
        }

        //convert log scores back to probabilities and make them sum to 1
        val maxLog = logScores.values.max()
        val expScores = logScores.mapValues { (_, logScore) -> exp(logScore - maxLog) }
        val total = expScores.values.sum()
        val probabilities = expScores.mapValues { (_, score) -> score / total }

        val predictedCell = probabilities.maxWith(
            compareBy<Map.Entry<String, Double>> { entry -> entry.value }
                .thenByDescending { entry -> entry.key }
        ).key

        return BayesPrediction(cell = predictedCell, probabilities = probabilities.toSortedMap())
    }

    //iterate over scans, updating prior each time, stop when confident enough
    fun iterativePredict(
        scans: List<WifiScanSample>,
        threshold: Double = 0.999,
        maxIterations: Int = 10
    ): BayesPrediction {

        var prior = cells.associateWith { 1.0 / cells.size }
        var result = BayesPrediction(cell = cells.first(), probabilities = prior)

        scans.take(maxIterations).forEachIndexed { index, scan ->
            val bayesReadings = scan.readings.filterForBayes()

            val logScores = cells.associateWith { cell ->
                var score = ln(prior[cell]!!)
                bayesReadings.forEach { reading ->
                    val bin = binRssi(reading.rssiDbm)
                    val probability = probabilityFor(cell, reading.bssid, bin)
                    score += ln(probability)
                }
                score
            }

            // normalise
            val maxLog = logScores.values.max()
            val expScores = logScores.mapValues { (_, logScore) -> exp(logScore - maxLog) }
            val total = expScores.values.sum()
            val probabilities = expScores.mapValues { (_, score) -> score / total }
            val predictedCell = probabilities.maxWith(
                compareBy<Map.Entry<String, Double>> { entry -> entry.value }
                    .thenByDescending { entry -> entry.key }
            ).key

            result = BayesPrediction(cell = predictedCell, probabilities = probabilities.toSortedMap())
            val maxProb = probabilities.values.max()

            Log.d("WiFi", "Scan ${index + 1}: prediction=$predictedCell confidence=${"%.3f".format(maxProb)}")

            if (maxProb >= threshold) {
                Log.d("WiFi", "Stopped: threshold reached at scan ${index + 1}")
                return result
            }

            prior = softenPosterior(probabilities)
        }

        return result
    }

    fun parallelPredict(
        scans: List<WifiScanSample>,
        maxIterations: Int = 10
    ): BayesPrediction {

        // uniform prior, same for every scan
        val uniformPrior = cells.associateWith { 1.0 / cells.size }

        // collect posteriors from each scan independently
        val allPosteriors = scans.take(maxIterations).map { scan ->
            val bayesReadings = scan.readings.filterForBayes()
            val logScores = cells.associateWith { cell ->
                var score = ln(uniformPrior[cell]!!)
                bayesReadings.forEach { reading ->
                    val bin = binRssi(reading.rssiDbm)
                    val probability = probabilityFor(cell, reading.bssid, bin)
                    score += ln(probability)
                }
                score
            }
            val maxLog = logScores.values.max()
            val expScores = logScores.mapValues { (_, logScore) -> exp(logScore - maxLog) }
            val total = expScores.values.sum()
            expScores.mapValues { (_, score) -> score / total }
        }

        // average all posteriors together
        val finalProbabilities = cells.associateWith { cell ->
            allPosteriors.map { it[cell]!! }.average()
        }.toSortedMap()

        val predictedCell = finalProbabilities.maxWith(
            compareBy<Map.Entry<String, Double>> { entry -> entry.value }
                .thenByDescending { entry -> entry.key }
        ).key

        return BayesPrediction(cell = predictedCell, probabilities = finalProbabilities)
    }

    private fun List<RssReading>.filterForBayes(): List<RssReading> {
        if (modelBssids.isEmpty()) {
            return emptyList()
        }
        return filter { reading -> reading.bssid in modelBssids }
            .sortedByDescending { reading -> reading.rssiDbm }
            .take(MAX_BAYES_READINGS_PER_SCAN)
    }

    private fun probabilityFor(cell: String, bssid: String, bin: Int): Double {
        val probabilitiesByBin = likelihoods[cell]?.get(bssid)
        if (probabilitiesByBin.isNullOrEmpty()) {
            return UNKNOWN_BSSID_PROBABILITY
        }

        return probabilitiesByBin[bin] ?: unseenBinProbability(probabilitiesByBin)
    }

    private fun unseenBinProbability(probabilitiesByBin: Map<Int, Double>): Double {
        val weakestKnownProbability = probabilitiesByBin.values.minOrNull() ?: UNKNOWN_BSSID_PROBABILITY
        return (weakestKnownProbability * UNSEEN_BIN_FRACTION)
            .coerceAtLeast(MIN_UNSEEN_BIN_PROBABILITY)
            .coerceAtMost(MAX_UNSEEN_BIN_PROBABILITY)
    }

    private fun softenPosterior(posterior: Map<String, Double>): Map<String, Double> {
        val uniformProbability = 1.0 / cells.size.toDouble()
        val softened = cells.associateWith { cell ->
            val posteriorProbability = posterior[cell] ?: uniformProbability
            (SERIAL_MEMORY_WEIGHT * posteriorProbability) +
                ((1.0 - SERIAL_MEMORY_WEIGHT) * uniformProbability)
        }
        val total = softened.values.sum()
        return softened.mapValues { (_, probability) -> probability / total }
    }

    companion object {

        //building pmf
        fun train(scans: List<WifiScanSample>, cells: List<String>): BayesianWifiModel {
            val selectedBssids = selectBayesBssids(scans)
            if (selectedBssids.isEmpty()) {
                throw IllegalStateException("No reliable BSSIDs found for Bayes. Collect more fresh scans per cell.")
            }

            val rawReadings = mutableMapOf<String, MutableMap<String, MutableList<Int>>>()
            scans.forEach { scan ->
                val cellMap = rawReadings.getOrPut(scan.cell) { mutableMapOf() }
                scan.readings.forEach { reading ->
                    if (reading.bssid in selectedBssids) {
                        cellMap.getOrPut(reading.bssid) { mutableListOf() }.add(reading.rssiDbm)
                    }
                }
            }

            val binsByBssid = rawReadings.values
                .flatMap { cellMap -> cellMap.entries }
                .groupBy({ (bssid, _) -> bssid }, { (_, readings) -> readings })
                .mapValues { (_, readingGroups) ->
                    readingGroups
                        .flatten()
                        .map(::binRssi)
                        .toSortedSet()
                }

            //pmf table/bssid cell
            val likelihoods = mutableMapOf<String, MutableMap<String, MutableMap<Int, Double>>>()
            cells.forEach { cell ->
                val cellMap = rawReadings[cell].orEmpty()
                val pmfForCell = mutableMapOf<String, MutableMap<Int, Double>>()
                selectedBssids.forEach { bssid ->
                    val rssiReadings = cellMap[bssid].orEmpty()
                    val bssidBins = binsByBssid[bssid].orEmpty()
                    if (bssidBins.isEmpty()) {
                        return@forEach
                    }

                    //gather features after cleaning
                    val cleanReadings = rssiReadings.trimmed()

                    //(histogram)
                    val counts = mutableMapOf<Int, Int>()
                    cleanReadings.forEach { rssi ->
                        val bin = binRssi(rssi)
                        counts[bin] = (counts[bin] ?: 0) + 1
                    }

                    //get pmf
                    val total = counts.values.sum().toDouble() + SMOOTHING_ALPHA * bssidBins.size
                    pmfForCell[bssid] = bssidBins.associateWith { bin ->
                        ((counts[bin] ?: 0).toDouble() + SMOOTHING_ALPHA) / total
                    }.toMutableMap()
                }
                likelihoods[cell] = pmfForCell
            }

            //store pmf in phone
            return BayesianWifiModel(cells = cells, likelihoods = likelihoods)
        }

        private fun selectBayesBssids(scans: List<WifiScanSample>): Set<String> {
            return scans
                .flatMap { scan -> scan.readings.map { reading -> scan to reading } }
                .groupBy { (_, reading) -> reading.bssid }
                .mapNotNull { (bssid, scanReadings) ->
                    val scanKeys = scanReadings
                        .map { (scan, _) -> scan.cell to scan.timestampMs }
                        .distinct()
                    val cellsSeen = scanKeys.map { (cell, _) -> cell }.distinct()
                    val observedScanCount = scanKeys.size
                    val isReliable = observedScanCount >= MIN_BAYES_OBSERVED_SCANS &&
                        (cellsSeen.size > 1 || observedScanCount >= MIN_BAYES_SINGLE_CELL_SCANS)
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

                    BayesAccessPointFeature(
                        bssid = bssid,
                        observedScanCount = observedScanCount,
                        separationScore = separationScore
                    )
                }
                .sortedWith(
                    compareByDescending<BayesAccessPointFeature> { feature -> feature.separationScore }
                        .thenByDescending { feature -> feature.observedScanCount }
                        .thenBy { feature -> feature.bssid }
                )
                .take(BAYES_SIGNATURE_SIZE)
                .map { feature -> feature.bssid }
                .toSet()
        }



        //alpha trimming (20% trimmed)
        private fun List<Int>.trimmed(): List<Int> {
            if (size < MIN_READINGS_TO_TRIM) return this
            val sorted = sorted()
            val cutoff = (size * TRIM_FRACTION).toInt()
            return sorted.drop(cutoff).dropLast(cutoff).ifEmpty { sorted }
        }

        private const val BIN_SIZE_DBM = 5
        private const val TRIM_FRACTION = 0.2
        private const val MIN_READINGS_TO_TRIM = 5
        private const val SMOOTHING_ALPHA = 1.0
        private const val BAYES_SIGNATURE_SIZE = 12
        private const val MAX_BAYES_READINGS_PER_SCAN = 12
        private const val MIN_BAYES_OBSERVED_SCANS = 2
        private const val MIN_BAYES_SINGLE_CELL_SCANS = 3
        private const val UNKNOWN_BSSID_PROBABILITY = 0.02
        private const val MIN_UNSEEN_BIN_PROBABILITY = 0.01
        private const val MAX_UNSEEN_BIN_PROBABILITY = 0.05
        private const val UNSEEN_BIN_FRACTION = 0.5
        private const val SERIAL_MEMORY_WEIGHT = 0.8

        fun binRssi(rssiDbm: Int): Int {
            return Math.floorDiv(rssiDbm, BIN_SIZE_DBM) * BIN_SIZE_DBM
        }

        fun savePmfToJson(context: Context, model: BayesianWifiModel) {
            val gson = Gson()
            val json = gson.toJson(model.likelihoods)
            val file = File(context.filesDir, "pmf_tables.json")
            file.writeText(json)
            File(context.filesDir, "pmf_tables_version.txt").writeText(PMF_VERSION)
            Log.d("WiFi", "PMF saved to ${file.absolutePath}")
        }

        fun isSavedPmfCurrent(context: Context): Boolean {
            val versionFile = File(context.filesDir, "pmf_tables_version.txt")
            return versionFile.exists() && versionFile.readText() == PMF_VERSION
        }

        fun loadPmfFromJson(context: Context): Map<String, Map<String, Map<Int, Double>>>? {
            val file = File(context.filesDir, "pmf_tables.json")
            if (!file.exists()) return null
            val gson = Gson()

            // Gson loads Int keys as String, so we parse as String first then convert
            val type = object : TypeToken<Map<String, Map<String, Map<String, Double>>>>() {}.type
            val rawMap: Map<String, Map<String, Map<String, Double>>> = gson.fromJson(file.readText(), type)

            // convert String keys back to Int
            return rawMap.mapValues { (_, cellMap) ->
                cellMap.mapValues { (_, bssidMap) ->
                    bssidMap.mapKeys { (key, _) -> key.toInt() }
                }
            }
        }

        private const val PMF_VERSION = "bayes-smoothed-top-bssid-v1"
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
        val visibleBssids = readings.map { it.bssid }.toSet()
        val signatureVisible = signatureBssids.count { it in visibleBssids }
        Log.d("KNN", "Signature BSSIDs visible: $signatureVisible / ${signatureBssids.size}")
        signatureBssids.forEach { bssid ->
            val seen = if (bssid in visibleBssids) "SEEN" else "MISSING"
            Log.d("KNN", "  $bssid: $seen")
        }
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

        private const val SIGNATURE_SIZE = 20
        private const val K = 3
        private const val MISSING_RSSI_DBM = -100
        private const val MIN_OBSERVED_SCANS = 2
        private const val MIN_SINGLE_CELL_SCANS = 3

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
