package app.organicmaps.sdk.wear;

import androidx.annotation.NonNull;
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
  static final byte VERSION = 1;

  public static final NavState IDLE = new NavState(false, false, 0, 0, "", 0, "", 0, 0, "");

  public final boolean active;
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

  public NavState(boolean active, boolean pedestrian, int turn, int exitNum, @NonNull String turnDistance,
                  int turnUnits, @NonNull String targetDistance, int targetUnits, int secondsLeft,
                  @NonNull String street)
  {
    this.active = active;
    this.pedestrian = pedestrian;
    this.turn = turn;
    this.exitNum = exitNum;
    this.turnDistance = turnDistance;
    this.turnUnits = turnUnits;
    this.targetDistance = targetDistance;
    this.targetUnits = targetUnits;
    this.secondsLeft = secondsLeft;
    this.street = street;
  }

  @NonNull
  public static NavState from(@NonNull RoutingInfo info, boolean pedestrian)
  {
    return new NavState(true, pedestrian,
                        pedestrian ? info.pedestrianTurnDirection.ordinal() : info.carDirection.ordinal(), info.exitNum,
                        info.distToTurn.mDistanceStr, info.distToTurn.mUnits.ordinal(), info.distToTarget.mDistanceStr,
                        info.distToTarget.mUnits.ordinal(), info.totalTimeInSeconds, info.getNextRoadName());
  }

  public void write(@NonNull DataOutput out) throws IOException
  {
    out.writeByte(VERSION);
    out.writeBoolean(active);
    out.writeBoolean(pedestrian);
    out.writeInt(turn);
    out.writeInt(exitNum);
    out.writeUTF(turnDistance);
    out.writeInt(turnUnits);
    out.writeUTF(targetDistance);
    out.writeInt(targetUnits);
    out.writeInt(secondsLeft);
    out.writeUTF(street);
  }

  /** Reads one state. Throws on a foreign version, so the caller drops the connection. */
  @NonNull
  public static NavState read(@NonNull DataInput in) throws IOException
  {
    final byte version = in.readByte();
    if (version != VERSION)
      throw new IOException("Unsupported wear link version " + version);
    return new NavState(in.readBoolean(), in.readBoolean(), in.readInt(), in.readInt(), in.readUTF(), in.readInt(),
                        in.readUTF(), in.readInt(), in.readInt(), in.readUTF());
  }
}
