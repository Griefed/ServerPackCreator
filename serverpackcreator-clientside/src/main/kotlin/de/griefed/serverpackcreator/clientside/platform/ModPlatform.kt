/* Copyright (C) 2026 Griefed
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 *
 * The full license can be found at https:github.com/Griefed/ServerPackCreator/blob/main/LICENSE
 */
package de.griefed.serverpackcreator.clientside.platform
import com.fasterxml.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Read [field] as a String, returning Kotlin `null` for both an absent field and an explicit JSON
 * `null` — unlike [JsonNode.asText] with a default, which yields the literal string `"null"` for a
 * JSON-null node and would defeat null-checks such as [ModFile.locked].
 *
 * **A present non-string is rendered, not refused, and CurseForge depends on it:** `modId` arrives as
 * a number there, so `12345` has to read as `"12345"`. Narrowing this to textual nodes fails five
 * tests. The strict counterpart — only a non-blank string counts — is
 * `BundledJars.nonBlankStringOrNull`, which asks a different question and is now named like one.
 *
 * @author Griefed
 */
internal fun JsonNode.textOrNull(field: String): String? {
    val node = this.path(field)
    return if (node.isMissingNode || node.isNull) null else node.asText()
}

/**
 * A hosting platform (Modrinth, CurseForge) able to resolve a project-link into the normalized list
 * of its files and declared sideness. Implementations encapsulate the platform-specific REST calls
 * and JSON-shapes; everything downstream works against the platform-agnostic [ProjectFiles].
 *
 * @author Griefed
 */
interface ModPlatform {
    /**
     * This platform's name, as it appears on every `ProjectFiles` it produces and as the grinder's
     * `ModPlatforms` constants spell it. A property rather than four scattered string literals, because a
     * candidate's platform and a recorded verdict's platform must agree exactly or the store re-grinds the
     * same project forever.
     */
    val name: String

    /** Whether this platform recognizes [projectUrl] as one of its own project-links. */
    fun handles(projectUrl: String): Boolean

    /**
     * Resolve a project-link into its files and declared sideness.
     *
     * @throws IllegalArgumentException if the link is malformed or the project cannot be found.
     */
    fun resolve(projectUrl: String): ProjectFiles

    /**
     * Resolve a required-dependency reference (a Modrinth `project_id` or a CurseForge `modId`) into
     * its files, or `null` when it cannot be resolved. DeclaredSupport is irrelevant for a dependency and is
     * left [DeclaredSupport.UNKNOWN]; the caller picks a file matching the dependent's loader and Minecraft
     * version.
     *
     */
    fun resolveDependency(nativeRef: String, minecraftVersion: String? = null): ProjectFiles?

    /**
     * [resolveDependency] widened to ask for [alsoVersions] **as well as** [minecraftVersion].
     *
     * **Why this exists as a second overload rather than a parameter.** The two platforms answer very
     * differently: Modrinth returns a project's whole version list in one response, so there is nothing a
     * caller could ask for that is not already there, while CurseForge answers one page narrowed by
     * `gameVersion` and therefore cannot show a caller anything it did not ask about. That is why
     * `BootCandidateSelector`'s patch-version fallback — which searches only the files in hand — was
     * **inert on CurseForge** from the day it shipped.
     *
     * The default ignores the extra versions and answers exactly as the narrow call does, which is the
     * correct behaviour for any platform that already returns everything, and keeps every existing
     * implementation valid. Override it only where asking costs a request.
     *
     * `BootVerifier.resolveDependencyAcrossTheLine` supplies the neighbours **only** after the exact version
     * has turned up nothing usable, so the extra requests are paid for exactly where the boot would
     * otherwise be refused.
     */
    fun resolveDependency(
        nativeRef: String,
        minecraftVersion: String?,
        alsoVersions: List<String>
    ): ProjectFiles? = resolveDependency(nativeRef, minecraftVersion)

    /**
     * Project refs a text search for [modId] offers among [loader] builds for [minecraftVersion], best match first.
     *
     * **A hit is a candidate, never an answer:** a search returns other people's mods whose names merely resemble the
     * id, so a caller downloads each candidate and accepts it only when the jar itself declares [modId]. Null when the
     * platform could not be asked, which includes the default, for a platform without a search worth asking; an empty
     * list when it answered with nothing.
     */
    fun searchCandidates(modId: String, loader: String, minecraftVersion: String): List<String>? = null
}

