package bijnagte.recordbuf.grpc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import bijnagte.recordbuf.runtime.wkt.Wkt;
import com.google.protobuf.ByteString;
import com.google.protobuf.BytesValue;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.Int64Value;
import com.google.protobuf.StringValue;
import com.google.protobuf.Timestamp;
import io.grpc.MethodDescriptor.Marshaller;
import io.grpc.MethodDescriptor.PrototypeMarshaller;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** U2 of the gRPC stubs plan: the record and well-known-type marshallers. */
class MarshallersTest {

  /** A hand-written stand-in for a generated record: one string field, tag 1. */
  record Note(String text) implements ProtobufMessage {
    @Override
    public byte[] toByteArray() throws IOException {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      CodedOutputStream out = CodedOutputStream.newInstance(bytes);
      if (!text.isEmpty()) {
        out.writeString(1, text);
      }
      out.flush();
      return bytes.toByteArray();
    }

    static Note fromBytes(byte[] bytes) throws IOException {
      CodedInputStream in = CodedInputStream.newInstance(bytes);
      String text = "";
      int tag;
      while ((tag = in.readTag()) != 0) {
        if (tag == 10) {
          text = in.readStringRequireUtf8();
        } else {
          in.skipField(tag);
        }
      }
      return new Note(text);
    }
  }

  private static byte[] bytes(InputStream in) throws IOException {
    return in.readAllBytes();
  }

  private static <T> T roundTrip(Marshaller<T> marshaller, T value) {
    return marshaller.parse(marshaller.stream(value));
  }

  @Test
  void aRecordRoundTrips() {
    Marshaller<Note> marshaller = RecordbufGrpc.marshaller(Note::fromBytes);
    assertEquals(new Note("hello"), roundTrip(marshaller, new Note("hello")));
  }

  @Test
  void theClassOverloadReportsTheRecordClassAndRoundTrips() {
    Marshaller<Note> marshaller = RecordbufGrpc.marshaller(Note.class, Note::fromBytes);
    assertEquals(new Note("hello"), roundTrip(marshaller, new Note("hello")));
    assertNoPrototype(marshaller, Note.class);
  }

  @Test
  void aNativeMarshallerRoundTripsThroughTheAdapterAndProtobufJava() throws IOException {
    // The native shape: encode via the adapter to a protobuf-java message, decode by parsing
    // with its Parser and converting back through the adapter. Here StringValue stands in for
    // the protobuf-java reference type of a one-field record.
    Marshaller<Note> marshaller =
        RecordbufGrpc.marshaller(
            Note.class,
            bytes -> StringValue.parseFrom(bytes),
            note -> StringValue.of(note.text()),
            value -> new Note(value.getValue()));
    assertEquals(new Note("hello"), roundTrip(marshaller, new Note("hello")));
    assertArrayEquals(
        StringValue.of("hello").toByteArray(), bytes(marshaller.stream(new Note("hello"))));
    assertNoPrototype(marshaller, Note.class);
  }

  @Test
  void aNativeMarshallerRejectsGarbageAsInvalidArgument() {
    Marshaller<Note> marshaller =
        RecordbufGrpc.marshaller(
            Note.class,
            bytes -> StringValue.parseFrom(bytes),
            note -> StringValue.of(note.text()),
            value -> new Note(value.getValue()));
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () -> marshaller.parse(new ByteArrayInputStream(new byte[] {(byte) 0xff, 0x7f})));
    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
  }

  @Test
  void garbageIsInvalidArgument() {
    Marshaller<Note> marshaller = RecordbufGrpc.marshaller(Note::fromBytes);
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () -> marshaller.parse(new ByteArrayInputStream(new byte[] {(byte) 0xff, 0x7f})));
    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
    assertTrue(String.valueOf(e.getStatus().getDescription()).startsWith("Not a valid message"));
  }

  @Test
  void aDecoderRuntimeFailureIsInvalidArgument() {
    Marshaller<Note> marshaller =
        RecordbufGrpc.marshaller(bytes -> {
          throw new IllegalArgumentException("bad id");
        });
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () -> marshaller.parse(new ByteArrayInputStream(new byte[0])));
    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
    assertEquals("Not a valid message: bad id", e.getStatus().getDescription());
  }

  @Test
  void timestampMatchesProtobufJava() throws IOException {
    Instant instant = Instant.ofEpochSecond(1_700_000_000L, 123_000_000);
    byte[] expected =
        Timestamp.newBuilder()
            .setSeconds(1_700_000_000L)
            .setNanos(123_000_000)
            .build()
            .toByteArray();
    assertArrayEquals(expected, bytes(RecordbufGrpc.timestamp().stream(instant)));
    assertEquals(instant, RecordbufGrpc.timestamp().parse(new ByteArrayInputStream(expected)));
  }

  @Test
  void durationEmptyAndFieldMaskRoundTrip() {
    assertEquals(
        Duration.ofMillis(-1500), roundTrip(RecordbufGrpc.duration(), Duration.ofMillis(-1500)));
    assertEquals(Empty.INSTANCE, roundTrip(RecordbufGrpc.empty(), Empty.INSTANCE));
    FieldMask mask = FieldMask.of(List.of("a.b", "c"));
    assertEquals(mask, roundTrip(RecordbufGrpc.fieldMask(), mask));
  }

  @Test
  void wrappersMatchProtobufJava() throws IOException {
    Marshaller<Long> int64 = RecordbufGrpc.wrapper(Wkt.Wrap.INT64, Long.class);
    assertArrayEquals(Int64Value.of(42L).toByteArray(), bytes(int64.stream(42L)));
    assertEquals(42L, int64.parse(new ByteArrayInputStream(Int64Value.of(42L).toByteArray())));

    Marshaller<String> string = RecordbufGrpc.wrapper(Wkt.Wrap.STRING, String.class);
    assertArrayEquals(StringValue.of("hi").toByteArray(), bytes(string.stream("hi")));

    Marshaller<Bytes> raw = RecordbufGrpc.wrapper(Wkt.Wrap.BYTES, Bytes.class);
    byte[] expected = BytesValue.of(ByteString.copyFrom(new byte[] {1, 2})).toByteArray();
    assertArrayEquals(expected, bytes(raw.stream(Bytes.of(new byte[] {1, 2}))));
  }

  @Test
  void everyMarshallerIsAPrototypeMarshallerWithNoPrototype() {
    assertNoPrototype(RecordbufGrpc.marshaller(Note::fromBytes), ProtobufMessage.class);
    assertNoPrototype(RecordbufGrpc.empty(), Empty.class);
    assertNoPrototype(RecordbufGrpc.timestamp(), Instant.class);
    assertNoPrototype(RecordbufGrpc.duration(), Duration.class);
    assertNoPrototype(RecordbufGrpc.fieldMask(), FieldMask.class);
    assertNoPrototype(RecordbufGrpc.wrapper(Wkt.Wrap.INT64, Long.class), Long.class);
  }

  private static void assertNoPrototype(Marshaller<?> marshaller, Class<?> messageClass) {
    PrototypeMarshaller<?> prototyped = assertInstanceOf(PrototypeMarshaller.class, marshaller);
    assertEquals(messageClass, prototyped.getMessageClass());
    assertNull(prototyped.getMessagePrototype());
  }
}
