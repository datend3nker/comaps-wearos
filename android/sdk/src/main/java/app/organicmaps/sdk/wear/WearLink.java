package app.organicmaps.sdk.wear;

import android.os.Build;
import java.util.UUID;

/**
 * Constants of the phone to watch link. The phone is the server and only ever sends {@link NavState}s;
 * it reads nothing from the watch.
 */
public final class WearLink
{
  /** RFCOMM service record of the phone. */
  public static final UUID SERVICE_UUID = UUID.fromString("5c0a7c2e-7d0b-4d8e-9a51-0b6f3a1e9c44");

  /** Emulators have no usable Bluetooth: debug builds use this loopback port instead, bridged with adb. */
  public static final int DEBUG_PORT = 47800;

  /** The phone repeats the current state this often, so a silent link means a dead one. */
  public static final long HEARTBEAT_MS = 3000;

  public static boolean isEmulator()
  {
    return "ranchu".equals(Build.HARDWARE);
  }

  private WearLink() {}
}