/**
 * Build the supported hosting platforms. Modrinth is always available (no key); CurseForge is added
 * only when an API-key is supplied, since its API mandates one.
 *
 * @author Griefed
 */
fun supportedPlatforms(curseForgeApiKey: String? = CurseForgeApiKey.fromEnvironment): List<ModPlatform> {
    val platforms = mutableListOf<ModPlatform>(ModrinthPlatform())
    if (!curseForgeApiKey.isNullOrBlank()) {
        platforms.add(CurseForgePlatform(curseForgeApiKey))
    }
    return platforms
}

/**
 * Tiny HTTP-GET boundary so platform clients can be unit-tested against canned JSON without touching
 * the network. The production implementation is [JdkHttpFetcher]; tests supply a fake.
 *
 * @author Griefed
 */
fun interface HttpFetcher {
    /**
     * Perform a GET against [url] with the given [headers] and return the response body as a String.
     *
     * @throws java.io.IOException on transport failure or a non-2xx response.
     */
    fun get(url: String, headers: Map<String, String>): String
}

/**
 * Default [HttpFetcher] backed by the JDK [HttpClient]. Follows redirects (the CurseForge/Modrinth
 * CDNs answer file-requests with a 302) and fails on non-2xx responses so callers can surface a
 * meaningful error instead of parsing an error-page as JSON.
 *
 * **Instances share one client by default** — see [SHARED]. Pass your own to opt out.
 *
 * @author Griefed
 */
class JdkHttpFetcher(
    /**
     * The client requests go out on, [SHARED] unless a caller supplies its own. `internal` rather than
     * `private` purely so a guard in this module can assert *which* client a default-constructed fetcher
     * got — the thing worth pinning is that instances share one, and identity is the only honest way to
     * observe that.
     */
    internal val client: HttpClient = SHARED
) : HttpFetcher {

    /** The process-wide HTTP client every default-constructed fetcher shares. */
    companion object {
        /**
         * The one client every default-constructed fetcher uses, so a connection to Modrinth or CurseForge
         * is opened once and reused rather than re-handshaked per caller.
         *
         * **This is the JDK's own guidance, not a micro-optimisation.** `HttpClient` is documented immutable
         * and thread-safe, and the alternative is named as the anti-pattern: *"Creating a new client for each
         * operation, though possible, will usually prevent reusing such connections."* Each instance carries
         * its own connection pool **and its own `SelectorManager` thread**, which lives until the client is
         * collected — so a client per operation leaks threads as well as handshakes.
         *
         * It was an operation: `ContainerCandidateVerifier.verifyStaged` calls `supportedPlatforms()` per
         * candidate, and each call built two platforms, each default-constructing a fetcher. Measured on the
 * live daemon: **384 clients created in 2.9 hours, 28 still alive**.
         *
         * Deliberately never closed. It is process-wide and has no lifecycle shorter than the JVM's; closing
         * it would only race whatever is mid-request, and there is exactly one of it to leak.
         */
        internal val SHARED: HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build()
    }

    override fun get(url: String, headers: Map<String, String>): String {
        val builder = HttpRequest.newBuilder(URI.create(url)).GET().timeout(Duration.ofSeconds(60))
        for ((key, value) in headers) {
            builder.header(key, value)
        }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw java.io.IOException("GET $url returned HTTP ${response.statusCode()}")
        }
        return response.body()
    }
}

/**
 * Normalizes the loader-identifiers used by the hosting platforms onto ServerPackCreator's canonical
 * names ([de.griefed.serverpackcreator.api.config.SupportedModloaders.names]), so the rest of the
 * pipeline can reuse the existing per-loader scanner dispatch verbatim.
 *
 * @author Griefed
 */
object LoaderNames {
    /**
     * Map a platform loader-token (e.g. Modrinth's `neoforge`, a CurseForge `gameVersions` tag) to
     * its canonical SPC name, or `null` when the token is not a loader we support (e.g. a Minecraft
     * version, "Client", a resourcepack tag).
     */
    fun canonical(token: String): String? = when (token.lowercase().replace("-", "").replace("_", "")) {
        "forge" -> "Forge"
        "neoforge" -> "NeoForge"
        "fabric" -> "Fabric"
        "quilt" -> "Quilt"
        "legacyfabric" -> "LegacyFabric"
        else -> null
    }

    /** Canonical loader-names extracted from a mixed list of platform tokens, dropping non-loaders. */
    fun canonicalLoaders(tokens: Iterable<String>): Set<String> =
        tokens.mapNotNull { canonical(it) }.toSortedSet()
}
