package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ReportInput
import cc.ysocial.shared.contract.ReportResult
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope

/** [ReportsApi] for JS/TypeScript. See `AuthApi` for errors. */
@JsExport
@JsName("ReportsApi")
class ReportsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = ReportsApi(webClient())

        /**
         * Reports a post. [input] is `{ reason, details?, legalGround?, goodFaith? }` with the API's
         * values, e.g. `"spam"`. Resolves to `{ status, reference }`.
         */
        @JsStatic
        fun reportPost(postId: String, input: dynamic): Promise<dynamic> =
            scope.abortablePromise(null) {
                toPlain(ReportResult.serializer(), api.reportPost(postId, fromPlain(ReportInput.serializer(), input)))
            }
    }
}
