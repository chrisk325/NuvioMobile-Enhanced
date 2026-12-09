package com.nuvio.app.features.servers.mediabrowser

import com.nuvio.app.features.servers.ServerCandidate
import com.nuvio.app.features.servers.ServerCapability
import com.nuvio.app.features.servers.ServerDownload
import com.nuvio.app.features.servers.ServerEpisode
import com.nuvio.app.features.servers.ServerException
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.servers.ServerGenre
import com.nuvio.app.features.servers.ServerIndexEntry
import com.nuvio.app.features.servers.ServerItemDetails
import com.nuvio.app.features.servers.ServerLibrary
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.ServerNextUp
import com.nuvio.app.features.servers.ServerPage
import com.nuvio.app.features.servers.ServerPlayMethod
import com.nuvio.app.features.servers.ServerPlaybackEvent
import com.nuvio.app.features.servers.ServerPlaybackEventType
import com.nuvio.app.features.servers.ServerPlaybackRequest
import com.nuvio.app.features.servers.ServerPlaybackSession
import com.nuvio.app.features.servers.ServerPlaybackTarget
import com.nuvio.app.features.servers.ServerPlayerCapabilities
import com.nuvio.app.features.servers.ServerProvider
import com.nuvio.app.features.servers.ServerResume
import com.nuvio.app.features.servers.ServerSession
import com.nuvio.app.features.servers.ServerSignIn
import com.nuvio.app.features.servers.ServerTitle
import com.nuvio.app.features.servers.ServerTitleQuery
import com.nuvio.app.features.servers.verifiedTitleMatches
import com.nuvio.app.features.servers.ServerTrack
import com.nuvio.app.features.streams.StreamSubtitle
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.decodeURLQueryComponent
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.DeserializationStrategy
import kotlin.time.Instant

internal data class Endpoint(
    val path: String,
    val query: Map<String, String> = emptyMap(),
)

