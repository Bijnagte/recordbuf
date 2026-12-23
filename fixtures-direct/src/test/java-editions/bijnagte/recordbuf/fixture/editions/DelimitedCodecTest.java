package bijnagte.recordbuf.fixture.editions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.delimited.rec.Groups;
import bijnagte.recordbuf.fixture.delimited.rec.Node;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** Fields in the group encoding on the wire, with protobuf-java as the reference. */
class DelimitedCodecTest {

  /** Acceptance example 5 of the editions plan. */
  @Test
  void whatProtobufJavaWritesReadsBackTheSame() throws IOException {
    var node = bijnagte.recordbuf.fixture.delimited.Node.newBuilder().setName("n").addNumbers(300);
    var message =
        bijnagte.recordbuf.fixture.delimited.Groups.newBuilder()
            .setOne(node)
            .addMany(node)
            .addMany(node.clone().setLeft(node).setRight(node))
            .setPrefixed(node.clone().setLeft(node))
            .setPicked(node)
            .setFar(node)
            .build();

    Groups record = Groups.fromBytes(message.toByteArray());

    assertArrayEquals(message.toByteArray(), record.toByteArray());
  }

  @Test
  void aSecondOccurrenceMerges() throws IOException {
    // one: {name: "a", numbers: 1}, one: {numbers: 2}
    byte[] message = {0x0b, 0x0a, 1, 'a', 0x20, 1, 0x0c, 0x0b, 0x20, 2, 0x0c};

    Node one = Objects.requireNonNull(roundTrip(message).one());

    assertEquals("a", one.name());
    assertEquals(List.of(1, 2), one.numbers());
  }

  @Test
  void anUnknownFieldInAGroupStaysThere() throws IOException {
    byte[] message = {0x0b, 0x78, 5, 0x0c}; // one: {15: 5}

    Groups record = roundTrip(message);

    assertEquals(1, Objects.requireNonNull(record.one()).unknownFields().fields().size());
    assertTrue(record.unknownFields().isEmpty());
  }

  @Test
  void theOtherEncodingOfAFieldIsAnUnknownField() throws IOException {
    byte[][] messages = {{0x0a, 0}, {0x1b, 0x1c}}; // one with a length, prefixed as a group
    for (byte[] message : messages) {
      Groups record = roundTrip(message);
      assertNull(record.one());
      assertNull(record.prefixed());
      assertEquals(1, record.unknownFields().fields().size());
    }
  }

  @Test
  void aMemberReplacesAGroupMember() throws IOException {
    byte[] message = {0x3b, 0x0a, 1, 'a', 0x3c, 0x3b, 0x3c, 0x4a, 1, 't'}; // picked twice, text

    assertEquals(new Groups.Choice.TextValue("t"), roundTrip(message).choice());
  }

  @Test
  void aMalformedGroupIsAnIOException() {
    byte[][] malformed = {
      {0x0b}, // never closed
      {0x0b, 0x14}, // another field's end tag
      {0x0c}, // an end tag alone
      {0x0b, 0x0a, 9, 0x0c}, // a string that is cut off
      {0x53, 0x08, 0x54}, // at: {seconds: cut off}
    };
    for (byte[] message : malformed) {
      assertThrows(IOException.class, () -> Groups.fromBytes(message), Arrays.toString(message));
      assertThrows(
          IOException.class,
          () -> bijnagte.recordbuf.fixture.delimited.Groups.parseFrom(message),
          Arrays.toString(message));
    }
  }

  @Test
  void nestingStopsAtTheDepthLimit() throws IOException {
    assertNotNull(Node.fromBytes(nested(90, new byte[0])).left());
    assertThrows(IOException.class, () -> Node.fromBytes(nested(200, new byte[0])));
    assertThrows(IOException.class, () -> Node.fromBytes(nested(1_000_000, new byte[0])));
  }

  /** Each level holds all bytes below it, so what the levels hold together is limited too. */
  @Test
  void nestingALargeMessageStopsAtTheByteLimit() {
    byte[] name = new byte[4 << 20];
    Arrays.fill(name, (byte) 'x');
    ByteArrayOutputStream large = new ByteArrayOutputStream();
    large.writeBytes(new byte[] {0x0a, (byte) 0x80, (byte) 0x80, (byte) 0x80, 2});
    large.writeBytes(name);

    IOException e =
        assertThrows(IOException.class, () -> Node.fromBytes(nested(50, large.toByteArray())));

    assertTrue(String.valueOf(e.getMessage()).contains("nested decode bytes"), e::toString);
  }

  /** {@code depth} times {@code left} in each other, around {@code content}. */
  private static byte[] nested(int depth, byte[] content) {
    byte[] message = new byte[2 * depth + content.length];
    Arrays.fill(message, 0, depth, (byte) 0x13);
    System.arraycopy(content, 0, message, depth, content.length);
    Arrays.fill(message, depth + content.length, message.length, (byte) 0x14);
    return message;
  }

  private static Groups roundTrip(byte[] message) throws IOException {
    Groups record = Groups.fromBytes(message);
    assertEquals(
        bijnagte.recordbuf.fixture.delimited.Groups.parseFrom(message),
        bijnagte.recordbuf.fixture.delimited.Groups.parseFrom(record.toByteArray()));
    return record;
  }
}
