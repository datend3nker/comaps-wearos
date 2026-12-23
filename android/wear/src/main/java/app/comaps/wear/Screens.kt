package app.comaps.wear

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.WearLink
import app.organicmaps.sdk.R as SdkR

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
fun NavScreen(state: NavState, onStop: (() -> Unit)? = null) {
    KeepScreenOn()
    val context = LocalContext.current
    LaunchedEffect(state.turn, state.street, state.exitNum) {
        context.getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE))
    }
    val icon = if (state.pedestrian) PedestrianTurnDirection.entries.getOrNull(state.turn)?.turnRes
    else CarDirection.entries.getOrNull(state.turn)?.turnRes

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Image(
                painter = painterResource(icon?.takeIf { it != 0 } ?: SdkR.drawable.ic_turn_straight),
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
        if (onStop != null) CompactChip(
            onClick = onStop,
            label = { Text(stringResource(R.string.stop)) },
            colors = ChipDefaults.secondaryChipColors()
        )
    }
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
fun StandaloneScreen() {
    val engine = Standalone
    val navigation = engine.navigation
    val missing = engine.missing
    when {
        navigation != null -> Column {
            NavScreen(navigation, engine::stopNavigation)
            if (BuildConfig.DEBUG && WearLink.isEmulator()) LaunchedEffect(Unit) { engine.simulate() }
        }

        !engine.ready -> Message(engine.error ?: stringResource(R.string.engine_starting), busy = engine.error == null)
        engine.building -> Message(
            stringResource(R.string.routing), busy = true, action = stringResource(R.string.stop),
            onAction = engine::stopNavigation
        )

        engine.location == null -> Message(stringResource(R.string.waiting_gps), busy = true)
        missing != null -> when {
            missing.percent != null -> Message(stringResource(R.string.downloading, missing.name, missing.percent), busy = true)
            else -> Message(
                stringResource(if (missing.failed) R.string.download_failed else R.string.map_needed, missing.name),
                action = stringResource(R.string.download), onAction = engine::download
            )
        }

        else -> DestinationScreen()
    }
}

@Composable
private fun DestinationScreen() {
    val engine = Standalone
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    val label = stringResource(R.string.search_hint)

    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    engine.search(query)
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF303030), RoundedCornerShape(24.dp))
                    .padding(12.dp)
                    .semantics { contentDescription = label },
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.Center) {
                        if (query.isEmpty()) Text(label, color = Color.LightGray)
                        field()
                    }
                }
            )
        }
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
                { engine.navigateTo(result) },
                details?.let { "${it.distance.mDistanceStr} ${stringResource(it.distance.mUnits.mStringRes)} · ${it.region}" },
                selected = false
            )
        }
    }
}
