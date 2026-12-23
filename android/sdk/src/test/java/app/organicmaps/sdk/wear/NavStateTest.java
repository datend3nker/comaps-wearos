package app.organicmaps.sdk.wear;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Collections;
import org.junit.Test;

public class NavStateTest
{
  @Test
  public void survivesTheWire() throws IOException
  {
    final NavState sent = new NavState(true, 2, 5, 2, "120", 0, "3.4", 1, 540, "Färbergraben", 47.14, 9.52);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    sent.write(new DataOutputStream(bytes));
    final NavState got = NavState.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));

    assertEquals(sent.active, got.active);
    assertEquals(sent.turn, got.turn);
    assertEquals(sent.exitNum, got.exitNum);
    assertEquals(sent.turnDistance, got.turnDistance);
    assertEquals(sent.targetUnits, got.targetUnits);
    assertEquals(sent.secondsLeft, got.secondsLeft);
    assertEquals(sent.street, got.street);
    assertEquals(sent.router, got.router);
    assertEquals(sent.destinationLat, got.destinationLat, 0);
    assertEquals(sent.destinationLon, got.destinationLon, 0);
  }

  @Test
  public void rejectsForeignVersion() throws IOException
  {
    // A complete frame, so that only the version can be the reason.
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    NavState.IDLE.write(new DataOutputStream(bytes));
    final byte[] frame = bytes.toByteArray();
    frame[0] = 99;
    assertThrows(IOException.class, () -> NavState.read(new DataInputStream(new ByteArrayInputStream(frame))));
  }

  @Test
  public void placesAndRouteRequestSurviveTheWire() throws IOException
  {
    final Place cafe = new Place("Café", 47.14, 9.52);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    Place.writeList(new DataOutputStream(bytes), Collections.singletonList(cafe));
    new RouteRequest(1, cafe).write(new DataOutputStream(bytes));
    final DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));

    assertEquals(Collections.singletonList(cafe), Place.readList(in));
    final RouteRequest request = RouteRequest.read(in);
    assertEquals(1, request.router);
    assertEquals(cafe, request.destination);
  }

  @Test
  public void rejectsImpossiblePosition() throws IOException
  {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    new RouteRequest(0, new Place("x", Double.NaN, 9.52)).write(new DataOutputStream(bytes));
    assertThrows(IOException.class,
                 () -> RouteRequest.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
  }
}
