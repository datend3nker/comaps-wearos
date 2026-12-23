package app.organicmaps.wear;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import app.organicmaps.BuildConfig;
import app.organicmaps.R;
import app.organicmaps.sdk.bookmarks.data.BookmarkCategory;
import app.organicmaps.sdk.bookmarks.data.BookmarkInfo;
import app.organicmaps.sdk.bookmarks.data.BookmarkManager;
import app.organicmaps.sdk.util.concurrency.UiThread;
import app.organicmaps.sdk.util.log.Logger;
import app.organicmaps.sdk.wear.NavState;
import app.organicmaps.sdk.wear.Place;
import app.organicmaps.sdk.wear.RouteRequest;
import app.organicmaps.sdk.wear.WearLink;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Sends the navigation state and the bookmarks to watches and takes route requests from them. Only bonded devices
 * can connect (secure RFCOMM), and only when the user has switched it on. Lives as long as the app process.
 */
public final class WearLinkServer
{
  private static final String TAG = WearLinkServer.class.getSimpleName();
  private static final long REOPEN_DELAY_MS = 5000;
  private static final long PLACES_REFRESH_MS = 10000;
  /** Time for the last state to reach the watch before the connections are cut. */
  private static final long CLOSE_GRACE_MS = 1000;

  // Main thread only.
  @Nullable
  private static WearLinkServer sServer;
  @NonNull
  private static NavState sState = NavState.IDLE;
  // Kept here because SharedPreferences holds its listeners weakly.
  @Nullable
  private static SharedPreferences.OnSharedPreferenceChangeListener sPreferenceListener;

  private interface Connection
  {
    void serve() throws IOException;
  }

  private interface Listener extends Closeable
  {
    /** Blocks until a watch connects. */
    Connection accept() throws IOException;
  }

  private interface Opener
  {
    Listener open() throws IOException;
  }

  private NavState mState = NavState.IDLE;
  private long mRevision;
  private boolean mClosed;
  @NonNull
  private List<Place> mPlaces = Collections.emptyList();
  private long mPlacesRevision;
  @NonNull
  private final Set<Closeable> mClients = new HashSet<>();
  @NonNull
  private final Context mContext;
  @Nullable
  private Listener mBluetooth;
  @Nullable
  private Listener mDebug;

  private WearLinkServer(@NonNull Context context)
  {
    mContext = context;
  }

  /** Runs the server for as long as the user has the watch link switched on. Call once, on the main thread. */
  public static void init(@NonNull Context context)
  {
    if (sPreferenceListener != null)
      return;
    final Context app = context.getApplicationContext();
    final String key = app.getString(R.string.pref_wear_link);
    final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(app);
    sPreferenceListener = (p, changed) ->
    {
      if (key.equals(changed))
        apply(app, p.getBoolean(key, false));
    };
    preferences.registerOnSharedPreferenceChangeListener(sPreferenceListener);
    apply(app, preferences.getBoolean(key, false));
  }

  /** Sends a new navigation state to connected watches. Main thread only. */
  public static void publish(@NonNull NavState state)
  {
    sState = state;
    if (sServer != null)
      sServer.update(state);
  }

  private static void apply(@NonNull Context app, boolean enabled)
  {
    if (enabled && sServer == null)
    {
      final WearLinkServer server = new WearLinkServer(app);
      server.update(sState);
      server.listen("wearlink-bt", () -> server.openBluetooth(app), false);
      if (BuildConfig.DEBUG && WearLink.isEmulator())
        server.listen("wearlink-tcp", server::openDebugSocket, true);
      server.refreshPlaces();
      sServer = server;
    }
    else if (!enabled && sServer != null)
    {
      sServer.stop();
      sServer = null;
    }
  }

  private synchronized void update(@NonNull NavState state)
  {
    mState = state;
    ++mRevision;
    notifyAll();
  }

  private synchronized void stop()
  {
    mClosed = true;
    update(NavState.IDLE);
    close(mBluetooth);
    close(mDebug);
    UiThread.runLater(this::closeClients, CLOSE_GRACE_MS);
  }

  private synchronized void closeClients()
  {
    for (Closeable client : mClients)
      close(client);
    mClients.clear();
  }

  /** @return false when the server has stopped meanwhile and the connection is not wanted. */
  private synchronized boolean register(@NonNull Closeable client)
  {
    if (!mClosed)
      mClients.add(client);
    return !mClosed;
  }

  private synchronized void unregister(@NonNull Closeable client)
  {
    mClients.remove(client);
  }

  private synchronized boolean hasClients()
  {
    return !mClients.isEmpty();
  }

  /** There is no notification for single bookmark changes, so look now and then while a watch listens. */
  private void refreshPlaces()
  {
    if (isClosed())
      return;
    if (hasClients())
      setPlaces(bookmarks());
    UiThread.runLater(this::refreshPlaces, PLACES_REFRESH_MS);
  }

  private synchronized void setPlaces(@NonNull List<Place> places)
  {
    if (places.equals(mPlaces))
      return;
    mPlaces = places;
    ++mPlacesRevision;
    notifyAll();
  }

  @NonNull
  private static List<Place> bookmarks()
  {
    final List<Place> places = new ArrayList<>();
    for (BookmarkCategory category : BookmarkManager.INSTANCE.getCategories())
    {
      for (int i = 0; i < category.getBookmarksCount() && places.size() < Place.MAX_PLACES; ++i)
      {
        final long id = BookmarkManager.INSTANCE.getBookmarkIdByPosition(category.getId(), i);
        final BookmarkInfo info = BookmarkManager.INSTANCE.getBookmarkInfo(id);
        if (info != null)
          places.add(new Place(info.getName(), info.getLat(), info.getLon()));
      }
    }
    return places;
  }