internal abstract class MediaBrowserProvider(
    authorizationHeader: String,
    private val apiPath: String,
    http: HttpClient,
) : ServerProvider {
    override val capabilities: Set<ServerCapability> = ServerCapability.entries.toSet()

    private val client = MediaBrowserClient(authorizationHeader, http)
    private val lock = SynchronizedObject()
    private val serverKinds = mutableMapOf<String, ServerKind>()
    private val libraryGenres = mutableMapOf<String, String>()

    protected abstract fun viewsEndpoint(userId: String): Endpoint

    protected abstract fun itemsEndpoint(userId: String): Endpoint

    protected abstract fun itemEndpoint(userId: String, itemId: String): Endpoint

    protected abstract fun resumeEndpoint(userId: String): Endpoint

    protected abstract fun nextUpEndpoint(userId: String): Endpoint

    protected abstract fun playedEndpoint(userId: String, itemId: String): Endpoint

    protected abstract fun favoriteEndpoint(userId: String, itemId: String): Endpoint

    protected abstract fun downloadEndpoint(itemId: String, mediaSourceId: String?): Endpoint

    internal open fun isSupported(info: PublicInfo): Boolean = isSupportedVersion(info.version)

    override suspend fun signIn(address: String, username: String, password: String): ServerSignIn {
        val normalized = normalizeServerAddress(address, apiPath) ?: throw ServerException(ServerFailure.NOT_FOUND)
        val (baseUrl, info) = publicInfo(normalized)
        if (!isSupported(info)) throw ServerException(ServerFailure.UNSUPPORTED)
        val response = client.execute(
            method = HttpMethod.Post,
            baseUrl = baseUrl + apiPath,
            path = "/Users/AuthenticateByName",
            token = null,
            body = client.json.encodeToString(AuthRequest.serializer(), AuthRequest(username, password)),
        )
        val result = client.json.decodeFromString(AuthResult.serializer(), response.body)
        val user = result.user ?: throw ServerException(ServerFailure.AUTH_REQUIRED)
        val token = result.accessToken?.takeIf { it.isNotBlank() } ?: throw ServerException(ServerFailure.AUTH_REQUIRED)
        val serverId = result.serverId ?: info.id ?: throw ServerException(ServerFailure.FAILED)
        return ServerSignIn(
            address = baseUrl,
            serverName = info.serverName?.takeIf { it.isNotBlank() } ?: Url(baseUrl).host,
            serverId = serverId,
            userId = user.id,
            userName = user.name ?: username,
            token = token,
        )
    }

    private suspend fun publicInfo(baseUrl: String): Pair<String, PublicInfo> {
        val path = "/System/Info/Public"
        val response = client.execute(HttpMethod.Get, baseUrl + apiPath, path, token = null, allowRedirect = true)
        if (response.status in 300..399) {
            val redirected = response.location
                ?.substringBefore(apiPath + path)
                ?.let { normalizeServerAddress(it, apiPath) }
                ?.takeIf { it != baseUrl }
                ?: throw ServerException(ServerFailure.FAILED)
            val retried = client.execute(HttpMethod.Get, redirected + apiPath, path, token = null)
            return redirected to client.json.decodeFromString(PublicInfo.serializer(), retried.body)
        }
        return baseUrl to client.json.decodeFromString(PublicInfo.serializer(), response.body)
    }

    override suspend fun signOut(session: ServerSession) {
        client.execute(HttpMethod.Post, session.apiRoot, "/Sessions/Logout", session.token)
    }

    override suspend fun libraries(session: ServerSession): List<ServerLibrary> =
        get(session, viewsEndpoint(session.userId), ItemsResult.serializer())
            .items
            .mapNotNull { view ->
                val kind = libraryKind(view.collectionType, view.type) ?: return@mapNotNull null
                ServerLibrary(id = view.id, name = view.name.orEmpty(), kind = kind)
            }

    override suspend fun libraryPage(
        session: ServerSession,
        library: ServerLibrary,
        start: Int,
        limit: Int,
    ): ServerPage<ServerTitle> {
        val key = "${session.connection.id}:${library.id}"
        val known = synchronized(lock) { libraryGenres[key] }
        var result = libraryItems(session, library, start, limit, known)
        if (result.items.isEmpty() && start == 0 && known == null && library.kind != ServerMediaKind.COLLECTION) {
            val genre = firstGenre(session, library).orEmpty()
            synchronized(lock) { libraryGenres[key] = genre }
            if (genre.isNotEmpty()) result = libraryItems(session, library, start, limit, genre)
        }
        val mapper = mapper(session)
        return ServerPage(result.items.mapNotNull(mapper::title), result.totalRecordCount)
    }

    override suspend fun libraryGenres(session: ServerSession, library: ServerLibrary): List<ServerGenre> {
        if (library.kind == ServerMediaKind.COLLECTION) return emptyList()
        return get(
            session,
            Endpoint("/Genres"),
            ItemsResult.serializer(),
            mapOf(
                "parentId" to library.id,
                "userId" to session.userId,
                "includeItemTypes" to library.kind.itemType(),
                "sortBy" to "SortName",
                "sortOrder" to "Ascending",
            ),
        ).items.mapNotNull { item ->
            item.name?.trim()?.takeIf { it.isNotEmpty() }?.let { name -> ServerGenre(id = item.id, name = name) }
        }.distinctBy { it.name }
    }

    override suspend fun libraryGenrePage(
        session: ServerSession,
        library: ServerLibrary,
        genreId: String,
        start: Int,
        limit: Int,
    ): ServerPage<ServerTitle> {
        val result = libraryItems(session, library, start, limit, genreId)
        return ServerPage(result.items.mapNotNull(mapper(session)::title), result.totalRecordCount)
    }

    private suspend fun libraryItems(
        session: ServerSession,
        library: ServerLibrary,
        start: Int,
        limit: Int,
        genreId: String?,
    ): ItemsResult = get(
        session,
        itemsEndpoint(session.userId),
        ItemsResult.serializer(),
        itemQuery(library) + mapOf(
            "genreIds" to genreId?.takeIf { it.isNotEmpty() },
            "sortBy" to if (library.kind == ServerMediaKind.COLLECTION) "SortName" else "DateCreated,SortName",
            "sortOrder" to if (library.kind == ServerMediaKind.COLLECTION) "Ascending" else "Descending",
            "startIndex" to start.toString(),
            "limit" to limit.toString(),
            "enableTotalRecordCount" to "true",
        ),
    )

    private suspend fun firstGenre(session: ServerSession, library: ServerLibrary): String? =
        get(
            session,
            Endpoint("/Genres"),
            ItemsResult.serializer(),
            mapOf("parentId" to library.id, "userId" to session.userId, "limit" to "1"),
        ).items.firstOrNull()?.id

    override suspend fun collectionPage(
        session: ServerSession,
        collectionId: String,
        start: Int,
        limit: Int,
    ): ServerPage<ServerTitle> {
        val result = get(
            session,
            itemsEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "parentId" to collectionId,
                "fields" to LIST_FIELDS,
                "imageTypeLimit" to "1",
                "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
                "startIndex" to start.toString(),
                "limit" to limit.toString(),
                "enableTotalRecordCount" to "true",
            ),
        )
        return ServerPage(result.items.mapNotNull(mapper(session)::title), result.totalRecordCount)
    }

    override suspend fun search(
        session: ServerSession,
        kind: ServerMediaKind,
        libraries: List<ServerLibrary>,
        query: String,
        limit: Int,
    ): List<ServerTitle> {
        val scopes = if (isAioStreams(session)) listOf(null) else libraries
        val items = coroutineScope {
            scopes.map { library ->
                async {
                    get(
                        session,
                        itemsEndpoint(session.userId),
                        ItemsResult.serializer(),
                        mapOf(
                            "parentId" to library?.id,
                            "recursive" to "true",
                            "includeItemTypes" to kind.itemType(),
                            "searchTerm" to query,
                            "limit" to limit.toString(),
                            "fields" to LIST_FIELDS,
                            "imageTypeLimit" to "1",
                            "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
                        ),
                    ).items
                }
            }.awaitAll().flatten()
        }
        return items.mapNotNull(mapper(session)::title).distinctBy { it.preview.id }.take(limit)
    }

    override suspend fun servesCatalogs(session: ServerSession): Boolean = isAioStreams(session)

    /** AIOStreams, or AIOMetadata, which sends the same "aiostreams" extension: servers made of catalogs. */
    private suspend fun isAioStreams(session: ServerSession): Boolean = serverKind(session) != ServerKind.PLAIN

    private suspend fun serverKind(session: ServerSession): ServerKind {
        synchronized(lock) { serverKinds[session.apiRoot] }?.let { return it }
        val info = try {
            publicInfo(session.connection.address).second
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ServerKind.PLAIN
        }
        val kind = when {
            info.serverName.equals(AIOMETADATA_NAME, ignoreCase = true) -> ServerKind.AIOMETADATA
            info.aioStreams != null -> ServerKind.AIOSTREAMS
            else -> ServerKind.PLAIN
        }
        synchronized(lock) { serverKinds[session.apiRoot] = kind }
        return kind
    }

    override suspend fun resumeItems(session: ServerSession, limit: Int): List<ServerTitle> {
        val result = get(
            session,
            resumeEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "limit" to limit.toString(),
                "mediaTypes" to "Video",
                "fields" to LIST_FIELDS,
                "imageTypeLimit" to "1",
                "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
            ),
        )
        val libraries = session.connection.selectedLibraries
        return result.items
            .mapNotNull(mapper(session)::resumeTitle)
            .filter { title ->
                val kind = ServerMediaKind.fromContentType(title.preview.type)
                kind != null && libraries.any { it.holds(kind) }
            }
            .distinctBy { it.preview.id }
    }

    override suspend fun resumeProgress(session: ServerSession, limit: Int): List<ServerResume> {
        val items = get(
            session,
            resumeEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "limit" to limit.toString(),
                "mediaTypes" to "Video",
                "fields" to LIST_FIELDS,
                "enableUserData" to "true",
                "imageTypeLimit" to "1",
                "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
            ),
        ).items
        val mapper = mapper(session)
        val shows = shows(session, items.filter { it.isEpisode }.mapNotNull { it.seriesId })
        val libraries = session.connection.selectedLibraries
        return items.mapNotNull { item ->
            val state = mapper.userState(item) ?: return@mapNotNull null
            val title = item.seriesId?.takeIf { item.isEpisode }?.let { shows[it] }?.let(mapper::title)
                ?: mapper.resumeTitle(item)
                ?: return@mapNotNull null
            val kind = ServerMediaKind.fromContentType(title.preview.type) ?: return@mapNotNull null
            if (libraries.none { it.holds(kind) }) return@mapNotNull null
            ServerResume(title, state)
        }
    }

    override suspend fun nextUpProgress(session: ServerSession, limit: Int): List<ServerNextUp> {
        val items = get(
            session,
            nextUpEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "limit" to limit.toString(),
                "fields" to LIST_FIELDS,
                "enableUserData" to "true",
                "imageTypeLimit" to "1",
                "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
                // Episodes already part way through are in Continue watching.
                "enableResumable" to "false",
                "enableRewatching" to "false",
            ),
        ).items.filter { it.isEpisode && it.userData?.played != true }
        val mapper = mapper(session)
        val shows = shows(session, items.mapNotNull { it.seriesId }, withUserData = true)
        return items.mapNotNull { item ->
            val show = item.seriesId?.let { shows[it] }
            val title = show?.let(mapper::title) ?: mapper.resumeTitle(item) ?: return@mapNotNull null
            ServerNextUp(
                title = title,
                episode = mapper.video(item),
                // AIOMetadata dates the episode itself with when its show was last watched (or the episode aired),
                // which is the order it lists them in; Jellyfin dates the show.
                lastActivityEpochMs = (item.userData?.lastPlayedDate ?: show?.userData?.lastPlayedDate)
                    ?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
            )
        }.distinctBy { it.title.preview.id }
    }

    /** The shows [seriesIds] belong to; an episode carries no ids of its show, so this lets entries open and match it. */
    private suspend fun shows(
        session: ServerSession,
        seriesIds: List<String>,
        withUserData: Boolean = false,
    ): Map<String, BaseItem> {
        val ids = seriesIds.distinct()
        if (ids.isEmpty()) return emptyMap()
        return try {
            get(
                session,
                itemsEndpoint(session.userId),
                ItemsResult.serializer(),
                mapOf(
                    "ids" to ids.joinToString(","),
                    "fields" to LIST_FIELDS,
                    "enableUserData" to "true".takeIf { withUserData },
                    "imageTypeLimit" to "1",
                    "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
                ),
            ).items.associateBy { it.id }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private val BaseItem.isEpisode: Boolean
        get() = type.equals("Episode", ignoreCase = true)

    override suspend fun details(session: ServerSession, itemId: String): ServerItemDetails {
        val item = item(session, itemId, DETAIL_FIELDS)
        val episodes = if (item.mediaKind() == ServerMediaKind.SERIES) {
            get(
                session,
                Endpoint("/Shows/${pathSegment(itemId)}/Episodes"),
                ItemsResult.serializer(),
                mapOf(
                    "userId" to session.userId,
                    "fields" to "Overview,ProviderIds",
                    "enableUserData" to "true",
                ),
            ).items
        } else {
            emptyList()
        }
        val mapper = mapper(session)
        return ServerItemDetails(
            meta = mapper.details(item, episodes),
            externalIds = item.externalIds(),
            userStates = (if (episodes.isEmpty()) listOf(item) else episodes).mapNotNull(mapper::userState),
        )
    }

    override suspend fun candidates(session: ServerSession, itemId: String): List<ServerCandidate> =
        mapper(session).candidates(item(session, itemId, "MediaSources"))

    override suspend fun setPlayed(session: ServerSession, itemId: String, played: Boolean) {
        val endpoint = playedEndpoint(session.userId, itemId)
        client.execute(
            method = if (played) HttpMethod.Post else HttpMethod.Delete,
            baseUrl = session.apiRoot,
            path = endpoint.path,
            token = session.token,
            query = endpoint.query,
        )
    }

    override suspend fun favoritesPage(session: ServerSession, start: Int, limit: Int): ServerPage<ServerTitle> {
        val result = get(
            session,
            itemsEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "filters" to "IsFavorite",
                "recursive" to "true",
                "includeItemTypes" to ServerMediaKind.MIXED.itemType(),
                "sortBy" to "SortName",
                "sortOrder" to "Ascending",
                "fields" to LIST_FIELDS,
                "imageTypeLimit" to "1",
                "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
                "startIndex" to start.toString(),
                "limit" to limit.toString(),
                "enableTotalRecordCount" to "true",
            ),
        )
        return ServerPage(result.items.mapNotNull(mapper(session)::title), result.totalRecordCount)
    }

    override suspend fun setFavorite(session: ServerSession, itemId: String, favorite: Boolean) {
        val endpoint = favoriteEndpoint(session.userId, itemId)
        client.execute(
            method = if (favorite) HttpMethod.Post else HttpMethod.Delete,
            baseUrl = session.apiRoot,
            path = endpoint.path,
            token = session.token,
            query = endpoint.query,
        )
    }

    override suspend fun externalIdIndex(
        session: ServerSession,
        library: ServerLibrary,
        start: Int,
        limit: Int,
    ): ServerPage<ServerIndexEntry> {
        val result = get(
            session,
            itemsEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "parentId" to library.id,
                "recursive" to "true",
                "includeItemTypes" to library.kind.itemType(),
                "fields" to "ProviderIds",
                "enableImages" to "false",
                "enableUserData" to "false",
                "startIndex" to start.toString(),
                "limit" to limit.toString(),
                "enableTotalRecordCount" to "true",
            ),
        )
        return ServerPage(
            items = result.items.map { ServerIndexEntry(itemId = it.id, ids = it.externalIds()) },
            totalCount = result.totalRecordCount,
        )
    }

    protected abstract fun titleLookupQuery(query: ServerTitleQuery): Map<String, String>?

    protected open fun titleRetryQuery(query: ServerTitleQuery): Map<String, String>? = null

    // AIOStreams' libraries are catalogs, which hold only part of what it can play, so titles are looked up across it.
    override suspend fun titleLookupScope(session: ServerSession, library: ServerLibrary): String =
        if (isAioStreams(session)) "all:${library.kind.name}" else library.id

    override suspend fun lookupTitle(
        session: ServerSession,
        library: ServerLibrary,
        query: ServerTitleQuery
    ): List<ServerIndexEntry>? {
        val filter = titleLookupQuery(query)
        val byIds = if (filter != providerIdQuery(query)) idLookup(session, library, query) else emptyList()
        if (verifiedTitleMatches(byIds, query).isNotEmpty()) return byIds
        filter ?: return null
        val found = byIds + titleEntries(session, library, filter)
        if (verifiedTitleMatches(found, query).isNotEmpty()) return found
        val retry = titleRetryQuery(query) ?: return found
        return found + titleEntries(session, library, retry)
    }

    /**
     * AIOMetadata finds titles by IMDb, TMDB and TVDB ids directly, which also matches titles whose name differs
     * from the catalog's. Anything going wrong leaves the name search to find them.
     */
    private suspend fun idLookup(
        session: ServerSession,
        library: ServerLibrary,
        query: ServerTitleQuery,
    ): List<ServerIndexEntry> {
        val filter = providerIdQuery(query) ?: return emptyList()
        if (serverKind(session) != ServerKind.AIOMETADATA) return emptyList()
        return try {
            titleEntries(session, library, filter)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** "imdb.tt0111161,tmdb.278": the AnyProviderIdEquals filter Emby and AIOMetadata understand. */
    protected fun providerIdQuery(query: ServerTitleQuery): Map<String, String>? {
        val ids = listOfNotNull(
            query.ids.imdb?.let { "imdb.$it" },
            query.ids.tmdb?.let { "tmdb.$it" },
            query.ids.tvdb?.let { "tvdb.$it" },
        )
        return if (ids.isEmpty()) null else mapOf("anyProviderIdEquals" to ids.joinToString(","))
    }

    private enum class ServerKind { PLAIN, AIOSTREAMS, AIOMETADATA }

    private suspend fun titleEntries(
        session: ServerSession,
        library: ServerLibrary,
        filter: Map<String, String>
    ): List<ServerIndexEntry> {
        val result = get(
            session,
            itemsEndpoint(session.userId),
            ItemsResult.serializer(),
            mapOf(
                "parentId" to library.id.takeUnless { isAioStreams(session) },
                "recursive" to "true",
                "includeItemTypes" to library.kind.itemType(),
                "fields" to "ProviderIds,ProductionYear",
                "enableImages" to "false",
                "enableUserData" to "false",
                "limit" to TITLE_LOOKUP_LIMIT.toString()
            ) + filter
        )
        return result.items.map { ServerIndexEntry(itemId = it.id, ids = it.externalIds(), year = it.productionYear) }
    }

    override suspend fun findEpisode(
        session: ServerSession,
        seriesItemId: String,
        season: Int,
        episode: Int,
    ): ServerEpisode? {
        val matches = get(
            session,
            Endpoint("/Shows/${pathSegment(seriesItemId)}/Episodes"),
            ItemsResult.serializer(),
            mapOf(
                "userId" to session.userId,
                "season" to season.toString(),
                "fields" to "PremiereDate",
                "enableImages" to "false",
                "enableUserData" to "false",
            ),
        ).items.filter { item ->
            item.parentIndexNumber == season &&
                item.indexNumber == episode &&
                (item.indexNumberEnd == null || item.indexNumberEnd == episode) &&
                !item.isMissing
        }
        return matches.singleOrNull()?.let { ServerEpisode(itemId = it.id, premiereDate = it.premiereDate) }
    }

    override suspend fun preparePlayback(
        session: ServerSession,
        request: ServerPlaybackRequest,
    ): ServerPlaybackSession {
        val itemId = request.target.item.itemId
        val body = PlaybackInfoRequest(
            userId = session.userId,
            mediaSourceId = request.target.mediaSourceId,
            audioStreamIndex = request.audioStreamIndex,
            subtitleStreamIndex = request.subtitleStreamIndex,
            maxStreamingBitrate = MAX_STREAMING_BITRATE,
            enableDirectPlay = request.capabilities.allowDirectPlay,
            deviceProfile = deviceProfile(request.capabilities),
        )
        val response = client.execute(
            method = HttpMethod.Post,
            baseUrl = session.apiRoot,
            path = "/Items/${pathSegment(itemId)}/PlaybackInfo",
            token = session.token,
            query = mapOf(
                "userId" to session.userId,
                "mediaSourceId" to body.mediaSourceId,
                "audioStreamIndex" to body.audioStreamIndex?.toString(),
                "subtitleStreamIndex" to body.subtitleStreamIndex?.toString(),
                "maxStreamingBitrate" to body.maxStreamingBitrate.toString(),
                "enableDirectPlay" to body.enableDirectPlay.toString(),
            ),
            body = client.json.encodeToString(PlaybackInfoRequest.serializer(), body),
        )
        val info = client.json.decodeFromString(PlaybackInfoResult.serializer(), response.body)
        val addonBacked = request.target.remoteUrl != null && isAioStreams(session)
        return playbackSession(session, request, info, client.deviceId, addonBacked)
    }

    override suspend fun download(session: ServerSession, target: ServerPlaybackTarget): ServerDownload {
        val endpoint = downloadEndpoint(target.item.itemId, target.mediaSourceId)
        return ServerDownload(
            url = buildUrl(session.apiRoot, endpoint.path, endpoint.query),
            headers = client.authorizationHeaders(session.token),
        )
    }

    /**
     * [addonBacked]: the server is AIOMetadata or AIOStreams, whose PlaybackInfo searches the stream addon again once
     * its cache has lapsed. When that search times out or no longer lists the picked source, the server answers
     * NoCompatibleStream (or with other files), so the source's own address from the listing is played instead.
     */
    internal fun playbackSession(
        session: ServerSession,
        request: ServerPlaybackRequest,
        info: PlaybackInfoResult,
        deviceId: String,
        addonBacked: Boolean = false,
    ): ServerPlaybackSession {
        val itemId = request.target.item.itemId
        if (info.errorCode == "NotAllowed") throw ServerException(ServerFailure.FORBIDDEN)
        val remoteUrl = request.target.remoteUrl?.takeIf { addonBacked }
        if (remoteUrl != null && (info.errorCode != null || info.mediaSources.none { it.id == request.target.mediaSourceId })) {
            return ServerPlaybackSession(
                target = request.target,
                mediaSourceId = request.target.mediaSourceId ?: itemId,
                url = remoteUrl,
                headers = emptyMap(),
                subtitles = emptyList(),
                playSessionId = info.playSessionId,
                playMethod = ServerPlayMethod.DIRECT_PLAY,
            )
        }
        when (info.errorCode) {
            null -> Unit
            "NotAllowed" -> throw ServerException(ServerFailure.FORBIDDEN)
            else -> throw ServerException(ServerFailure.UNSUPPORTED, info.errorCode)
        }
        val source = info.mediaSources.firstOrNull { it.id == request.target.mediaSourceId }
            ?: info.mediaSources.firstOrNull { !it.isPlaceholder }
            ?: throw ServerException(ServerFailure.NOT_FOUND)
        val (url, method) = when {
            source.supportsDirectPlay && request.capabilities.allowDirectPlay -> buildUrl(
                session.apiRoot,
                "/Videos/${pathSegment(itemId)}/stream",
                mapOf(
                    "static" to "true",
                    "mediaSourceId" to source.id,
                    "playSessionId" to info.playSessionId,
                    "deviceId" to deviceId,
                    "tag" to source.eTag,
                    API_KEY to session.token,
                ),
            ) to ServerPlayMethod.DIRECT_PLAY

            source.transcodingUrl != null -> withApiKey(session.resolve(source.transcodingUrl), session.token) to
                if (source.supportsDirectStream) ServerPlayMethod.DIRECT_STREAM else ServerPlayMethod.TRANSCODE

            else -> throw ServerException(ServerFailure.UNSUPPORTED)
        }
        val subtitles = source.mediaStreams
            .filter { it.type.equals("Subtitle", ignoreCase = true) && it.deliveryMethod.equals("External", ignoreCase = true) }
            .mapNotNull { stream ->
                val deliveryUrl = stream.deliveryUrl ?: return@mapNotNull null
                StreamSubtitle(
                    url = withApiKey(session.resolve(deliveryUrl), session.token),
                    language = stream.language ?: "und",
                    name = stream.displayTitle,
                )
            }
        return ServerPlaybackSession(
            target = request.target,
            mediaSourceId = source.id,
            url = url,
            headers = emptyMap(),
            subtitles = subtitles,
            playSessionId = info.playSessionId,
            playMethod = method,
            audioTracks = audioTracks(source, url, request.audioStreamIndex),
            burnInSubtitles = burnInSubtitles(source, url),
            transcodeReasons = transcodeReasons(url),
        )
    }

    private fun audioTracks(source: MediaSource, url: String, requestedIndex: Int?): List<ServerTrack> {
        val selected = queryValue(url, "AudioStreamIndex")?.toIntOrNull() ?: requestedIndex ?: source.defaultAudioStreamIndex
        return source.mediaStreams
            .filter { it.type.equals("Audio", ignoreCase = true) }
            .mapNotNull { it.track(selected) }
    }

    private fun burnInSubtitles(source: MediaSource, url: String): List<ServerTrack> {
        val selected = queryValue(url, "SubtitleStreamIndex")?.toIntOrNull()
        return source.mediaStreams
            .filter { it.type.equals("Subtitle", ignoreCase = true) && it.deliveryMethod.equals("Encode", ignoreCase = true) }
            .mapNotNull { it.track(selected) }
    }

    private fun MediaStream.track(selected: Int?): ServerTrack? {
        val index = index ?: return null
        return ServerTrack(
            index = index,
            label = displayTitle ?: language ?: index.toString(),
            language = language,
            selected = index == selected,
        )
    }

    private fun transcodeReasons(url: String): List<String> =
        queryValue(url, "TranscodeReasons")
            ?.decodeURLQueryComponent()
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            .orEmpty()

    override suspend fun report(
        session: ServerSession,
        playback: ServerPlaybackSession,
        event: ServerPlaybackEvent,
    ) {
        val path = when (event.type) {
            ServerPlaybackEventType.START -> "/Sessions/Playing"
            ServerPlaybackEventType.STOP -> "/Sessions/Playing/Stopped"
            else -> "/Sessions/Playing/Progress"
        }
        val report = PlaybackReport(
            itemId = playback.target.item.itemId,
            mediaSourceId = playback.mediaSourceId,
            playSessionId = playback.playSessionId,
            positionTicks = event.positionMs.coerceAtLeast(0L) * TICKS_PER_MS,
            isPaused = event.isPaused,
            playMethod = playback.playMethod.wireName,
            eventName = when (event.type) {
                ServerPlaybackEventType.PAUSE -> "Pause"
                ServerPlaybackEventType.RESUME -> "Unpause"
                ServerPlaybackEventType.PROGRESS -> "TimeUpdate"
                else -> null
            },
        )
        client.execute(
            method = HttpMethod.Post,
            baseUrl = session.apiRoot,
            path = path,
            token = session.token,
            body = client.json.encodeToString(PlaybackReport.serializer(), report),
        )
    }

    internal fun isSupportedVersion(version: String?): Boolean {
        val actual = version?.split('.')?.map { it.takeWhile(Char::isDigit).toIntOrNull() } ?: return false
        if (actual.firstOrNull() == null) return false
        for ((index, minimum) in minimumVersion.split('.').map(String::toInt).withIndex()) {
            val part = actual.getOrNull(index) ?: 0
            if (part != minimum) return part > minimum
        }
        return true
    }

    private suspend fun item(session: ServerSession, itemId: String, fields: String): BaseItem =
        get(session, itemEndpoint(session.userId, itemId), BaseItem.serializer(), mapOf("fields" to fields))

    private suspend fun <T> get(
        session: ServerSession,
        endpoint: Endpoint,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String?> = emptyMap(),
    ): T = client.get(session.apiRoot, endpoint.path, deserializer, session.token, endpoint.query + query)

    private fun mapper(session: ServerSession) = MediaBrowserMapper(session.apiRoot, session.connection.id)

    private fun itemQuery(library: ServerLibrary): Map<String, String?> = mapOf(
        "parentId" to library.id,
        "recursive" to (library.kind != ServerMediaKind.COLLECTION).toString(),
        "includeItemTypes" to library.kind.itemType().takeUnless { library.kind == ServerMediaKind.COLLECTION },
        "fields" to LIST_FIELDS,
        "imageTypeLimit" to "1",
        "enableImageTypes" to "Primary,Backdrop,Logo,Thumb",
    )

    private val ServerSession.userId: String
        get() = connection.remoteUserId

    private val ServerSession.apiRoot: String
        get() = connection.address + apiPath

    private fun ServerSession.resolve(serverUrl: String): String =
        if (apiPath.isNotEmpty() && serverUrl.startsWith(apiPath, ignoreCase = true)) {
            connection.address + serverUrl
        } else {
            apiRoot + serverUrl
        }

    private fun ServerMediaKind.itemType(): String = when (this) {
        ServerMediaKind.MOVIE -> "Movie"
        ServerMediaKind.SERIES -> "Series"
        ServerMediaKind.COLLECTION -> "BoxSet"
        ServerMediaKind.MIXED -> "Movie,Series"
    }

    private fun deviceProfile(capabilities: ServerPlayerCapabilities) = DeviceProfile(
        name = "Nuvio",
        maxStreamingBitrate = MAX_STREAMING_BITRATE,
        directPlayProfiles = if (capabilities.directPlayAll && capabilities.allowDirectPlay) {
            listOf(DirectPlayProfile())
        } else {
            listOf(
                DirectPlayProfile(
                    container = "mp4,m4v,mkv,webm,mov",
                    videoCodec = "h264,hevc,vp8,vp9,av1",
                    audioCodec = "aac,mp3,ac3,eac3,flac,opus,vorbis",
                ),
            )
        },
        transcodingProfiles = listOf(
            TranscodingProfile(
                container = "ts",
                videoCodec = "hevc,h264",
                audioCodec = "aac,mp3,ac3",
                protocol = "hls",
            ),
        ),
        subtitleProfiles = EMBEDDED_SUBTITLES.map { SubtitleProfile(format = it, method = "Embed") } +
            TEXT_SUBTITLES.map { SubtitleProfile(format = it, method = "External") } +
            IMAGE_SUBTITLES.map { SubtitleProfile(format = it, method = "Encode") },
    )

    private fun withApiKey(url: String, token: String): String {
        if (queryValue(url, API_KEY) != null || queryValue(url, "ApiKey") != null) return url
        return url + (if ('?' in url) "&" else "?") + "$API_KEY=$token"
    }

    private fun queryValue(url: String, name: String): String? =
        url.substringAfter('?', "")
            .split('&')
            .firstOrNull { it.substringBefore('=').equals(name, ignoreCase = true) }
            ?.substringAfter('=', "")

    private companion object {
        const val API_KEY = "api_key"
        const val AIOMETADATA_NAME = "AIOMetadata"
        const val MAX_STREAMING_BITRATE = 1_000_000_000L
        const val TITLE_LOOKUP_LIMIT = 20
        const val LIST_FIELDS = "Overview,Genres,ProviderIds,PremiereDate"
        const val DETAIL_FIELDS = "Overview,Genres,ProviderIds,People,Studios,PremiereDate,EndDate"
        val TEXT_SUBTITLES = listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt")
        val IMAGE_SUBTITLES = listOf("pgssub", "dvdsub", "dvbsub")
        val EMBEDDED_SUBTITLES = TEXT_SUBTITLES + "mov_text" + IMAGE_SUBTITLES
    }
}
