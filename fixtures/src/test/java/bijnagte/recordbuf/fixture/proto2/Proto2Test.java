package bijnagte.recordbuf.fixture.proto2;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.proto2.rec.Color;
import bijnagte.recordbuf.fixture.proto2.rec.Legacy;
import bijnagte.recordbuf.fixture.proto2.rec.LegacyServiceGrpc;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Records of a proto2 file, against protobuf-java. */
class Proto2Test {

  @Test
  void theDefaultsOfProto2Apply() {
    Legacy legacy = Legacy.Interop.from(reference().build());

    assertNull(legacy.count());
    assertEquals(5, legacy.countOrDefault());
    assertNull(legacy.color());
    assertEquals(Color.BLUE, legacy.colorOrDefault());
    assertThrows(
        RecordViolationException.class,
        () ->
            Legacy.Interop.from(
                bijnagte.recordbuf.fixture.proto2.Legacy.newBuilder().buildPartial()));
  }

  @Test
  void repeatedNumbersAreUnpackedUnlessTheFieldSaysPacked() {
    var reference = reference().addUnpacked(1).addUnpacked(2).addPacked(3).build();

    byte[] bytes = Legacy.Interop.to(Legacy.Interop.from(reference)).toByteArray();

    assertArrayEquals(new byte[] {0x0a, 0, 0x20, 1, 0x20, 2, 0x2a, 1, 3}, bytes);
  }

  @Test
  void extensionDataIsPassedOn() throws Exception {
    byte[] message =
        reference().setExtension(LegacyExtensions.note, 7).build().toByteArray();

    Legacy legacy =
        Legacy.Interop.from(bijnagte.recordbuf.fixture.proto2.Legacy.parseFrom(message));

    assertEquals(1, legacy.unknownFields().fields().size());
    assertArrayEquals(message, Legacy.Interop.to(legacy).toByteArray());
  }

  /** protobuf-java keeps such bytes, but its getter would hand out others. */
  @Test
  void aStringThatIsNotUtf8IsRejectedAndNotChanged() throws Exception {
    byte[][] messages = {
      {0x0a, 1, (byte) 0xff}, // id
      {0x0a, 0, 0x4a, 1, (byte) 0xff}, // label, a oneof member
      {0x0a, 0, 0x33, 0x0a, 1, (byte) 0xff, 0x34} // text, in a group
    };
    for (byte[] message : messages) {
      var reference = bijnagte.recordbuf.fixture.proto2.Legacy.parseFrom(message);
      assertArrayEquals(message, reference.toByteArray());

      IllegalArgumentException e =
          assertThrows(IllegalArgumentException.class, () -> Legacy.Interop.from(reference));
      assertTrue(String.valueOf(e.getMessage()).contains("is not valid UTF-8"), e::toString);
    }
  }

  /** The enum is open in its own proto3 file, but closed for a field of a proto2 one. */
  @Test
  void anEnumOfAProto3FileIsClosedHere() throws Exception {
    byte[] message = {
      0x0a, 0, // id
      0x50, 1, 0x50, 99, // level: LEVEL_LOW, then 99
      0x58, 2, 0x58, 98, // levels: LEVEL_HIGH, 98
      0x62, 5, 0x0a, 1, 'k', 0x10, 97 // by_name: k -> 97
    };
    var reference = bijnagte.recordbuf.fixture.proto2.Legacy.parseFrom(message);

    Legacy legacy = Legacy.Interop.from(reference);

    assertEquals(Level.LEVEL_LOW, legacy.level());
    assertEquals("level = 99", String.valueOf(legacy.levelUnrecognized()));
    assertEquals(List.of(Level.LEVEL_HIGH), legacy.levels());
    assertEquals(Map.of("k", Level.LEVEL_UNSET), legacy.byName());
    assertEquals(reference, Legacy.Interop.to(legacy));
  }

  @Test
  void aServiceOfAProto2FileHasStubs() throws Exception {
    LegacyServiceGrpc.LegacyServiceImplBase service =
        new LegacyServiceGrpc.LegacyServiceImplBase() {
          @Override
          public void echo(Legacy request, StreamObserver<Legacy> response) {
            response.onNext(request);
            response.onCompleted();
          }
        };
    String name = InProcessServerBuilder.generateName();
    Server server =
        InProcessServerBuilder.forName(name).directExecutor().addService(service).build().start();
    ManagedChannel channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    try {
      Legacy legacy =
          Legacy.builder()
              .id("i")
              .resultdata(Legacy.ResultData.builder().text("t").build())
              .build();
      assertEquals(legacy, LegacyServiceGrpc.newBlockingStub(channel).echo(legacy));
    } finally {
      channel.shutdownNow();
      server.shutdownNow();
    }
  }

  private static bijnagte.recordbuf.fixture.proto2.Legacy.Builder reference() {
    return bijnagte.recordbuf.fixture.proto2.Legacy.newBuilder().setId("");
  }
}
