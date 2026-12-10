package bijnagte.recordbuf.fixture.grpcstubs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.grpc.rec.EchoGrpc;
import bijnagte.recordbuf.fixture.grpc.rec.Note;
import bijnagte.recordbuf.runtime.Empty;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.PrototypeMarshaller;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * U6 of the gRPC stubs plan: the generated recordbuf stubs talk to the generated recordbuf server
 * for every rpc type, through a client and a server interceptor that see every call and the typed
 * request records (AE1), with call options and deadlines carried through.
 */
class GrpcStubsTest {

  private static Note note(String text, int seq) {
    return Note.builder().text(text).seq(seq).build();
  }

  @Test
  void everyRpcKindCompletesThroughBothInterceptors() throws Exception {
    Spies spies = new Spies();
    try (InProcess grpc =
        InProcess.serve(new RecordEcho(), List.of(spies.server), List.of(spies.client))) {
      EchoGrpc.EchoBlockingStub blocking = EchoGrpc.newBlockingStub(grpc.channel);
      assertEquals(note("echo hi", 2), blocking.say(note("hi", 1)));

      List<Note> listened = new ArrayList<>();
      blocking.listen(note("x", 0)).forEachRemaining(listened::add);
      assertEquals(List.of(note("x1", 1), note("x2", 2), note("x3", 3)), listened);

      EchoGrpc.EchoStub async = EchoGrpc.newStub(grpc.channel);
      Collector<Note> collected = new Collector<>();
      StreamObserver<Note> upload = async.collect(collected);
      upload.onNext(note("a", 1));
      upload.onNext(note("b", 2));
      upload.onCompleted();
      assertEquals(List.of(note("a,b", 2)), collected.await());

      Collector<Note> talked = new Collector<>();
      StreamObserver<Note> talk = async.talk(talked);
      talk.onNext(note("c", 1));
      talk.onNext(note("d", 2));
      talk.onCompleted();
      assertEquals(List.of(note("C", 1), note("D", 2)), talked.await());

      Collector<Note> said = new Collector<>();
      async.say(note("async", 5), said);
      assertEquals(List.of(note("echo async", 6)), said.await());

      Collector<Note> streamed = new Collector<>();
      async.listen(note("y", 0), streamed);
      assertEquals(3, streamed.await().size());
    }
    for (String rpc : List.of("Say", "Listen", "Collect", "Talk")) {
      assertTrue(spies.seen.contains("client " + rpc), spies.seen.toString());
      assertTrue(
          spies.seen.contains("server " + rpc + " " + Note.class.getName()), spies.seen.toString());
    }
  }

  @Test
  void everyMarshallerReportsTheRecordClassItCarries() {
    for (MethodDescriptor<Note, Note> method :
        List.of(
            EchoGrpc.getSayMethod(),
            EchoGrpc.getListenMethod(),
            EchoGrpc.getCollectMethod(),
            EchoGrpc.getTalkMethod())) {
      assertEquals(Note.class, messageClass(method.getRequestMarshaller()));
      assertEquals(Note.class, messageClass(method.getResponseMarshaller()));
    }
    assertEquals(Empty.class, messageClass(EchoGrpc.getPingMethod().getRequestMarshaller()));
    assertEquals(Instant.class, messageClass(EchoGrpc.getPingMethod().getResponseMarshaller()));
    assertEquals(String.class, messageClass(EchoGrpc.getCountMethod().getRequestMarshaller()));
    assertEquals(Long.class, messageClass(EchoGrpc.getCountMethod().getResponseMarshaller()));
  }

  private static Class<?> messageClass(MethodDescriptor.Marshaller<?> marshaller) {
    return assertInstanceOf(PrototypeMarshaller.class, marshaller).getMessageClass();
  }

  @Test
  void wellKnownTypeRpcsUseTheNativeTypes() throws Exception {
    try (InProcess grpc = InProcess.serve(new RecordEcho(), List.of(), List.of())) {
      EchoGrpc.EchoBlockingStub blocking = EchoGrpc.newBlockingStub(grpc.channel);
      assertEquals(RecordEcho.PING, blocking.ping(Empty.INSTANCE));
      assertEquals(5L, blocking.count("hello"));
      assertEquals(0L, blocking.count(""));
    }
  }

  @Test
  void anRpcTheServerDoesNotOverrideIsUnimplemented() throws Exception {
    EchoGrpc.EchoImplBase sayOnly =
        new EchoGrpc.EchoImplBase() {
          @Override
          public void say(Note request, StreamObserver<Note> responseObserver) {
            responseObserver.onNext(request);
            responseObserver.onCompleted();
          }
        };
    try (InProcess grpc = InProcess.serve(sayOnly, List.of(), List.of())) {
      EchoGrpc.EchoBlockingStub blocking = EchoGrpc.newBlockingStub(grpc.channel);
      assertEquals(note("same", 1), blocking.say(note("same", 1)));
      StatusRuntimeException e =
          assertThrows(StatusRuntimeException.class, () -> blocking.ping(Empty.INSTANCE));
      assertEquals(Status.Code.UNIMPLEMENTED, e.getStatus().getCode());

      Collector<Note> talked = new Collector<>();
      EchoGrpc.newStub(grpc.channel).talk(talked).onCompleted();
      Exception streaming = assertThrows(Exception.class, talked::await);
      assertEquals(Status.Code.UNIMPLEMENTED, Status.fromThrowable(streaming.getCause()).getCode());
    }
  }

  @Test
  void callOptionsAndDeadlinesReachTheInterceptorsAndTheServer() throws Exception {
    Spies spies = new Spies();
    try (InProcess grpc =
        InProcess.serve(new RecordEcho(), List.of(spies.server), List.of(spies.client))) {
      EchoGrpc.newBlockingStub(grpc.channel)
          .withOption(Spies.TAG, "blue")
          .withDeadlineAfter(30, TimeUnit.SECONDS)
          .say(note("hi", 1));
    }
    assertTrue(spies.seen.contains("tag blue"), spies.seen.toString());
    assertTrue(spies.seen.contains("client deadline"), spies.seen.toString());
    assertTrue(spies.seen.contains("server deadline Say"), spies.seen.toString());
  }

  @Test
  void theDescriptorsNameTheProtoService() {
    assertEquals("bijnagte.recordbuf.fixture.grpc.Echo", EchoGrpc.SERVICE_NAME);
    assertEquals(
        "bijnagte.recordbuf.fixture.grpc.Echo/Talk", EchoGrpc.getTalkMethod().getFullMethodName());
    assertEquals(6, EchoGrpc.getServiceDescriptor().getMethods().size());
  }
}
