package cc.ysocial.shared.api

import cc.ysocial.shared.contract.LegalCategory
import cc.ysocial.shared.contract.ReportInput
import cc.ysocial.shared.contract.ReportReason
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ReportsApiTest {

    private val bodies = mutableListOf<String>()

    private fun api(answer: String) = ReportsApi(
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { request ->
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/reports", request.url.encodedPath)
                bodies += request.body.toByteArray().decodeToString()
                respond(answer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
            RetryPolicy(baseDelayMs = 0),
        ),
    )

    @Test
    fun reportsAPostAndLeavesLegalFieldsOutUnlessIllegal() = runTest {
        val api = api("""{"status": "reported", "reference": "r1"}""")
        val result = api.reportPost("p1", ReportInput(ReportReason.SelfHarm, " look ", LegalCategory.Fraud, goodFaith = true))
        assertEquals("r1", result.reference)
        assertFalse(result.alreadyReported)
        api.reportPost("p1", ReportInput(ReportReason.Illegal, "x".repeat(30), LegalCategory.Fraud, goodFaith = true))
        assertEquals(
            listOf(
                """{"reason":"self_harm","details":"look","target":{"type":"post","id":"p1"}}""",
                """{"reason":"illegal","details":"${"x".repeat(30)}","target":{"type":"post","id":"p1"},"legalGround":"fraud","goodFaith":true}""",
            ),
            bodies,
        )
    }

    @Test
    fun aRepeatedReportHasNoReference() = runTest {
        val result = api("""{"status": "already_reported", "reference": null}""").reportPost("p1", ReportInput(ReportReason.Spam))
        assertTrue(result.alreadyReported)
        assertEquals(null, result.reference)
    }

    @Test
    fun incompleteReportsAreNotSent() = runTest {
        assertFalse(ReportInput(ReportReason.Other, "  ").isComplete)
        assertTrue(ReportInput(ReportReason.Other, "because").isComplete)
        assertFalse(ReportInput(ReportReason.Illegal, "x".repeat(30)).isComplete)
        assertFalse(ReportInput(ReportReason.Illegal, "x".repeat(29), goodFaith = true).isComplete)
        assertFalse(ReportInput(ReportReason.Spam, "x".repeat(1001)).isComplete)
        assertFailsWith<IllegalArgumentException> { api("{}").reportPost("p1", ReportInput(ReportReason.Other)) }
        assertTrue(bodies.isEmpty())
    }
}
