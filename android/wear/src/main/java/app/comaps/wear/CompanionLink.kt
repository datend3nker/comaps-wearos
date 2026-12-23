package app.comaps.wear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.organicmaps.sdk.wear.Place
import app.organicmaps.sdk.wear.RouteRequest
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.WearLink
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.net.Socket

/**
 * The link to the phone. Keeps reconnecting between [start] and [stop].
 * [onState] gets null while there is no link. Both callbacks are called on the main thread.
 */
class CompanionLink(
    context: Context,
    private val onState: (NavState?) -> Unit,
    private val onPlaces: (List<Place>) -> Unit,
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var session: Session? = null

    fun start() {
        if (session == null) session = Session().also { it.start() }
    }

    fun stop() {
        session?.cancel()
        session = null
    }

    /** One at a time, so that two requests cannot mix on the wire. */
    private val sender = Executors.newSingleThreadExecutor()

    /** Asks the connected phone to take over a route. [done] tells on the main thread whether it was sent. */
    fun send(request: RouteRequest, done: (Boolean) -> Unit) {
        val out = session?.output
        if (out == null) {
            done(false)
            return
        }
        // Bluetooth writes can block.
        sender.execute {
            val sent = try {
                request.write(DataOutputStream(out))
                out.flush()
                true
            } catch (e: IOException) {
                Log.w(TAG, "send: ${e.message}")
                false
            }
            main.post { done(sent) }
        }
    }

    private inner class Session : Thread("wearlink") {
        @Volatile
        private var cancelled = false

        @Volatile
        private var socket: Closeable? = null

        @Volatile
        var output: OutputStream? = null
            private set

        fun cancel() {
            cancelled = true
            closeSocket()
            interrupt()
        }

        private fun closeSocket() {
            try {
                socket?.close()
            } catch (e: IOException) {
                Log.w(TAG, "close: ${e.message}")
            }
        }

        override fun run() {
            while (!cancelled) {
                for (connect in candidates()) {
                    if (cancelled) return
                    receive(connect)
                }
                publish(null)
                try {
                    sleep(RETRY_MS)
                } catch (e: InterruptedException) {
                    return
                }
            }
        }

        /** Reads from one phone until the link breaks. */
        private fun receive(connect: () -> Pair<InputStream, OutputStream>) {
            // Sockets have no common read timeout, so a silent link is closed from outside.
            val watchdog = Runnable { closeSocket() }
            try {
                main.postDelayed(watchdog, TIMEOUT_MS)
                val (incoming, outgoing) = connect()
                output = outgoing
                val input = DataInputStream(BufferedInputStream(incoming))
                while (!cancelled) {
                    when (val kind = input.readByte()) {
                        WearLink.FRAME_NAVIGATION -> publish(NavState.read(input))
                        WearLink.FRAME_PLACES -> {
                            val places = Place.readList(input)
                            main.post { if (session === this) onPlaces(places) }
                        }

                        else -> throw IOException("Unknown frame $kind")
                    }
                    main.removeCallbacks(watchdog)
                    main.postDelayed(watchdog, TIMEOUT_MS)
                }
            } catch (e: IOException) {
                Log.d(TAG, "no link: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "no permission: ${e.message}")
            } finally {
                main.removeCallbacks(watchdog)
                output = null
                closeSocket()
                // The last turn is stale now, also while the next phone is being tried.
                publish(null)
            }
        }

        private fun publish(state: NavState?) {
            main.post { if (session === this) onState(state) }
        }

        @SuppressLint("MissingPermission") // A SecurityException is caught in receive().
        private fun candidates(): List<() -> Pair<InputStream, OutputStream>> {
            if (BuildConfig.DEBUG && WearLink.isEmulator()) {
                return listOf({
                    val tcp = Socket()
                    socket = tcp
                    tcp.connect(java.net.InetSocketAddress("127.0.0.1", WearLink.DEBUG_PORT), 2000)
                    tcp.getInputStream() to tcp.getOutputStream()
                })
            }
            val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
            val bonded = try {
                adapter?.takeIf { it.isEnabled }?.bondedDevices.orEmpty()
            } catch (e: SecurityException) {
                emptySet()
            }
            return bonded.map { device ->
                {
                    val rfcomm = device.createRfcommSocketToServiceRecord(WearLink.SERVICE_UUID)
                    socket = rfcomm
                    rfcomm.connect()
                    rfcomm.inputStream to rfcomm.outputStream
                }
            }
        }
    }

    private companion object {
        const val TAG = "CompanionLink"
        const val RETRY_MS = 3000L
        const val TIMEOUT_MS = 4 * WearLink.HEARTBEAT_MS
    }
}
