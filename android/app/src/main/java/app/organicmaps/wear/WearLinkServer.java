package app.organicmaps.wear;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import app.organicmaps.BuildConfig;
import app.organicmaps.R;
import app.organicmaps.sdk.util.log.Logger;
import app.organicmaps.sdk.wear.NavState;
import app.organicmaps.sdk.wear.WearLink;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Sends the navigation state to watches while navigation runs. Only bonded devices can connect (secure RFCOMM),
 * and only when the user has switched it on. Lives as long as {@code NavigationService}.
 */
public final class WearLinkServer
{
  private static final String TAG = WearLinkServer.class.getSimpleName();
  private static final long REOPEN_DELAY_MS = 5000;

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
  @Nullable
  private Listener mBluetooth;
  @Nullable
  private Listener mDebug;

  /** @return a running server, or null when the user has not enabled the watch link. */
  @Nullable
  public static WearLinkServer startIfEnabled(@NonNull Context context)
  {
    final Context app = context.getApplicationContext();
    if (!PreferenceManager.getDefaultSharedPreferences(app).getBoolean(app.getString(R.string.pref_wear_link), false))
      return null;
    final WearLinkServer server = new WearLinkServer();
    server.listen("wearlink-bt", () -> server.openBluetooth(app), false);
    if (BuildConfig.DEBUG && WearLink.isEmulator())
      server.listen("wearlink-tcp", server::openDebugSocket, true);
    return server;
  }

  public synchronized void update(@NonNull NavState state)
  {
    mState = state;
    ++mRevision;
    notifyAll();
  }

  /** Tells connected watches that navigation is over and closes everything. */
  public synchronized void stop()
  {
    mClosed = true;
    update(NavState.IDLE);
    close(mBluetooth);
    close(mDebug);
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

  /** Writes the latest state on each change, and at least once per heartbeat, until the server stops. */
  private void stream(@NonNull DataOutputStream out) throws IOException
  {
    long sent = -1;
    boolean last = false;
    while (!last)
    {
      final NavState state;
      synchronized (this)
      {
        try
        {
          if (sent == mRevision && !mClosed)
            wait(WearLink.HEARTBEAT_MS);
        }
        catch (InterruptedException e)
        {
          return;
        }
        state = mState;
        sent = mRevision;
        last = mClosed;
      }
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
            stream(new DataOutputStream(new BufferedOutputStream(s.getOutputStream())));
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
            stream(new DataOutputStream(new BufferedOutputStream(s.getOutputStream())));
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
