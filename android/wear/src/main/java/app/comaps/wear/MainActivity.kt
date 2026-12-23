package app.comaps.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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

private enum class Mode { COMPANION, STANDALONE }

class MainActivity : ComponentActivity() {
    private var mode by mutableStateOf<Mode?>(null)
    private var granted by mutableStateOf(false)
    private var linkState by mutableStateOf<NavState?>(null)
    private lateinit var link: CompanionLink
    private var started = false

    private val preferences by lazy { getSharedPreferences("wear", MODE_PRIVATE) }

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { apply() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        link = CompanionLink(this) { state ->
            linkState = state
            state?.let(Standalone::offerHandover)
        }
        mode = Mode.entries.firstOrNull { it.name == preferences.getString(KEY_MODE, null) }

        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                val current = mode
                BackHandler(enabled = current != null) { select(null) }
                when {
                    current == null -> HomeScreen({ select(Mode.COMPANION) }, { select(Mode.STANDALONE) })
                    !granted -> Message(
                        stringResource(R.string.permission_needed), action = stringResource(R.string.allow),
                        onAction = { permissionRequest.launch(permissions(current)) }
                    )

                    current == Mode.COMPANION -> CompanionScreen(linkState)
                    else -> StandaloneScreen()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        apply()
        val current = mode
        if (current != null && !granted) permissionRequest.launch(permissions(current))
    }

    override fun onStop() {
        started = false
        link.stop()
        Standalone.pause()
        super.onStop()
    }

    private fun select(next: Mode?) {
        if (mode == Mode.STANDALONE && next != mode) {
            if (Standalone.navigation != null || Standalone.building) Standalone.stopNavigation()
            Standalone.pause()
        }
        link.stop()
        linkState = null
        mode = next
        preferences.edit().putString(KEY_MODE, next?.name).apply()
        apply()
        if (next != null && !granted) permissionRequest.launch(permissions(next))
    }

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
        when (current) {
            Mode.COMPANION -> link.start()
            Mode.STANDALONE -> Standalone.start(application as WearApp)
        }
    }

    private companion object {
        const val KEY_MODE = "mode"
    }
}
