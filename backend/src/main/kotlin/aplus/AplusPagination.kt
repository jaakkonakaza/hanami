package fi.aalto.cs.hanami.aplus

import io.ktor.client.statement.HttpResponse
import io.ktor.http.URLBuilder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Serializable
internal data class AplusPagedResponse<T>(
    val count: Int,
    val next: String?,
    val previous: String?,
    val results: List<T>,
)

internal data class DecodedAplusPage<T>(
    val value: AplusPagedResponse<T>,
    val bytes: Long,
)

internal class AplusPagination(
    @PublishedApi internal val aplus: AplusClient,
    @PublishedApi internal val maxResponseBodyBytes: Int,
    @PublishedApi internal val maxPaginationBodyBytes: Long,
    @PublishedApi internal val maxPaginationPages: Int,
    @PublishedApi internal val maxPaginationResults: Int,
) {
    @PublishedApi
    internal data class NumberedPageRequest(
        val url: String,
        val pageNumber: Int,
        val expectedResults: Int,
    )

    suspend inline fun <reified R : Any> firstPage(
        response: HttpResponse,
        maxResults: Int,
    ): List<R> {
        require(maxResults > 0) { "A+ first-page result limit must be positive" }
        val resultLimit = minOf(maxResults, maxPaginationResults)
        val firstUrl =
            response.call.request.url
                .toString()
        val page = aplus.decodePage<R>(response, maxResponseBodyBytes.toLong()).value
        validateFirstPage(page, resultLimit, allowLargerCount = true)
        page.next?.let { aplus.resolvePageUrl(it, firstUrl) }
        return page.results
    }

    suspend inline fun <reified R : Any> allPages(
        firstResponse: HttpResponse,
        token: String,
        maxResults: Int,
    ): List<R> {
        require(maxResults > 0) { "A+ per-call pagination result limit must be positive" }
        val resultLimit = minOf(maxResults, maxPaginationResults)
        val firstUrl =
            firstResponse.call.request.url
                .toString()
        val firstPage = aplus.decodePage<R>(firstResponse, maxPaginationBodyBytes)
        validateFirstPage(firstPage.value, resultLimit, allowLargerCount = false)
        val firstNext = firstPage.value.next ?: return firstPage.value.results
        val numbered =
            numberedPageRequests(
                count = firstPage.value.count,
                pageSize = firstPage.value.results.size,
                firstNext = firstNext,
                firstUrl = firstUrl,
                resultLimit = resultLimit,
            )
        return if (numbered == null) {
            fetchSequential(firstPage, firstUrl, token, resultLimit)
        } else {
            fetchNumbered(firstPage, numbered, token, resultLimit)
        }
    }

    @PublishedApi
    internal suspend inline fun <reified R : Any> fetchSequential(
        firstPage: DecodedAplusPage<R>,
        firstUrl: String,
        token: String,
        resultLimit: Int,
    ): List<R> {
        val expectedCount = firstPage.value.count
        var currentUrl = firstUrl
        var consumedBytes = firstPage.bytes
        var page = firstPage.value
        val results = ArrayList<R>(expectedCount)
        val visited = mutableSetOf(firstUrl)
        var pages = 1
        while (true) {
            if (page.results.size > resultLimit - results.size) {
                throw AplusException("A+ pagination returned too many results")
            }
            results.addAll(page.results)
            validateAggregateProgress(results.size, expectedCount, page.next)
            val next = page.next ?: return results
            if (pages >= maxPaginationPages) throw AplusException("A+ pagination returned too many pages")
            val nextUrl = aplus.resolvePageUrl(next, currentUrl)
            if (!visited.add(nextUrl)) throw AplusException("A+ pagination returned a cycle")
            val remaining = maxPaginationBodyBytes - consumedBytes
            if (remaining <= 0) throw AplusException("A+ pagination response is too large")
            val nextPage = aplus.decodePage<R>(aplus.get(nextUrl, token), remaining)
            consumedBytes += nextPage.bytes
            validateContinuationPage(nextPage.value, expectedCount)
            page = nextPage.value
            currentUrl = nextUrl
            pages += 1
        }
    }

    @PublishedApi
    internal suspend inline fun <reified R : Any> fetchNumbered(
        firstPage: DecodedAplusPage<R>,
        requests: List<NumberedPageRequest>,
        token: String,
        resultLimit: Int,
    ): List<R> {
        val consumedBytes = AtomicLong(firstPage.bytes)
        val consumedResults = AtomicInteger(firstPage.value.results.size)
        val pages =
            coroutineScope {
                requests
                    .map { request ->
                        async {
                            val decoded =
                                aplus.decodePage<R>(
                                    aplus.get(request.url, token),
                                    maxResponseBodyBytes.toLong(),
                                )
                            if (consumedBytes.addAndGet(decoded.bytes) > maxPaginationBodyBytes) {
                                throw AplusException("A+ pagination response is too large")
                            }
                            if (consumedResults.addAndGet(decoded.value.results.size) > resultLimit) {
                                throw AplusException("A+ pagination returned too many results")
                            }
                            validateNumberedPage(
                                decoded.value,
                                request,
                                expectedCount = firstPage.value.count,
                                totalPages = requests.size + 1,
                            )
                            decoded.value
                        }
                    }.awaitAll()
            }
        val results = ArrayList<R>(firstPage.value.count)
        results.addAll(firstPage.value.results)
        pages.forEach { results.addAll(it.results) }
        if (results.size != firstPage.value.count) {
            throw AplusException("A+ pagination returned an incomplete result set")
        }
        return results
    }

    @PublishedApi
    internal fun numberedPageRequests(
        count: Int,
        pageSize: Int,
        firstNext: String,
        firstUrl: String,
        resultLimit: Int,
    ): List<NumberedPageRequest>? {
        if (pageSize <= 0) return null
        val secondUrl = aplus.resolvePageUrl(firstNext, firstUrl)
        val secondPage = URLBuilder(secondUrl).parameters["page"]?.toIntOrNull() ?: return null
        if (secondPage != 2) return null
        val totalPages = ((count.toLong() + pageSize - 1L) / pageSize).toInt()
        if (totalPages <= 1) throw AplusException("A+ pagination returned inconsistent page metadata")
        if (count > resultLimit) throw AplusException("A+ pagination returned too many results")
        if (totalPages > maxPaginationPages) throw AplusException("A+ pagination returned too many pages")
        return (2..totalPages).map { pageNumber ->
            val expectedResults =
                if (pageNumber < totalPages) {
                    pageSize
                } else {
                    count - pageSize * (totalPages - 1)
                }
            NumberedPageRequest(
                url = URLBuilder(secondUrl).apply { parameters["page"] = pageNumber.toString() }.buildString(),
                pageNumber = pageNumber,
                expectedResults = expectedResults,
            )
        }
    }

    @PublishedApi
    internal fun <R> validateFirstPage(
        page: AplusPagedResponse<R>,
        resultLimit: Int,
        allowLargerCount: Boolean,
    ) {
        val invalidCount = page.count < 0 || page.results.size > page.count
        val invalidNavigation = page.previous != null || ((page.results.size < page.count) != (page.next != null))
        val invalidContents = page.results.isEmpty() && page.count > 0
        if (invalidCount || invalidNavigation || invalidContents) {
            throw AplusException("A+ pagination returned inconsistent page metadata")
        }
        if ((!allowLargerCount && page.count > resultLimit) || page.results.size > resultLimit) {
            throw AplusException("A+ pagination returned too many results")
        }
    }

    @PublishedApi
    internal fun <R> validateContinuationPage(
        page: AplusPagedResponse<R>,
        expectedCount: Int,
    ) {
        if (page.count != expectedCount || page.results.isEmpty() || page.results.size > expectedCount) {
            throw AplusException("A+ pagination returned inconsistent page metadata")
        }
    }

    @PublishedApi
    internal fun validateAggregateProgress(
        resultCount: Int,
        expectedCount: Int,
        next: String?,
    ) {
        if (resultCount > expectedCount || ((resultCount < expectedCount) != (next != null))) {
            throw AplusException("A+ pagination returned an incomplete result set")
        }
    }

    @PublishedApi
    internal fun <R> validateNumberedPage(
        page: AplusPagedResponse<R>,
        request: NumberedPageRequest,
        expectedCount: Int,
        totalPages: Int,
    ) {
        validateContinuationPage(page, expectedCount)
        val hasNext = request.pageNumber < totalPages
        if (page.results.size != request.expectedResults || (page.next != null) != hasNext) {
            throw AplusException("A+ pagination returned inconsistent numbered page metadata")
        }
        page.next?.let { next ->
            val resolved = aplus.resolvePageUrl(next, request.url)
            val nextPage = URLBuilder(resolved).parameters["page"]?.toIntOrNull()
            if (nextPage != request.pageNumber + 1) {
                throw AplusException("A+ pagination returned inconsistent numbered page metadata")
            }
        }
    }
}