  private void listen(@NonNull String name, @NonNull Opener opener, boolean debug)
  {
    new Thread(() -> {
      while (!isClosed())
      {
        try (Listener listener = opener.open())
        {
          if (!publish(listener, debug))
            return;
          while (true)
          {
            final Connection connection = listener.accept();
            new Thread(() -> serve(connection), name + "-client").start();
          }
        }
        catch (IOException | SecurityException e)
        {
          if (isClosed())
            return;
          // Bluetooth off or permission withdrawn. Try again, it may come back during the ride.
          Logger.w(TAG, name + " is not listening: " + e.getMessage());
          pause();
        }
      }
    }, name).start();
  }

  private synchronized boolean publish(@NonNull Listener listener, boolean debug)
  {
    if (debug)
      mDebug = listener;
    else
      mBluetooth = listener;
    return !mClosed;
  }

  private synchronized boolean isClosed()
  {
    return mClosed;
  }

  private synchronized void pause()
  {
    try
    {
      if (!mClosed)
        wait(REOPEN_DELAY_MS);
    }
    catch (InterruptedException e)
    {
      Thread.currentThread().interrupt();
    }
  }

  private void serve(@NonNull Connection connection)
  {
    try
    {
      connection.serve();
    }
    catch (IOException e)
    {
      Logger.i(TAG, "Watch disconnected: " + e.getMessage());
    }
  }

  /** Serves one watch until it goes away or the server stops. */
  private void talk(@NonNull Closeable socket, @NonNull InputStream in, @NonNull OutputStream out) throws IOException
  {
    if (!register(socket))
      return;
    UiThread.run(() -> setPlaces(bookmarks()));
    new Thread(() -> receive(socket, new DataInputStream(in)), "wearlink-requests").start();
    try
    {
      stream(new DataOutputStream(new BufferedOutputStream(out)));
    }
    finally
    {
      unregister(socket);
    }
  }

  private void receive(@NonNull Closeable socket, @NonNull DataInputStream in)
  {
    try
    {
      while (true)
      {
        final RouteRequest request = RouteRequest.read(in);
        UiThread.run(() -> {
          if (!isClosed())
            WearRouteRequests.receive(mContext, request);
        });
      }
    }
    catch (IOException e)
    {
      Logger.i(TAG, "No more requests: " + e.getMessage());
      // Also ends the writer, which drops a watch that sends what we do not understand.
      close(socket);
    }
  }

  /** Writes what changed, and the state at least once per heartbeat, until the server stops. */
  private void stream(@NonNull DataOutputStream out) throws IOException
  {
    long sent = -1;
    long sentPlaces = 0;
    boolean last = false;
    while (!last)
    {
      final NavState state;
      List<Place> places = null;
      synchronized (this)
      {
        try
        {
          if (sent == mRevision && sentPlaces == mPlacesRevision && !mClosed)
            wait(WearLink.HEARTBEAT_MS);
        }
        catch (InterruptedException e)
        {
          return;
        }
        state = mState;
        sent = mRevision;
        if (sentPlaces != mPlacesRevision)
          places = mPlaces;
        sentPlaces = mPlacesRevision;
        last = mClosed;
      }
      if (places != null)
      {
        out.writeByte(WearLink.FRAME_PLACES);
        Place.writeList(out, places);
      }
      out.writeByte(WearLink.FRAME_NAVIGATION);
      state.write(out);
      out.flush();
    }
  }

  @NonNull
  private Listener openBluetooth(@NonNull Context context) throws IOException
  {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
               != PackageManager.PERMISSION_GRANTED)
      throw new IOException("BLUETOOTH_CONNECT is not granted");
    final BluetoothManager manager = ContextCompat.getSystemService(context, BluetoothManager.class);
    final BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
    if (adapter == null || !adapter.isEnabled())
      throw new IOException("Bluetooth is off");
    final BluetoothServerSocket server =
        adapter.listenUsingRfcommWithServiceRecord("CoMaps watch", WearLink.SERVICE_UUID);
    return new Listener() {
      @Override
      public Connection accept() throws IOException
      {
        final BluetoothSocket socket = server.accept();
        return () ->
        {
          try (BluetoothSocket s = socket)
          {
            talk(s, s.getInputStream(), s.getOutputStream());
          }
        };
      }

      @Override
      public void close() throws IOException
      {
        server.close();
      }
    };
  }

  @NonNull
  private Listener openDebugSocket() throws IOException
  {
    final ServerSocket server = new ServerSocket(WearLink.DEBUG_PORT, 2, InetAddress.getByName("127.0.0.1"));
    return new Listener() {
      @Override
      public Connection accept() throws IOException
      {
        final Socket socket = server.accept();
        return () ->
        {
          try (Socket s = socket)
          {
            talk(s, s.getInputStream(), s.getOutputStream());
          }
        };
      }

      @Override
      public void close() throws IOException
      {
        server.close();
      }
    };
  }

  private static void close(@Nullable Closeable closeable)
  {
    if (closeable == null)
      return;
    try
    {
      closeable.close();
    }
    catch (IOException e)
    {
      Logger.w(TAG, "Failed to close: " + e.getMessage());
    }
  }
}
