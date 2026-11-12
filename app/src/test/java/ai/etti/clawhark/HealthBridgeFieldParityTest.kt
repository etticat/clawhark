package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HealthBridgeFieldParityTest {
    @Test
    fun presentationStatusMapsEverySharedLatestHealthField() {
        val latestFields = modelFields(
            source = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText(),
            className = "HealthMetricsLatest"
        )
        val statusFields = modelFields(
            source = File("src/main/java/ai/etti/clawhark/ClawHarkStatus.kt").readText(),
            className = "ClawHarkStatus"
        )
        val source = File("src/main/java/ai/etti/clawhark/HealthPresentationStatus.kt").readText()
        val directMappings = directFieldMappings(source, receiverName = "latestHealth")
        val transformedFields = setOf(
            "caloriesDelta",
            "caloriesDeltaWindowMs",
            "caloriesPerMin",
            "caloriesPerMinAtMs"
        )
        val sharedHealthFields = latestFields.intersect(statusFields).sorted()

        assertTrue(source.contains("caloriesMovementRate = CaloriesMovementRate("))
        assertTrue(source.contains("delta = latestHealth.caloriesDelta"))
        assertTrue(source.contains("deltaWindowMs = latestHealth.caloriesDeltaWindowMs"))
        assertTrue(source.contains("perMin = latestHealth.caloriesPerMin"))
        assertTrue(source.contains("perMinAtMs = latestHealth.caloriesPerMinAtMs"))
        val missing = sharedHealthFields.filter { field ->
            field !in transformedFields && directMappings[field] != field
        }

        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun evidenceProjectionMapsEverySharedHealthStatusField() {
        val latestFields = modelFields(
            source = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText(),
            className = "HealthMetricsLatest"
        )
        val statusFields = modelFields(
            source = File("src/main/java/ai/etti/clawhark/ClawHarkStatus.kt").readText(),
            className = "ClawHarkStatus"
        )
        val source = File("src/main/java/ai/etti/clawhark/HealthEvidenceEventFields.kt").readText()
        val directMappings = directFieldMappings(source, receiverName = "status")
        val transformedFields = setOf(
            "heartRateRejectedBpm",
            "stressPriorAgeMin",
            "stressPriorAgeMs",
            "stressPriorContributesToPhysiology",
            "stressPriorOriginalConfidence",
            "stressPriorRequiresFreshPhysiology",
            "stressPriorScore",
            "stressPriorSource",
            "stressPriorWeight",
            "stressScoreBlendedWithPrior",
            "stressLabel",
            "stressLevel",
            "stressShortText"
        )
        val sharedHealthFields = latestFields.intersect(statusFields).sorted()

        assertTrue(source.contains("heartRateRejectedBpm = rejectedHeartRateBpmDiagnosticOrNull("))
        assertTrue(source.contains("latest.stressPriorAudit = StressPriorAuditFields("))
        assertTrue(source.contains("scoreBlendedWithPrior = status.stressScoreBlendedWithPrior"))
        assertTrue(source.contains("score = status.stressPriorScore"))
        assertTrue(source.contains("weight = status.stressPriorWeight"))
        assertTrue(source.contains("ageMs = status.stressPriorAgeMs"))
        assertTrue(source.contains("ageMin = status.stressPriorAgeMin"))
        assertTrue(source.contains("source = status.stressPriorSource"))
        assertTrue(source.contains("originalConfidence = status.stressPriorOriginalConfidence"))
        assertTrue(source.contains("requiresFreshPhysiology = status.stressPriorRequiresFreshPhysiology"))
        assertTrue(source.contains("contributesToPhysiology = status.stressPriorContributesToPhysiology"))
        assertTrue(source.contains("stressShortText = status.stressScore"))
        assertTrue(source.contains("StressDisplayPolicy.latestStressShortText(it, status.stressConfidence)"))
        val missing = sharedHealthFields.filter { field ->
            field !in transformedFields && directMappings[field] != field
        }

        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun healthTrackingStatusIsMappedAcrossDifferentModelFieldNames() {
        val presentationSource = File("src/main/java/ai/etti/clawhark/HealthPresentationStatus.kt").readText()
        val evidenceSource = File("src/main/java/ai/etti/clawhark/HealthEvidenceEventFields.kt").readText()
        val statusSource = File("src/main/java/ai/etti/clawhark/ClawHarkStatus.kt").readText()

        assertTrue(statusSource.contains("val healthStatus: String"))
        assertTrue(statusSource.contains("healthStatus = json.optString(\"health_status\""))
        assertTrue(presentationSource.contains("healthStatus = latestHealth.status"))
        assertTrue(evidenceSource.contains("status = status.healthStatus"))
        assertTrue(evidenceSource.contains("""json.put("health_status", status.healthStatus)"""))
        assertTrue(evidenceSource.contains("""json.put("health_status", latest.status)"""))
    }

    private fun dataClassFields(source: String, className: String): Set<String> {
        val classStart = source.indexOf("data class $className(")
        assertTrue("$className data class not found", classStart >= 0)
        return dataClassFields(source, classStart)
    }

    private fun modelFields(source: String, className: String): Set<String> {
        val classStart = source.indexOf("data class $className(")
        assertTrue("$className data class not found", classStart >= 0)
        val fields = dataClassFields(source, classStart)
        val constructorClose = primaryConstructorClose(source, classStart)
        val bodyStart = source.indexOf('{', constructorClose)
        return if (bodyStart < 0) {
            fields
        } else {
            fields + topLevelBodyValFields(source.substring(bodyStart + 1, classBodyClose(source, bodyStart)))
        }
    }

    private fun dataClassFields(source: String, classStart: Int): Set<String> {
        return Regex("""\bval\s+(\w+)\s*:""")
            .findAll(primaryConstructorBody(source, classStart))
            .map { it.groupValues[1] }
            .toSet()
    }

    private fun primaryConstructorBody(source: String, classStart: Int): String {
        val openParen = source.indexOf('(', classStart)
        assertTrue("Primary constructor open paren not found", openParen >= 0)
        val closeParen = primaryConstructorClose(source, classStart)
        return source.substring(openParen + 1, closeParen)
    }

    private fun primaryConstructorClose(source: String, classStart: Int): Int {
        val openParen = source.indexOf('(', classStart)
        assertTrue("Primary constructor open paren not found", openParen >= 0)
        var depth = 0
        for (index in openParen until source.length) {
            when (source[index]) {
                '(' -> depth += 1
                ')' -> {
                    depth -= 1
                    if (depth == 0) return index
                }
            }
        }
        error("Primary constructor close paren not found")
    }

    private fun classBodyClose(source: String, bodyStart: Int): Int {
        var depth = 0
        for (index in bodyStart until source.length) {
            when (source[index]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return index
                }
            }
        }
        error("Class body close brace not found")
    }

    private fun topLevelBodyValFields(body: String): Set<String> {
        val fields = mutableSetOf<String>()
        var depth = 0
        val token = Regex("""\bval\s+(\w+)\s*:""")
        body.lineSequence().forEach { line ->
            if (depth == 0) {
                token.find(line)?.let { fields += it.groupValues[1] }
            }
            line.forEach { char ->
                when (char) {
                    '{' -> depth += 1
                    '}' -> depth -= 1
                }
            }
        }
        return fields
    }

    private fun directFieldMappings(source: String, receiverName: String): Map<String, String> {
        val receiver = Regex.escape(receiverName)
        return Regex("""(\w+)\s*=\s*$receiver\.(\w+)""")
            .findAll(source)
            .associate { it.groupValues[1] to it.groupValues[2] }
    }
}
