package app.organicmaps.sdk.wear;

import androidx.annotation.NonNull;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** The watch asks the phone to take over its route. */
public final class RouteRequest
{
  /** {@link app.organicmaps.sdk.Router} ordinal. */
  public final int router;
  @NonNull
  public final Place destination;

  public RouteRequest(int router, @NonNull Place destination)
  {
    this.router = router;
    this.destination = destination;
  }

  public void write(@NonNull DataOutput out) throws IOException
  {
    out.writeByte(NavState.VERSION);
    out.writeByte(router);
    destination.write(out);
  }

  @NonNull
  public static RouteRequest read(@NonNull DataInput in) throws IOException
  {
    final byte version = in.readByte();
    if (version != NavState.VERSION)
      throw new IOException("Unsupported wear link version " + version);
    return new RouteRequest(in.readByte(), Place.read(in));
  }
}
