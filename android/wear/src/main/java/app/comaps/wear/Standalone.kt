package app.comaps.wear

import android.location.Location
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.DownloadResourcesLegacyActivity as WorldMaps
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.bookmarks.data.FeatureId
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.search.SearchEngine
import app.organicmaps.sdk.search.SearchListener
import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.Place

/** A map region that has to be on the watch before it can search or route there. */
data class Region(val id: String, val name: String, val percent: Int?, val failed: Boolean)

/**
 * Navigation run by the watch itself: GPS, map download, search and routing, all from the CoMaps engine.
 * A process singleton like the engine it drives. Main thread only.
 */
object Standalone {
    var ready by mutableStateOf(false)
        private set
    var location by mutableStateOf<Location?>(null)
        private set

    /** Set while the map for the current position or a route is missing. */
    var missing by mutableStateOf<Region?>(null)
        private set
    var results by mutableStateOf<List<SearchResult>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var building by mutableStateOf(false)
        private set
    var navigation by mutableStateOf<NavState?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var router by mutableStateOf(Router.Pedestrian)

    private var app: WearApp? = null

    /** Whether the screen is in front, so GPS is wanted even without a route. */
    private var shown = false

    /** [missing] is what the last route needs, not the map for the current position. */
    private var missingForRoute = false

    /** Where the current or requested route ends. */
    var destination: Place? = null
        private set
    private var searchId = 0L

    /** The phone's running route, waiting to be continued here, and when it was last heard of. */
    private var handover: NavState? = null
    private var handoverAt = 0L

    /** Takes what the phone last reported; a phone that stopped navigating withdraws the offer. */
    fun offerHandover(phone: NavState) {
        handover = phone.takeIf { it.active && !it.destinationLat.isNaN() }
        handoverAt = SystemClock.elapsedRealtime()
    }

    fun start(application: WearApp) {
        app = application
        shown = true
        if (ready) {
            resume()
            return
        }
        try {
            application.engine.init {
                ready = true
                MapManager.nativeSubscribe(storage)
                SearchEngine.INSTANCE.addListener(search)
                RoutingController.get().attach(routing)
                if (WorldMaps.nativeGetBytesToDownload() > 0) missing = Region(WORLD, WORLD_NAME, null, false)
                resume()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Engine failed to start", e)
            error = "Engine failed to start: ${e.message}"
        }
    }

    /** Listens for positions. Needs the location permission. */
    private fun resume() {
        if (!shown && navigation == null && !building) return
        val helper = app?.engine?.locationHelper ?: return
        helper.addListener(listener)
        if (!helper.isActive) helper.start()
    }

    /** Stops GPS when the screen is left, unless a route is being followed. */
    fun pause() {
        shown = false
        releaseLocation()
    }

    private fun releaseLocation() {
        val helper = app?.engine?.takeIf { ready }?.locationHelper ?: return
        if (navigation != null || building) return
        helper.removeListener(listener)
        helper.stop()
    }

    private val listener = object : LocationListener {
        override fun onLocationUpdated(updated: Location) {
            location = updated
            if (!RoutingController.get().isNavigating) {
                checkRegion(updated)
                takeOver()
                return
            }
            if (Framework.nativeIsRouteFinished()) {
                stopNavigation()
                return
            }
            val info = Framework.nativeGetRouteFollowingInfo() ?: return
            RoutingController.get().updateCachedRoutingInfo(info)
            navigation = NavState.from(info, Router.get(), null)
        }
    }

    private fun checkRegion(at: Location) {
        // GPS updates must not take away the download a route asked for.
        if (missing?.id == WORLD || missingForRoute) return
        val id = MapManager.nativeFindCountry(at.latitude, at.longitude)
        if (id.isNullOrEmpty() || MapManager.nativeGetStatus(id) in PRESENT) {
            if (missing?.percent == null) missing = null
        } else if (missing?.id != id) {
            missing = Region(id, MapManager.nativeGetName(id), null, false)
        }
    }

    fun download() {
        val region = missing ?: return
        missing = region.copy(percent = 0, failed = false)
        // The button said so: the engine otherwise refuses to download over mobile data.
        if (ConnectionState.INSTANCE.isMobileConnected) MapManager.nativeEnableDownloadOn3g()
        if (region.id == WORLD) downloadWorld() else MapManager.startDownload(region.id)
    }

    fun dismissMissing() {
        missing = null
        missingForRoute = false
    }

    /** The engine needs the world overview maps before it can fetch any region. */
    private fun downloadWorld() {
        val total = WorldMaps.nativeGetBytesToDownload()
        val listener = object : WorldMaps.Listener {
            override fun onProgress(bytesDownloaded: Int) {
                missing = missing?.copy(percent = (100L * bytesDownloaded / total.coerceAtLeast(1)).toInt())
            }

            override fun onFinish(errorCode: Int) {
                when {
                    errorCode != WorldMaps.ERR_DOWNLOAD_SUCCESS -> missing = missing?.copy(percent = null, failed = true)
                    // One file per call.
                    WorldMaps.nativeStartNextFileDownload(this) == WorldMaps.ERR_NO_MORE_FILES -> missing = null
                }
            }
        }
        if (WorldMaps.nativeStartNextFileDownload(listener) == WorldMaps.ERR_NO_MORE_FILES) missing = null
    }

    private val storage = object : MapManager.StorageCallback {
        override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
            val region = missing ?: return
            val change = data.lastOrNull { it.countryId == region.id } ?: return
            when (change.newStatus) {
                CountryItem.STATUS_DONE -> dismissMissing()
                CountryItem.STATUS_FAILED -> missing = region.copy(percent = null, failed = true)
            }
        }

        override fun onProgress(countryId: String, localSize: Long, remoteSize: Long) {
            val region = missing ?: return
            if (countryId == region.id && remoteSize > 0)
                missing = region.copy(percent = (100 * localSize / remoteSize).toInt())
        }
    }

