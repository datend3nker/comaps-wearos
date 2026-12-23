package app.organicmaps.wear;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import app.organicmaps.MwmApplication;
import app.organicmaps.R;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.bookmarks.data.FeatureId;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import app.organicmaps.sdk.wear.RouteRequest;

/**
 * A route the watch hands over. It is planned as soon as the map is on screen, and the user starts it there.
 * Apps may not open themselves from the background, so until then a notification asks for a tap.
 */
public final class WearRouteRequests
{
  private static final String TAG = WearRouteRequests.class.getSimpleName();
  private static final String CHANNEL = "wear_route";
  private static final int NOTIFICATION_ID = 0x7EA2;
  private static final long VALID_MS = 10 * 60 * 1000;

  @Nullable
  private static RouteRequest sPending;
  private static long sPendingAt;
  @Nullable
  private static Context sScreen;

  private WearRouteRequests() {}

  @MainThread
  static void receive(@NonNull Context context, @NonNull RouteRequest request)
  {
    sPending = request;
    sPendingAt = SystemClock.elapsedRealtime();
    if (sScreen != null)
      plan(sScreen);
    else
      notifyUser(context);
  }

  @MainThread
  public static void onScreenShown(@NonNull Context activity)
  {
    sScreen = activity;
    // The screen is still setting up: plan once it is done.
    if (sPending != null)
      new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
        if (sScreen != null)
          plan(sScreen);
      });
  }

  @MainThread
  public static void onScreenHidden()
  {
    sScreen = null;
  }

  private static void plan(@NonNull Context context)
  {
    final RouteRequest request = sPending;
    sPending = null;
    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    if (request == null || SystemClock.elapsedRealtime() - sPendingAt > VALID_MS)
      return;
    final Router[] routers = Router.values();
    if (request.router < 0 || request.router >= routers.length)
      return;
    final MapObject to = MapObject.createMapObject(FeatureId.EMPTY, MapObject.SEARCH, request.destination.name, "",
                                                   request.destination.lat, request.destination.lon);
    RoutingController.get().prepare(MwmApplication.from(context).getLocationHelper().getMyPosition(), to,
                                    routers[request.router]);
  }

  @SuppressLint("MissingPermission") // Checked right before.
  private static void notifyUser(@NonNull Context context)
  {
    final NotificationManagerCompat manager = NotificationManagerCompat.from(context);
    final Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
    if (open == null || !manager.areNotificationsEnabled())
    {
      Logger.w(TAG, "Cannot tell the user about the route from the watch");
      return;
    }
    manager.createNotificationChannel(
        new NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.wear_route_channel))
            .build());
    manager.notify(NOTIFICATION_ID,
                   new NotificationCompat.Builder(context, CHANNEL)
                       .setSmallIcon(R.drawable.ic_logo_small)
                       .setContentTitle(context.getString(R.string.wear_route_title))
                       .setContentText(context.getString(R.string.wear_route_text))
                       .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                                                                   PendingIntent.FLAG_IMMUTABLE))
                       .setAutoCancel(true)
                       .setTimeoutAfter(VALID_MS)
                       .build());
  }
}
