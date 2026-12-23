package app.comaps.wear

import androidx.wear.input.RemoteInputIntentHelper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.app.RemoteInput
import android.location.Location
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.organicmaps.sdk.MapController
import app.organicmaps.sdk.MapRenderingListener
import app.organicmaps.sdk.MapView
import app.organicmaps.sdk.location.LocationHelper
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Text
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.PedestrianTurnDirection
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.Place
import app.organicmaps.sdk.wear.WearLink
import app.organicmaps.sdk.R as SdkR

private const val QUERY = "query"

/** Keeps the screen on for as long as this is shown. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun distance(value: String, units: Int): String {
    val unit = Distance.Units.entries.getOrNull(units) ?: return value
    return "$value ${stringResource(unit.mStringRes)}"
}

/** The arrow screen, shared by both modes. Buzzes when the next manoeuvre changes. */
@Composable
fun NavScreen(
    state: NavState,
    onStop: (() -> Unit)? = null,
    locationHelper: LocationHelper? = null,
    toPhone: (() -> Unit)? = null,
) {
    KeepScreenOn()
    val context = LocalContext.current
    LaunchedEffect(state.turn, state.street, state.exitNum) {
        context.getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE))
    }
    // The map takes over close to a turn; a tap flips between map and arrow until the next turn.
    val near = state.turnUnits == Distance.Units.Meters.ordinal &&
        (state.turnDistance.toIntOrNull() ?: Int.MAX_VALUE) <= MAP_WITHIN_M
    // What the user tapped wins until the next turn; before that the distance decides.
    var chosenMap by remember(state.turn, state.street, state.exitNum) { mutableStateOf<Boolean?>(null) }
    val icon = if (state.pedestrian) PedestrianTurnDirection.entries.getOrNull(state.turn)?.turnRes
    else CarDirection.entries.getOrNull(state.turn)?.turnRes

    val turnIcon = painterResource(icon?.takeIf { it != 0 } ?: SdkR.drawable.ic_turn_straight)
    if (locationHelper != null && (chosenMap ?: near)) {
        Box(Modifier.fillMaxSize()) {
            EngineMap(locationHelper)
            // The map takes touches itself, so only this strip switches back to the arrow.
            Row(
                Modifier.align(Alignment.TopCenter).background(Color.Black.copy(alpha = 0.75f), CircleShape)
                    .clickable { chosenMap = false }.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(turnIcon, stringResource(R.string.next_turn), Modifier.size(28.dp), colorFilter = ColorFilter.tint(Color.White))
                if (state.exitNum > 0) Text("${state.exitNum}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(" " + distance(state.turnDistance, state.turnUnits), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().clickable { chosenMap = true }.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Image(
                painter = turnIcon,
                contentDescription = stringResource(R.string.next_turn),
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(72.dp)
            )
            if (state.exitNum > 0) Text("${state.exitNum}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Text(distance(state.turnDistance, state.turnUnits), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(state.street, fontSize = 14.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        Text(
            "${distance(state.targetDistance, state.targetUnits)} · ${(state.secondsLeft + 59) / 60} min",
            fontSize = 12.sp,
            color = Color.LightGray
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onStop != null) CompactChip(
                onClick = onStop,
                label = { Text(stringResource(R.string.stop)) },
                colors = ChipDefaults.secondaryChipColors()
            )
            if (toPhone != null) CompactChip(
                onClick = toPhone,
                label = { Text(stringResource(R.string.to_phone)) },
                colors = ChipDefaults.secondaryChipColors()
            )
        }
    }
}

private const val MAP_WITHIN_M = 200

/** The CoMaps renderer itself, drawing the watch's own maps with the route and position. */
@Composable
private fun EngineMap(locationHelper: LocationHelper) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val map = remember {
        val view = MapView(context)
        view to MapController(view, locationHelper, object : MapRenderingListener {}, null, false)
    }
    DisposableEffect(owner) {
        owner.lifecycle.addObserver(map.second)
        onDispose {
            owner.lifecycle.removeObserver(map.second)
            map.second.onPause(owner)
        }
    }
    AndroidView({ map.first }, Modifier.fillMaxSize())
}

