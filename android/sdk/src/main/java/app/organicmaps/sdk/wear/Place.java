package app.organicmaps.sdk.wear;

import androidx.annotation.NonNull;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A named point, such as a bookmark, as it travels between phone and watch. */
public final class Place
{
  /** More than anybody scrolls through on a watch. */
  public static final int MAX_PLACES = 100;
  private static final int MAX_NAME_LENGTH = 100;

  @NonNull
  public final String name;
  public final double lat;
  public final double lon;

  public Place(@NonNull String name, double lat, double lon)
  {
    // writeUTF() fails on huge strings.
    this.name = name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    this.lat = lat;
    this.lon = lon;
  }

  void write(@NonNull DataOutput out) throws IOException
  {
    out.writeUTF(name);
    out.writeDouble(lat);
    out.writeDouble(lon);
  }

  @NonNull
  static Place read(@NonNull DataInput in) throws IOException
  {
    final String name = in.readUTF();
    final double lat = in.readDouble();
    final double lon = in.readDouble();
    // Also rejects NaN.
    if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180))
      throw new IOException("Not a position: " + lat + ", " + lon);
    return new Place(name, lat, lon);
  }

  public static void writeList(@NonNull DataOutput out, @NonNull List<Place> places) throws IOException
  {
    out.writeByte(NavState.VERSION);
    out.writeInt(Math.min(places.size(), MAX_PLACES));
    for (int i = 0; i < places.size() && i < MAX_PLACES; ++i)
      places.get(i).write(out);
  }

  @NonNull
  public static List<Place> readList(@NonNull DataInput in) throws IOException
  {
    final byte version = in.readByte();
    if (version != NavState.VERSION)
      throw new IOException("Unsupported wear link version " + version);
    final int count = in.readInt();
    if (count < 0 || count > MAX_PLACES)
      throw new IOException("Bad place count " + count);
    final List<Place> places = new ArrayList<>(count);
    for (int i = 0; i < count; ++i)
      places.add(read(in));
    return places;
  }

  @Override
  public boolean equals(Object other)
  {
    if (!(other instanceof Place))
      return false;
    final Place place = (Place) other;
    return name.equals(place.name) && Double.compare(lat, place.lat) == 0 && Double.compare(lon, place.lon) == 0;
  }

  @Override
  public int hashCode()
  {
    return Objects.hash(name, lat, lon);
  }
}
