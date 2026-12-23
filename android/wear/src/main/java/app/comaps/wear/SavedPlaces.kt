package app.comaps.wear

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.organicmaps.sdk.wear.Place
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** The phone's bookmarks as last received, kept so they are there without the phone. Main thread only. */
object SavedPlaces {
    var places by mutableStateOf<List<Place>>(emptyList())
        private set

    private const val FILE = "places.bin"

    fun load(context: Context) {
        val file = AtomicFile(File(context.filesDir, FILE))
        if (!file.baseFile.exists()) return
        try {
            places = DataInputStream(file.openRead().buffered()).use { Place.readList(it) }
        } catch (e: IOException) {
            // Cut short or from another version: the phone sends them again.
            Log.w("SavedPlaces", "load: ${e.message}")
        }
    }

    fun update(context: Context, received: List<Place>) {
        if (received == places) return
        places = received
        // Keeps the old list when writing fails half way.
        val file = AtomicFile(File(context.filesDir, FILE))
        var out: FileOutputStream? = null
        try {
            out = file.startWrite()
            val data = DataOutputStream(out.buffered())
            Place.writeList(data, received)
            data.flush()
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            Log.w("SavedPlaces", "save: ${e.message}")
        }
    }
}
