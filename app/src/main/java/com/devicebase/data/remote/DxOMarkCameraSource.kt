package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads actual DXOMARK smartphone camera-test articles.
 *
 * The reviews directory is paginated independently of the camera ranking.
 * We first try the predictable article URL (the common DXOMARK permalink),
 * then search the directory pages for an exact model-title match. Scores stay
 * on DXOMARK's native scale and are never averaged with other providers.
 */
class DxOMarkCameraSource {
    private val positiveCache = ConcurrentHashMap<String, Map<String, String>>()

    suspend fun fetch(device: Device): Device? = withContext(Dispatchers.IO) {
        val cacheKey = normalize(device.fullName)
        positiveCache[cacheKey]?.let { return@withContext applyScores(device, it) }

        val article = findCameraArticle(device) ?: return@withContext null
        val scores = parseCameraScores(article) ?: return@withContext null
        positiveCache[cacheKey] = scores
        applyScores(device, scores)
    }

    private suspend fun findCameraArticle(device: Device): Document? {
        val expected = modelTokens(device.fullName)
        if (expected.isEmpty()) return null

        // DXOMARK uses slugs such as /apple-iphone-17-camera-test/.
        val directSlug = slug(device.fullName) + "-camera-test"
        fetchDocument("$ARTICLE_BASE$directSlug/")?.let { document ->
            if (isExactModel(device.fullName, document.selectFirst("h1")?.text().orEmpty())) {
                return document
            }
        }

        // Fallback: search every page of the real "All smartphone tests"
        // directory. The directory includes camera, selfie, display and battery
        // tests, so only links explicitly labelled as camera tests are accepted.
        val firstPage = fetchDocument(REVIEWS_URL) ?: return null
        findMatchingCameraLink(firstPage, device.fullName)?.let { url ->
            return fetchDocument(url)
        }

        val maxPage = firstPage.select("a[href]")
            .mapNotNull { Regex("/page/(\\d+)/").find(it.attr("href"))?.groupValues?.getOrNull(1)?.toIntOrNull() }
            .maxOrNull()
            ?.coerceIn(1, MAX_DIRECTORY_PAGES)
            ?: 1
        if (maxPage <= 1) return null

        // Fetch a few listing pages concurrently; stop as soon as the exact
        // model is found. Only directory pages are fetched here, not every review.
        var page = 2
        while (page <= maxPage) {
            val pageNumbers = (page..minOf(page + PAGE_BATCH_SIZE - 1, maxPage)).toList()
            val documents = coroutineScope {
                pageNumbers.map { number ->
                    async(Dispatchers.IO) { number to fetchDocument("$REVIEWS_URL/page/$number/") }
                }.awaitAll()
            }
            for ((_, document) in documents) {
                if (document == null) continue
                val url = findMatchingCameraLink(document, device.fullName) ?: continue
                fetchDocument(url)?.let { article ->
                    if (isExactModel(device.fullName, article.selectFirst("h1")?.text().orEmpty())) {
                        return article
                    }
                }
            }
            page += PAGE_BATCH_SIZE
        }
        return null
    }

    private fun findMatchingCameraLink(document: Document, fullName: String): String? {
        return document.select("a[href]").firstOrNull { link ->
            val label = link.text().trim()
            label.contains("camera", ignoreCase = true) &&
                label.contains("test", ignoreCase = true) &&
                isExactModel(fullName, label)
        }?.absUrl("href")?.takeIf { it.startsWith("https://www.dxomark.com/") }
    }

    private fun parseCameraScores(document: Document): Map<String, String>? {
        val title = document.selectFirst("h1")?.text().orEmpty()
        if (title.isBlank()) return null
        val body = document.body()?.text().orEmpty()
        val titleIndex = body.indexOf(title, ignoreCase = true).takeIf { it >= 0 } ?: 0
        val relevantText = body.substring(titleIndex).take(2_500)

        // On DXOMARK camera-test pages the global score is printed immediately
        // before the "camera" label. Do not mistake unrelated ranking numbers
        // or the "BEST" use-case reference values for this device's score.
        val cameraScore = Regex("\\b(\\d{2,3})\\s+camera\\b", RegexOption.IGNORE_CASE)
            .find(relevantText)?.groupValues?.getOrNull(1)
            ?: return null

        val values = linkedMapOf("dxomark.cameraScore" to cameraScore)
        val scoringText = body.substringAfter("Scoring", "").take(5_000)
        Regex("\\b(\\d{2,3})\\s+Photo\\b", RegexOption.IGNORE_CASE)
            .find(scoringText)?.groupValues?.getOrNull(1)?.let { values["dxomark.photoScore"] = it }
        Regex("\\b(\\d{2,3})\\s+Video\\b", RegexOption.IGNORE_CASE)
            .find(scoringText)?.groupValues?.getOrNull(1)?.let { values["dxomark.videoScore"] = it }
        Regex("\\b(\\d{2,3})\\s+Zoom\\b", RegexOption.IGNORE_CASE)
            .find(scoringText)?.groupValues?.getOrNull(1)?.let { values["dxomark.zoomScore"] = it }
        Regex("\\b(\\d{2,3})\\s+Night\\b", RegexOption.IGNORE_CASE)
            .find(scoringText)?.groupValues?.getOrNull(1)?.let { values["dxomark.nightScore"] = it }
        return values
    }

    private fun applyScores(device: Device, values: Map<String, String>): Device =
        device.copy(
            benchmarks = device.benchmarks + values,
            fieldSources = device.fieldSources + values.keys.associateWith { "dxomark-measured" },
            sources = (device.sources + "DXOMARK camera tests").distinct()
        )

    private fun fetchDocument(url: String): Document? = runCatching {
        Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .timeout(12_000)
            .followRedirects(true)
            .get()
    }.getOrNull()

    private fun isExactModel(fullName: String, candidateTitle: String): Boolean {
        val expected = modelTokens(fullName)
        val actual = modelTokens(candidateTitle)
        if (expected.isEmpty() || actual.isEmpty() || !actual.containsAll(expected)) return false
        // Permit harmless article suffixes, but never confuse e.g. iPhone 17
        // with iPhone 17 Pro or a base model with its Ultra/Plus variant.
        val extras = actual - expected
        return extras.all { it in ALLOWED_TITLE_SUFFIXES }
    }

    private fun modelTokens(value: String): Set<String> =
        normalize(value).split(" ")
            .filter { it.length > 1 && it !in TITLE_STOP_WORDS }
            .toSet()

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun slug(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private companion object {
        const val REVIEWS_URL = "https://www.dxomark.com/category/smartphone-reviews/"
        const val ARTICLE_BASE = "https://www.dxomark.com/"
        const val MAX_DIRECTORY_PAGES = 100
        const val PAGE_BATCH_SIZE = 4
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
        val TITLE_STOP_WORDS = setOf("camera", "test", "results", "review", "smartphone")
        val ALLOWED_TITLE_SUFFIXES = setOf("5g", "global", "version")
    }
}