    fun search(query: String) {
        val at = location ?: return
        val context = app ?: return
        if (query.isBlank()) return
        error = null
        results = emptyList()
        searching = SearchEngine.INSTANCE.search(
            context, query.trim(), false, ++searchId, true, at.latitude, at.longitude
        )
    }

    private val search = object : SearchListener {
        override fun onResultsUpdate(results: Array<SearchResult>, timestamp: Long) {
            if (timestamp == searchId)
                this@Standalone.results = results.filter { it.type == SearchResult.TYPE_RESULT }.take(MAX_RESULTS)
        }

        override fun onResultsEnd(timestamp: Long) {
            if (timestamp != searchId) return
            searching = false
            if (this@Standalone.results.isEmpty()) error = "Nothing found"
        }
    }

    fun navigateTo(name: String, lat: Double, lon: Double) = routeTo(name, lat, lon)

    private fun takeOver() {
        val phone = handover ?: return
        if (missing != null || building) return
        handover = null
        if (SystemClock.elapsedRealtime() - handoverAt > HANDOVER_VALID_MS) return
        // Transit and ruler routes have no turns to show.
        router = Router.entries.getOrNull(phone.router)?.takeIf { it in HANDOVER_ROUTERS } ?: return
        routeTo("", phone.destinationLat, phone.destinationLon)
    }

    private fun routeTo(name: String, lat: Double, lon: Double) {
        val at = location ?: return
        SearchEngine.INSTANCE.cancel()
        searching = false
        error = null
        building = true
        destination = Place(name, lat, lon)
        // Now, while on screen: the route may be ready only after the user looked away.
        app?.let(NavigationKeepAlive::start)
        val from = MapObject.createMapObject(
            FeatureId.EMPTY, MapObject.MY_POSITION, "", "", at.latitude, at.longitude
        )
        val to = MapObject.createMapObject(
            FeatureId.EMPTY, MapObject.SEARCH, name, "", lat, lon
        )
        RoutingController.get().prepare(from, to, router)
    }

    val locationHelper get() = app?.engine?.locationHelper

    fun stopNavigation() {
        building = false
        navigation = null
        results = emptyList()
        app?.engine?.locationHelper?.restartWithNewMode()
        RoutingController.get().cancel()
        app?.let(NavigationKeepAlive::stop)
        if (!shown) releaseLocation()
    }

    /** Debug builds on an emulator: drives along the built route instead of waiting for GPS. */
    fun simulate() {
        app?.engine?.locationHelper?.startNavigationSimulation(Framework.nativeGetRouteJunctionPoints(10.0))
    }

    private val routing = object : RoutingController.Container {
        override fun showRoutePlan(show: Boolean, completionListener: Runnable?) {
            completionListener?.run()
        }

        override fun onBuiltRoute() {
            // The controller is still in the middle of handling the result.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!building) return@post
                building = false
                RoutingController.get().start()
                navigation = Framework.nativeGetRouteFollowingInfo()
                    ?.let { NavState.from(it, Router.get(), null) }
                    ?: NavState.IDLE
            }
        }

        override fun onCommonBuildError(lastResultCode: Int, lastMissingMaps: Array<String>) {
            building = false
            val needed = lastMissingMaps.firstOrNull()
            if (needed != null) {
                missing = Region(needed, MapManager.nativeGetName(needed), null, false)
                missingForRoute = true
            }
            error = if (lastResultCode == ResultCodes.NEED_MORE_MAPS) "A map is missing" else "No route found"
            app?.let(NavigationKeepAlive::stop)
            if (!shown) releaseLocation()
        }

        override fun onDrivingOptionsBuildError() {
            building = false
            error = "No route with these driving options"
            app?.let(NavigationKeepAlive::stop)
            if (!shown) releaseLocation()
        }
    }

    private const val TAG = "Standalone"
    private const val MAX_RESULTS = 15
    private const val HANDOVER_VALID_MS = 10 * 60 * 1000L
    private val HANDOVER_ROUTERS = setOf(Router.Vehicle, Router.Pedestrian, Router.Bicycle)
    private const val WORLD = ""
    private const val WORLD_NAME = "World map"
    private val PRESENT = setOf(CountryItem.STATUS_DONE, CountryItem.STATUS_UPDATABLE)
}
