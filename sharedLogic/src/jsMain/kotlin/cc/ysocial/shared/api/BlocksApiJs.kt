package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BlockState
import cc.ysocial.shared.contract.BlockedUsers
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import web.abort.AbortSignal

/** [BlocksApi] for JS/TypeScript. See `AuthApi` for errors and aborts. */
@JsExport
@JsName("BlocksApi")
class BlocksApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = BlocksApi(webClient())

        /** Resolves to `{ users }`: who the viewer blocked, last blocked first. */
        @JsStatic
        fun blocked(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(BlockedUsers.serializer(), api.blocked()) }

        /** Resolves to `{ blocking }`. */
        @JsStatic
        fun block(handle: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(BlockState.serializer(), api.block(handle)) }

        /** Resolves to `{ blocking }`. */
        @JsStatic
        fun unblock(handle: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(BlockState.serializer(), api.unblock(handle)) }
    }
}
