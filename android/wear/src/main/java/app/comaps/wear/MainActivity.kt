package app.comaps.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.RouteRequest

private enum class Mode { COMPANION, STANDALONE }

class MainActivity : ComponentActivity() {
    private var mode by mutableStateOf<Mode?>(null)
    private var granted by mutableStateOf(false)
    private var linkState by mutableStateOf<NavState?>(null)
    private lateinit var link: CompanionLink
    private var started = false
    private var asked = false

    private val preferences by lazy { getSharedPreferences("wear", MODE_PRIVATE) }

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { apply() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SavedPlaces.load(this)
        link = CompanionLink(this, { state ->
            linkState = state
            // Once on switching over is enough: while on the watch, Stop must not bring the phone's route back.
            if (mode == Mode.COMPANION) state?.let(Standalone::offerHandover)
        }, { SavedPlaces.update(this, it) })
        mode = Mode.entries.firstOrNull { it.name == preferences.getString(KEY_MODE, null) }

        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                val current = mode
                BackHandler(enabled = current != null) {
                    // Panning the map looks like the swipe back. Only the Stop button ends a route.
                    if (current != Mode.STANDALONE || Standalone.navigation == null) select(null)
                }
                when {
                    current == null -> HomeScreen({ select(Mode.COMPANION) }, { select(Mode.STANDALONE) })
                    !granted -> Message(
                        stringResource(R.string.permission_needed), action = stringResource(R.string.allow),
                        onAction = { permissionRequest.launch(permissions(current)) }
                    )

                    current == Mode.COMPANION -> CompanionScreen(linkState)
                    else -> StandaloneScreen(toPhone = linkState?.let { ::sendToPhone })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        apply()
        val current = mode
        if (current != null) requestMissing(current)
    }

    override fun onStop() {
        started = false
        link.stop()
        linkState = null
        Standalone.pause()
        super.onStop()
    }

    private fun select(next: Mode?) {
        if (mode == Mode.STANDALONE && next != mode) {
            if (Standalone.navigation != null || Standalone.building) Standalone.stopNavigation()
            Standalone.dismissMissing()
            Standalone.pause()
        }
        link.stop()
        linkState = null
        mode = next
        preferences.edit().putString(KEY_MODE, next?.name).apply()
        apply()
        if (next != null) requestMissing(next)
    }

    private fun sendToPhone() {
        val to = Standalone.destination ?: return
        link.send(RouteRequest(Standalone.router.ordinal, to)) { sent ->
            Toast.makeText(this, if (sent) R.string.sent_to_phone else R.string.phone_unreachable, Toast.LENGTH_SHORT)
                .show()
        }
    }

    /** Asks for what is needed, and once for what only adds to it. */
    private fun requestMissing(of: Mode) {
        val optional =
            if (of == Mode.STANDALONE && !asked) permissions(Mode.COMPANION) + notificationPermission() else emptyArray()
        asked = true
        var wanted = (permissions(of) + optional).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        // Precise location is only offered when asked for together with the approximate one.
        if (Manifest.permission.ACCESS_FINE_LOCATION in wanted)
            wanted = (wanted + Manifest.permission.ACCESS_COARSE_LOCATION).distinct()
        if (wanted.isNotEmpty()) permissionRequest.launch(wanted.toTypedArray())
    }

    private fun notificationPermission(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        else emptyArray()

    private fun permissions(of: Mode): Array<String> = when (of) {
        Mode.STANDALONE -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Mode.COMPANION ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
            else emptyArray()
    }

    /** Starts whatever the selected mode needs, if it is allowed to. */
    private fun apply() {
        val current = mode ?: return
        granted = permissions(current).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!granted || !started) return
        // Also on the watch: bookmarks and the hand over to the phone. Optional there.
        if (permissions(Mode.COMPANION).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            link.start()
        if (current == Mode.STANDALONE) Standalone.start(application as WearApp)
    }

    private companion object {
        const val KEY_MODE = "mode"
    }
}