@Composable
fun Message(text: String, busy: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (busy) CircularProgressIndicator(modifier = Modifier.padding(bottom = 8.dp))
        Text(text, textAlign = TextAlign.Center)
        if (action != null) CompactChip(
            onClick = onAction, label = { Text(action) }, modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun Choice(label: String, onClick: () -> Unit, secondary: String? = null, selected: Boolean = true) {
    Chip(
        onClick = onClick,
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = secondary?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        colors = if (selected) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun HomeScreen(onCompanion: () -> Unit, onStandalone: () -> Unit) {
    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(40.dp))
        }
        item { Choice(stringResource(R.string.mode_companion), onCompanion, stringResource(R.string.mode_companion_hint)) }
        item { Choice(stringResource(R.string.mode_standalone), onStandalone, stringResource(R.string.mode_standalone_hint)) }
    }
}

@Composable
fun CompanionScreen(state: NavState?) {
    when {
        state == null -> Message(stringResource(R.string.companion_waiting), busy = true)
        !state.active -> Message(stringResource(R.string.companion_idle))
        else -> NavScreen(state)
    }
}

@Composable
fun StandaloneScreen(toPhone: (() -> Unit)? = null) {
    val engine = Standalone
    val navigation = engine.navigation
    val missing = engine.missing
    when {
        navigation != null -> Column {
            NavScreen(navigation, engine::stopNavigation, engine.locationHelper, toPhone)
            if (BuildConfig.DEBUG && WearLink.isEmulator()) LaunchedEffect(Unit) { engine.simulate() }
        }

        !engine.ready -> Message(engine.error ?: stringResource(R.string.engine_starting), busy = engine.error == null)
        engine.building -> Message(
            stringResource(R.string.routing), busy = true, action = stringResource(R.string.stop),
            onAction = engine::stopNavigation
        )

        engine.location == null -> Message(stringResource(R.string.waiting_gps), busy = true)
        missing != null -> when {
            missing.percent != null -> {
                KeepScreenOn()
                Message(stringResource(R.string.downloading, missing.name, missing.percent), busy = true)
            }

            else -> Message(
                stringResource(if (missing.failed) R.string.download_failed else R.string.map_needed, missing.name),
                action = stringResource(
                    if (ConnectionState.INSTANCE.isMobileConnected) R.string.download_mobile else R.string.download
                ),
                onAction = engine::download
            )
        }

        else -> DestinationScreen()
    }
}

@Composable
private fun DestinationScreen() {
    val engine = Standalone
    val label = stringResource(R.string.search_hint)
    // The system's input screen: keyboard or voice.
    val input = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(QUERY)
            ?.let { engine.search(it.toString()) }
    }
    val ask = {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(RemoteInput.Builder(QUERY).setLabel(label).build()))
        input.launch(intent)
    }

    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        item { Choice(label, ask) }
        item {
            val routers = remember { listOf(Router.Pedestrian, Router.Bicycle, Router.Vehicle) }
            val names = listOf(R.string.walk, R.string.bike, R.string.car)
            val next = routers[(routers.indexOf(engine.router) + 1) % routers.size]
            CompactChip(
                onClick = { engine.router = next },
                label = { Text(stringResource(names[routers.indexOf(engine.router)])) },
                colors = ChipDefaults.secondaryChipColors()
            )
        }
        engine.error?.let { item { Text(it, color = Color(0xFFFF8A80), textAlign = TextAlign.Center) } }
        if (engine.searching && engine.results.isEmpty()) item { CircularProgressIndicator() }
        items(engine.results.size) { index ->
            val result = engine.results[index]
            val details = result.description
            Choice(
                result.name.ifEmpty { details?.localizedFeatureType.orEmpty() },
                { engine.navigateTo(result.name, result.lat, result.lon) },
                details?.let { "${it.distance.mDistanceStr} ${stringResource(it.distance.mUnits.mStringRes)} · ${it.region}" },
                selected = false
            )
        }
        // The phone's bookmarks, nearest first, until a search replaces them.
        val at = engine.location
        if (at != null && engine.results.isEmpty() && SavedPlaces.places.isNotEmpty()) {
            item { Text(stringResource(R.string.saved_places), fontSize = 12.sp, color = Color.LightGray) }
            val nearest = SavedPlaces.places.map { it to metersTo(at, it) }.sortedBy { it.second }
            items(nearest.size) { index ->
                val (place, meters) = nearest[index]
                Choice(
                    place.name,
                    { engine.navigateTo(place.name, place.lat, place.lon) },
                    if (meters < 1000) "${meters.toInt()} m" else "%.1f km".format(meters / 1000),
                    selected = false
                )
            }
        }
    }
}

private fun metersTo(from: Location, place: Place): Float {
    val result = FloatArray(1)
    Location.distanceBetween(from.latitude, from.longitude, place.lat, place.lon, result)
    return result[0]
}
