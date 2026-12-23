package app.comaps.wear

import android.app.Application
import android.content.Context
import app.organicmaps.sdk.OrganicMaps
import app.organicmaps.sdk.location.AndroidNativeProvider
import app.organicmaps.sdk.location.BaseLocationProvider
import app.organicmaps.sdk.location.LocationProviderFactory
import app.organicmaps.sdk.util.ConnectionState

class WearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The engine asks for the connection state while it starts.
        ConnectionState.INSTANCE.initialize(this)
    }

    /** The phone's engine. Only touched in standalone mode, so companion mode stays light. */
    val engine by lazy {
        OrganicMaps(
            this, "wear", packageName, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, "$packageName.provider",
            object : LocationProviderFactory {
                override fun isGoogleLocationAvailable(context: Context) = false
                override fun getProvider(context: Context, listener: BaseLocationProvider.Listener) =
                    AndroidNativeProvider(context, listener)
            })
    }
}
