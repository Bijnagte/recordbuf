package bijnagte.recordbuf.fixture.grpcstubs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.grpc.Note;
import bijnagte.recordbuf.runtime.Empty;
import com.google.protobuf.ByteString;
import com.google.protobuf.Int64Value;
import com.google.protobuf.StringValue;
import com.google.protobuf.Timestamp;
import com.google.protobuf.UnknownFieldSet;
import io.grpc.CallOptions;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.StreamObserver;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * U6 of the gRPC stubs plan (AE2, AE5): recordbuf's generated stubs and protoc-gen-grpc-java's
 * stubs over protobuf-java messages call each other, in both directions and for every rpc type, and
 * get the same answers. The well-known-type rpcs interoperate too, and a newer client's unknown
 * fields survive a recordbuf server.
 */
class GrpcInteropTest {

  private static Note ref(String text, int seq) {
    return Note.newBuilder().setText(text).setSeq(seq).build();
  }

  private static bijnagte.recordbuf.fixture.grpc.rec.Note rec(String text, int seq) {
    return bijnagte.recordbuf.fixture.grpc.rec.Note.builder().text(text).seq(seq).build();
  }

  @Test
  void aProtobufJavaClientCallsTheRecordbufServer() throws Exception {
    try (InProcess grpc = InProcess.serve(new RecordEcho(), List.of(), List.of())) {
      var blocking = bijnagte.recordbuf.fixture.grpc.EchoGrpc.newBlockingStub(grpc.channel);
      assertEquals(ref("echo hi", 2), blocking.say(ref("hi", 1)));
      List<Note> listened = new ArrayList<>();
      blocking.listen(ref("x", 0)).forEachRemaining(listened::add);
      assertEquals(List.of(ref("x1", 1), ref("x2", 2), ref("x3", 3)), listened);

      var async = bijnagte.recordbuf.fixture.grpc.EchoGrpc.newStub(grpc.channel);
      Collector<Note> collected = new Collector<>();
      StreamObserver<Note> upload = async.collect(collected);
      upload.onNext(ref("a", 1));
      upload.onNext(ref("b", 2));
      upload.onCompleted();
      assertEquals(List.of(ref("a,b", 2)), collected.await());

      Collector<Note> talked = new Collector<>();
      StreamObserver<Note> talk = async.talk(talked);
      talk.onNext(ref("c", 1));
      talk.onCompleted();
      assertEquals(List.of(ref("C", 1)), talked.await());

      assertEquals(
          Timestamp.newBuilder()
              .setSeconds(RecordEcho.PING.getEpochSecond())
              .setNanos(RecordEcho.PING.getNano())
              .build(),
          blocking.ping(com.google.protobuf.Empty.getDefaultInstance()));
      assertEquals(Int64Value.of(5), blocking.count(StringValue.of("hello")));
    }
  }

  @Test
  void aRecordbufClientCallsAProtobufJavaServer() throws Exception {
    try (InProcess grpc = InProcess.serve(new ReferenceEcho(), List.of(), List.of())) {
      var blocking = bijnagte.recordbuf.fixture.grpc.rec.EchoGrpc.newBlockingStub(grpc.channel);
      assertEquals(rec("echo hi", 2), blocking.say(rec("hi", 1)));
      List<bijnagte.recordbuf.fixture.grpc.rec.Note> listened = new ArrayList<>();
      blocking.listen(rec("x", 0)).forEachRemaining(listened::add);
      assertEquals(List.of(rec("x1", 1), rec("x2", 2), rec("x3", 3)), listened);

      var async = bijnagte.recordbuf.fixture.grpc.rec.EchoGrpc.newStub(grpc.channel);
      Collector<bijnagte.recordbuf.fixture.grpc.rec.Note> collected = new Collector<>();
      StreamObserver<bijnagte.recordbuf.fixture.grpc.rec.Note> upload = async.collect(collected);
      upload.onNext(rec("a", 1));
      upload.onNext(rec("b", 2));
      upload.onCompleted();
      assertEquals(List.of(rec("a,b", 2)), collected.await());

      Collector<bijnagte.recordbuf.fixture.grpc.rec.Note> talked = new Collector<>();
      StreamObserver<bijnagte.recordbuf.fixture.grpc.rec.Note> talk = async.talk(talked);
      talk.onNext(rec("c", 1));
      talk.onCompleted();
      assertEquals(List.of(rec("C", 1)), talked.await());

      assertEquals(RecordEcho.PING, blocking.ping(Empty.INSTANCE));
      assertEquals(5L, blocking.count("hello"));
    }
  }

  @Test
  void aNewerClientsUnknownFieldsSurviveTheRecordbufServer() throws Exception {
    Note withExtra =
        ref("hi", 1).toBuilder()
            .setUnknownFields(
                UnknownFieldSet.newBuilder()
                    .addField(
                        99,
                        UnknownFieldSet.Field.newBuilder()
                            .addLengthDelimited(ByteString.copyFromUtf8("future"))
                            .build())
                    .build())
            .build();
    try (InProcess grpc = InProcess.serve(new RecordEcho(), List.of(), List.of())) {
      Note answer =
          bijnagte.recordbuf.fixture.grpc.EchoGrpc.newBlockingStub(grpc.channel).say(withExtra);
      assertEquals("echo hi", answer.getText());
      assertEquals(withExtra.getUnknownFields(), answer.getUnknownFields());
    }
  }

  @Test
  void bytesThatAreNotANoteFailTheCall() throws Exception {
    MethodDescriptor<byte[], byte[]> raw =
        bijnagte.recordbuf.fixture.grpc.rec.EchoGrpc.getSayMethod().toBuilder(
                new RawBytes(), new RawBytes())
            .build();
    try (InProcess grpc = InProcess.serve(new RecordEcho(), List.of(), List.of())) {
      StatusRuntimeException e =
          assertThrows(
              StatusRuntimeException.class,
              () ->
                  ClientCalls.blockingUnaryCall(
                      grpc.channel, raw, CallOptions.DEFAULT, new byte[] {(byte) 0xff, 0x7f}));
      // grpc-java decides the status of a request it cannot parse; the call fails either way.
      assertNotEquals(Status.Code.OK, e.getStatus().getCode());
      assertEquals(Status.Code.UNKNOWN, e.getStatus().getCode());
    }
  }

  /** A pass-through marshaller for sending raw bytes. */
  private static final class RawBytes implements MethodDescriptor.Marshaller<byte[]> {
    @Override
    public InputStream stream(byte[] value) {
      return new ByteArrayInputStream(value);
    }

    @Override
    public byte[] parse(InputStream stream) {
      try {
        return stream.readAllBytes();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
