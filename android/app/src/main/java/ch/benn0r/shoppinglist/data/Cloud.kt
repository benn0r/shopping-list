package ch.benn0r.shoppinglist.data

import ch.benn0r.shoppinglist.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

// A port of Cloud.swift and Household.swift. Shopping List Cloud is a hosted Shopping List Server;
// on Android its accounts use Google sign-in (POST /api/v1/auth/google) instead of Apple's.

/** What Google sign-in hands back, reduced to the parts the server needs. */
data class GoogleSignInCredential(
    val googleUserID: String,
    val idToken: String,
    val givenName: String? = null,
    val familyName: String? = null,
)

object CloudConfiguration {
    /** Debug builds accept a `cloudServerURL` launch extra so end-to-end tests use the mock server. */
    var serverURLOverride: String? = null

    /** Debug-only: replaces the Google sheet with [mockCredential], so tests need no Google account. */
    var usesMockGoogleSignIn = false

    val serverURL: String
        get() = serverURLOverride?.takeIf { it.isNotEmpty() }
            ?: BuildConfig.CLOUD_SERVER_URL.ifEmpty { "https://shopping-list.tueftli.com" }

    val mockCredential = GoogleSignInCredential(
        googleUserID = "mock-google-user", idToken = "mock-id-token", givenName = "Alex",
    )
}

@Serializable data class CloudUser(val id: String, val name: String? = null)
@Serializable data class CloudSession(val token: String, val user: CloudUser)

@Serializable
enum class HouseholdRole { owner, member }

/** The household a Cloud session belongs to: everyone in it shares the same lists. */
@Serializable
data class Household(
    val id: String,
    val name: String,
    val role: HouseholdRole,
    val members: List<Member> = emptyList(),
    val pendingInvites: Int? = null,
) {
    @Serializable
    data class Member(
        val id: String,
        val name: String? = null,
        val role: HouseholdRole,
        val you: Boolean? = null,
    )

    val isOwner: Boolean get() = role == HouseholdRole.owner
}

/** One of the households the account belongs to. */
@Serializable
data class HouseholdSummary(
    val id: String,
    val name: String,
    val role: HouseholdRole,
    val current: Boolean? = null,
)

@Serializable data class HouseholdInvite(val url: String, val expiresAt: String? = null)

@Serializable
data class InviteDetails(val household: Summary, val member: Boolean) {
    @Serializable data class Summary(val name: String)
}

/** A session token for one household, from switching households or accepting an invite. */
@Serializable
data class HouseholdSession(val token: String, val household: Summary) {
    @Serializable data class Summary(val id: String, val name: String, val role: HouseholdRole)
}

class OnlyHouseholdException : Exception("This is your only household, so you can't leave it.")

/** Invite links: `https://<server>/app/invite/<token>` (app link) or `shoppinglist://invite/<token>`. */
object InviteLink {
    fun token(url: String): String? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val parts = (uri.rawPath ?: "").split("/").filter { it.isNotEmpty() }
        if (uri.scheme == "shoppinglist") {
            // shoppinglist://invite/<token>: the host is "invite".
            return parts.firstOrNull()?.takeIf { uri.host == "invite" && it.isNotEmpty() }
        }
        val index = parts.indexOf("invite")
        if (uri.scheme != "https" || index <= 0 || parts[index - 1] != "app" || index + 1 >= parts.size) {
            return null
        }
        return parts[index + 1]
    }
}

/** Account and household endpoints of Shopping List Cloud. */
class CloudService(
    val baseURL: () -> String = { CloudConfiguration.serverURL },
    private val client: OkHttpClient = Providers.http,
) {
    private fun url(path: String): HttpUrl {
        val base = baseURL().trim().trimEnd('/').toHttpUrlOrNull() ?: throw ProviderError.NotConfigured
        return base.newBuilder().addPathSegments("api/v1/$path").build()
    }

    private fun authorized(path: String, token: String) = Request.Builder().url(url(path))
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private suspend inline fun <reified T> decode(request: Request): T =
        Providers.json.decodeFromString(client.fetch(request))

    /** Exchanges a Google ID token for a Cloud session, creating the account on first use. */
    suspend fun signIn(credential: GoogleSignInCredential): CloudSession {
        val body = jsonBody(buildJsonObject {
            put("idToken", credential.idToken)
            credential.givenName?.let { put("givenName", it) }
            credential.familyName?.let { put("familyName", it) }
        })
        return decode(Request.Builder().url(url("auth/google")).header("Accept", "application/json").post(body).build())
    }

    /** Deletes the account and all its data. */
    suspend fun deleteAccount(token: String) {
        client.fetch(authorized("me", token).delete().build())
    }

    suspend fun household(token: String): Household = decode(authorized("household", token).build())

    suspend fun households(token: String): List<HouseholdSummary> =
        decodeCollection(client.fetch(authorized("households", token).build()), HouseholdSummary.serializer())

    suspend fun createInvite(token: String): HouseholdInvite =
        decode(authorized("household/invites", token).post(jsonBody(buildJsonObject {})).build())

    suspend fun revokeInvites(token: String) {
        client.fetch(authorized("household/invites", token).delete().build())
    }

    /** Removes a member; with your own ID, leaves the household. */
    suspend fun removeMember(userID: String, token: String) {
        client.fetch(authorized("household/members/$userID", token).delete().build())
    }

    suspend fun session(householdID: String, token: String): HouseholdSession =
        decode(authorized("households/$householdID/session", token).post(jsonBody(buildJsonObject {})).build())

    /** The invitation goes in the body, never the path: the server logs request paths. */
    private fun inviteRequest(path: String, invite: String, token: String) =
        authorized(path, token).post(jsonBody(buildJsonObject { put("invite", invite) })).build()

    /** The household an invitation is for, and whether the account already belongs to it. */
    suspend fun lookUpInvite(invite: String, token: String): InviteDetails =
        decode(inviteRequest("invites/lookup", invite, token))

    suspend fun acceptInvite(invite: String, token: String): HouseholdSession =
        decode(inviteRequest("invites/accept", invite, token))
}
