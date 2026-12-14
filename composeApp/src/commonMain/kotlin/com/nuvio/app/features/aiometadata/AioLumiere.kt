package com.nuvio.app.features.aiometadata

/**
 * LumiereDB, the self-hosted IMDb index AIOMetadata's Popular and Trending catalogs read
 * (AIOMetadata's utils/lumiereLists). It only answers IMDb ids; rows are built like any other.
 */
internal object AioLumiere {
    private const val LIST_PAGE_LIMIT = 50

    /** Cursor pages read at most: Popular is 500 titles deep, Trending 100. */
    private const val MAX_PAGES = 20

    fun base(settings: AioMetadataSettings): String {
        val trimmed = settings.lumiereApiBase.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "LumiereDB address is not set" }
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
    }

    fun listFor(catalogId: String): String? = when (catalogId) {
        "lumiere.popular" -> "popular"
        "lumiere.trending" -> "trending"
        else -> null
    }

    /** Every IMDb id of a list, following its cursor. */
    suspend fun listIds(settings: AioMetadataSettings, list: String, type: String, genreSlug: String?): List<String> {
        val ids = mutableListOf<String>()
        var cursor = ""
        repeat(MAX_PAGES) {
            val url = buildString {
                append(base(settings))
                append("/lists/").append(list)
                append("?type=").append(if (type == "movie") "movies" else "series")
                append("&limit=").append(LIST_PAGE_LIMIT)
                genreSlug?.let { append("&genres=").append(it.aioPercentEncode()) }
                if (cursor.isNotEmpty()) append("&cursor=").append(cursor.aioPercentEncode())
            }
            val response = AioHttp.getObject(url)
            val items = response.objects("items").ifEmpty { response.obj("data")?.objects("items").orEmpty() }
            items.mapNotNullTo(ids) { item -> item.str("tconst")?.takeIf { it.startsWith("tt") } }
            val meta = response.obj("meta") ?: response.obj("data")?.obj("meta")
            cursor = meta?.str("nextCursor").orEmpty()
            if (meta?.bool("hasMore") != true || cursor.isEmpty()) return ids.distinct()
        }
        return ids.distinct()
    }

    /** AIOMetadata's lumiereGenreLabel: "sci-fi" → "Sci-Fi", "tv-movie" → "TV-Movie". */
    fun genreLabel(slug: String): String = slug.split('-').joinToString("-") { part ->
        if (part == "tv") "TV" else part.replaceFirstChar { it.uppercase() }
    }
}
