package app.organicmaps.sdk.wear;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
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
  public void rejectsForeignVersion()
  {
    final DataInputStream in = new DataInputStream(new ByteArrayInputStream(new byte[] {99, 0, 0}));
    assertThrows(IOException.class, () -> NavState.read(in));
  }
}
