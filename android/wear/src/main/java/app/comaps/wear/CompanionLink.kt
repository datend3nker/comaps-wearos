package app.comaps.wear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.organicmaps.sdk.wear.NavState
import app.organicmaps.sdk.wear.WearLink
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket

/**
 * Receives the navigation state from the phone. Keeps reconnecting between [start] and [stop].
 * [onState] gets null while there is no link, and is called on the main thread.
 */
class CompanionLink(context: Context, private val onState: (NavState?) -> Unit) {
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

    private inner class Session : Thread("wearlink") {
        @Volatile
        private var cancelled = false

        @Volatile
        private var socket: Closeable? = null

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
        private fun receive(connect: () -> InputStream) {
            // Sockets have no common read timeout, so a silent link is closed from outside.
            val watchdog = Runnable { closeSocket() }
            try {
                main.postDelayed(watchdog, TIMEOUT_MS)
                val input = DataInputStream(BufferedInputStream(connect()))
                while (!cancelled) {
                    val state = NavState.read(input)
                    main.removeCallbacks(watchdog)
                    main.postDelayed(watchdog, TIMEOUT_MS)
                    publish(state)
                }
            } catch (e: IOException) {
                Log.d(TAG, "no link: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "no permission: ${e.message}")
            } finally {
                main.removeCallbacks(watchdog)
                closeSocket()
            }
        }

        private fun publish(state: NavState?) {
            main.post { if (session === this) onState(state) }
        }

        @SuppressLint("MissingPermission") // A SecurityException is caught in receive().
        private fun candidates(): List<() -> InputStream> {
            if (BuildConfig.DEBUG && WearLink.isEmulator()) {
                return listOf({
                    val tcp = Socket()
                    socket = tcp
                    tcp.connect(java.net.InetSocketAddress("127.0.0.1", WearLink.DEBUG_PORT), 2000)
                    tcp.getInputStream()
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
                    rfcomm.inputStream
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
