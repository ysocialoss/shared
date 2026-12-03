@file:OptIn(ExperimentalJsExport::class, ExperimentalTime::class)

package cc.ysocial.shared.contract

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Response of `GET /auth/me`: who is signed in, if anyone.
 *
 * ```
 * Anonymous                       { authenticated: false }
 * Onboarding (no handle yet)      { authenticated: true, needsOnboarding: true, ... }
 * Active                          { authenticated: true, needsOnboarding: false, ... }
 * ```
 */
@JsExport
@Serializable(with = SessionSerializer::class)
sealed class Session {

    @Serializable
    data object Anonymous : Session()

    /** Signed in with the identity provider, but no ysocial profile yet. */
    @Serializable
    data class Onboarding(
        /** The identity provider's picture, if any. */
        val avatarUrl: String?,
        val suggestedHandle: String,
        val suggestedDisplayName: String = "",
        /** Terms version the onboarding form must accept. */
        val termsVersion: String = "",
    ) : Session()

    /** Signed in with a profile. Check [pendingApproval] and [ban] before allowing writes. */
    @Serializable
    data class Active(
        val user: SessionUser,
        val avatarUrl: String?,
        val suggestedHandle: String,
        /** On the waitlist: can read but not post. */
        val pendingApproval: Boolean = false,
        val ban: Ban? = null,
        /** `false` when the current terms must be accepted again; `null` if unknown. */
        val termsCurrent: Boolean? = true,
        val termsVersion: String = "",
        /** The user still has to pick between a personalized and a chronological feed. */
        val feedChoiceNeeded: Boolean = false,
        /** Post translation is available for this user. */
        val translation: Boolean = false,
    ) : Session()
}

/** The signed-in user, with the settings only they can see. */
@JsExport
@Serializable
data class SessionUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String?,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val pronouns: String = "",
    val bannerUrl: String?,
    val bannerCrop: BannerCrop?,
    /** `null` means the default navigation. */
    @Serializable(with = NavigationItemsSerializer::class)
    val navigation: List<NavigationItem>? = null,
    val feedPersonalize: Boolean = true,
    val namePaintsDisabled: Boolean = false,
    val namePaintAnimationsDisabled: Boolean = false,
)

/** Why and when an account was banned. */
@JsExport
@Serializable
data class Ban(
    /** ISO 8601. A String rather than an Instant, which can't be exported to TypeScript. */
    val at: String,
    val reason: String?,
    val by: String?,
    val byProfileHandle: String? = null,
) {
    init {
        require(runCatching { Instant.parse(at) }.isSuccess) { "Ban time must be ISO 8601, was '$at'" }
    }
}

/** Picks the [Session] variant from `authenticated` and `needsOnboarding`. */
internal object SessionSerializer : JsonContentPolymorphicSerializer<Session>(Session::class) {
    override fun selectDeserializer(element: JsonElement): DeserializationStrategy<Session> {
        val fields = element.jsonObject
        fun flag(name: String) = fields[name]?.jsonPrimitive?.booleanOrNull
            ?: throw SerializationException("Session field '$name' must be a boolean")
        return when {
            !flag("authenticated") -> Session.Anonymous.serializer()
            flag("needsOnboarding") -> Session.Onboarding.serializer()
            else -> Session.Active.serializer()
        }
    }
}

/** Response of `POST /auth/profile`. */
@Serializable
internal data class OnboardResponse(val user: User)

/** Response of `POST /auth/app/token`. `expiresAt` is ISO 8601. */
@Serializable
internal data class AppTokenResponse(val token: String, val expiresAt: String)
