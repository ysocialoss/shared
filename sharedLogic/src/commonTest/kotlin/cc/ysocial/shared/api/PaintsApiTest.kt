package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import cc.ysocial.shared.contract.PaintDefinition
import cc.ysocial.shared.contract.PaintStop
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class PaintsApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = PaintsApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    @Test
    fun paintsDecodesBothKindsAndDropsInvalidPaints() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.example.com/api/paints", request.url.toString())
            respond(
                """
                {"paints": [
                  {"id": "sunset", "name": "Sunset", "isFree": true, "owned": true,
                   "definition": {"kind": "linear", "angle": 90, "interpolation": "step",
                                  "stops": [{"color": "#ff0000", "at": 0}, {"color": "#0000ff", "at": 1}]}},
                  {"id": "orb", "name": "Orb", "isFree": false, "owned": false,
                   "definition": {"kind": "radial", "shape": "ellipse",
                                  "stops": [{"color": "#000000", "at": 0}, {"color": "#FFFFFF", "at": 1}]}},
                  {"id": "one-stop", "name": "Too few stops", "isFree": true, "owned": false,
                   "definition": {"kind": "linear", "angle": 0, "stops": [{"color": "#000000", "at": 0}]}},
                  {"id": "bad-color", "name": "Bad color", "isFree": true, "owned": false,
                   "definition": {"kind": "radial", "shape": "circle",
                                  "stops": [{"color": "red", "at": 0}, {"color": "#000000", "at": 1}]}},
                  {"id": "future", "name": "Unknown kind", "isFree": true, "owned": false,
                   "definition": {"kind": "conic", "stops": []}}
                ]}
                """,
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        val stops = listOf(PaintStop("#ff0000", 0.0), PaintStop("#0000ff", 1.0))
        assertEquals(
            listOf(
                CatalogPaint(
                    id = "sunset",
                    name = "Sunset",
                    definition = PaintDefinition.Linear(90.0, stops, PaintDefinition.Interpolation.STEP),
                    isFree = true,
                    owned = true,
                ),
                CatalogPaint(
                    id = "orb",
                    name = "Orb",
                    definition = PaintDefinition.Radial(
                        PaintDefinition.Shape.ELLIPSE,
                        listOf(PaintStop("#000000", 0.0), PaintStop("#FFFFFF", 1.0)),
                    ),
                    isFree = false,
                    owned = false,
                ),
            ),
            api.paints(),
        )
    }

    @Test
    fun setPaintSendsPutWithPaintId() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("https://api.example.com/api/paints/me", request.url.toString())
            assertEquals("""{"paintId":"sunset"}""", request.body.toByteArray().decodeToString())
            respond("""{"paintId":"sunset"}""", HttpStatusCode.OK, jsonHeaders)
        }

        assertEquals("sunset", api.setPaint("sunset"))
    }

    @Test
    fun setPaintSendsExplicitNullToRemoveThePaint() = runTest {
        val api = api { request ->
            assertEquals("""{"paintId":null}""", request.body.toByteArray().decodeToString())
            respond("""{"paintId":null}""", HttpStatusCode.OK, jsonHeaders)
        }

        assertEquals(null, api.setPaint(null))
    }

    @Test
    fun errorBodyBecomesApiErrorAndWritesAreNotRetried() = runTest {
        var calls = 0
        val api = api {
            calls++
            respond("""{"error":"paint_not_owned"}""", HttpStatusCode.Forbidden, jsonHeaders)
        }

        val error = assertFailsWith<ApiError> { api.setPaint("orb") }
        assertEquals(403, error.status)
        assertEquals("paint_not_owned", error.code)
        assertEquals("PUT /api/paints/me", error.endpoint)
        assertEquals(1, calls)
    }

    @Test
    fun transientGetFailuresAreRetried() = runTest {
        var calls = 0
        val api = api {
            if (++calls < 3) respond("<html>bad gateway</html>", HttpStatusCode.BadGateway)
            else respond("""{"paints":[]}""", HttpStatusCode.OK, jsonHeaders)
        }

        assertEquals(emptyList(), api.paints())
        assertEquals(3, calls)
    }

    @Test
    fun nonJsonErrorBodyBecomesUnexpectedResponse() = runTest {
        val api = api { respond("<html>nope</html>", HttpStatusCode.NotFound) }

        val error = assertFailsWith<ApiError> { api.paints() }
        assertEquals(404, error.status)
        assertEquals("unexpected_response", error.code)
    }

    @Test
    fun responseThatBreaksTheContractBecomesUnexpectedResponse() = runTest {
        val api = api { respond("""{"paintId": 42}""", HttpStatusCode.OK, jsonHeaders) }

        val error = assertFailsWith<ApiError> { api.setPaint("sunset") }
        assertEquals("unexpected_response", error.code)
    }
}
