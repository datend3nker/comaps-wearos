package app.organicmaps.sdk.wear;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.routing.RoutingInfo;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * What a watch needs to show one navigation step, and the wire format to send it there.
 * <p>
 * Turns are enum ordinals of {@code CarDirection} or {@code PedestrianTurnDirection} (see {@link #pedestrian}),
 * units are ordinals of {@code Distance.Units}. Both ends ship the same SDK; {@link #VERSION} guards against
 * a phone and a watch built from different ones.
 */
public final class NavState
{
  static final byte VERSION = 4;

  public static final NavState IDLE = new NavState(false, 0, 0, 0, "", 0, "", 0, 0, "", 0, 0);

  public final boolean active;
  /** {@link Router} ordinal. */
  public final int router;
  public final boolean pedestrian;
  public final int turn;
  public final int exitNum;
  @NonNull
  public final String turnDistance;
  public final int turnUnits;
  @NonNull
  public final String targetDistance;
  public final int targetUnits;
  public final int secondsLeft;
  @NonNull
  public final String street;
  /** Where the route ends, so the watch can take it over. */
  public final double destinationLat;
  public final double destinationLon;

  public NavState(boolean active, int router, int turn, int exitNum, @NonNull String turnDistance,
                  int turnUnits, @NonNull String targetDistance, int targetUnits, int secondsLeft,
                  @NonNull String street, double destinationLat, double destinationLon)
  {
    this.active = active;
    this.router = router;
    this.pedestrian = router == Router.Pedestrian.ordinal();
    this.turn = turn;
    this.exitNum = exitNum;
    this.turnDistance = turnDistance;
    this.turnUnits = turnUnits;
    this.targetDistance = targetDistance;
    this.targetUnits = targetUnits;
    this.secondsLeft = secondsLeft;
    this.street = street;
    this.destinationLat = destinationLat;
    this.destinationLon = destinationLon;
  }

  @NonNull
  public static NavState from(@NonNull RoutingInfo info, @NonNull Router router, @Nullable MapObject destination)
  {
    final boolean pedestrian = router == Router.Pedestrian;
    return new NavState(true, router.ordinal(),
                        pedestrian ? info.pedestrianTurnDirection.ordinal() : info.carDirection.ordinal(), info.exitNum,
                        info.distToTurn.mDistanceStr, info.distToTurn.mUnits.ordinal(), info.distToTarget.mDistanceStr,
                        info.distToTarget.mUnits.ordinal(), info.totalTimeInSeconds, info.getNextRoadName(),
                        destination == null ? Double.NaN : destination.getLat(),
                        destination == null ? Double.NaN : destination.getLon());
  }

  public void write(@NonNull DataOutput out) throws IOException
  {
    out.writeByte(VERSION);
    out.writeBoolean(active);
    out.writeInt(router);
    out.writeInt(turn);
    out.writeInt(exitNum);
    out.writeUTF(turnDistance);
    out.writeInt(turnUnits);
    out.writeUTF(targetDistance);
    out.writeInt(targetUnits);
    out.writeInt(secondsLeft);
    out.writeUTF(street);
    out.writeDouble(destinationLat);
    out.writeDouble(destinationLon);
  }

  /** Reads one state. Throws on a foreign version, so the caller drops the connection. */
  @NonNull
  public static NavState read(@NonNull DataInput in) throws IOException
  {
    final byte version = in.readByte();
    if (version != VERSION)
      throw new IOException("Unsupported wear link version " + version);
    return new NavState(in.readBoolean(), in.readInt(), in.readInt(), in.readInt(), in.readUTF(), in.readInt(),
                        in.readUTF(), in.readInt(), in.readInt(), in.readUTF(),
                        in.readDouble(), in.readDouble());
  }
}
