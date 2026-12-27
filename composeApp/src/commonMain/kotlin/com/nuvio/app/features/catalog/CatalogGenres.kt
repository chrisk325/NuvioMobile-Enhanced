package com.nuvio.app.features.catalog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.aiometadata.AioMetadataAddon
import com.nuvio.app.features.servers.ServerCatalog
import kotlinx.coroutines.CancellationException

/** A genre a catalog can be filtered by. [key] is what [withGenre] takes. */
internal data class CatalogGenre(val key: String, val name: String)

/** The genres of a catalog, none if it can't be filtered. With [required] it can't be shown without one. */
internal data class CatalogGenres(
    val options: List<CatalogGenre> = emptyList(),
    val required: Boolean = false,
)

/** The key of the genre this catalog is filtered by, null for all of them. */
internal val CatalogTarget.genreKey: String?
    get() = when (this) {
        is CatalogTarget.Addon -> genre
        is CatalogTarget.Server -> genreId
        else -> null
    }

/** The same catalog filtered by another genre, or by none for null. */
internal fun CatalogTarget.withGenre(key: String?): CatalogTarget = when (this) {
    is CatalogTarget.Addon -> copy(genre = key)
    is CatalogTarget.Server -> copy(genreId = key)
    else -> this
}

/** What the manifest of the addon behind [target] says its catalog can be filtered by. */
internal fun addonCatalogGenres(addons: List<ManagedAddon>, target: CatalogTarget.Addon): CatalogGenres {
    val isBuiltIn = AioMetadataAddon.isBuiltInUrl(target.manifestUrl)
    val genre = addons.enabledAddons().firstNotNullOfOrNull { addon ->
        val manifest = addon.manifest ?: return@firstNotNullOfOrNull null
        val isSource = addon.manifestUrl == target.manifestUrl ||
            manifest.transportUrl == target.manifestUrl ||
            // The built-in addon's address changes with its settings.
            (isBuiltIn && AioMetadataAddon.isBuiltInUrl(addon.manifestUrl))
        if (!isSource) return@firstNotNullOfOrNull null
        manifest.catalogs
            .firstOrNull { it.id == target.catalogId && it.type == target.contentType }
            ?.extra
            ?.firstOrNull { it.name == "genre" }
    } ?: return CatalogGenres()
    return CatalogGenres(
        options = genre.options.filter { it.isNotBlank() }.distinct().map { CatalogGenre(key = it, name = it) },
        required = genre.isRequired,
    )
}

/** Genres of media server libraries, kept so that a page returned to has them from its first frame. */
private val serverGenres = mutableMapOf<CatalogTarget, CatalogGenres>()

/** The genres [target] can be filtered by. A media server is asked for its own. */
@Composable
internal fun rememberCatalogGenres(target: CatalogTarget): CatalogGenres = when (target) {
    is CatalogTarget.Addon -> {
        val addonsUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
        remember(addonsUiState.addons, target) { addonCatalogGenres(addonsUiState.addons, target) }
    }

    is CatalogTarget.Server -> {
        val library = target.copy(genreId = null)
        var genres by remember(library) { mutableStateOf(serverGenres[library] ?: CatalogGenres()) }
        LaunchedEffect(library) {
            if (library in serverGenres) return@LaunchedEffect
            val loaded = try {
                ServerCatalog.genres(library)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The page works without them; the next visit asks again.
                return@LaunchedEffect
            }
            genres = CatalogGenres(options = loaded.map { CatalogGenre(key = it.id, name = it.name) })
            if (loaded.isNotEmpty()) serverGenres[library] = genres
        }
        genres
    }

    else -> CatalogGenres()
}
