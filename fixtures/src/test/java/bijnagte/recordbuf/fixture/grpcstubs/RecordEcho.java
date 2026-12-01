package bijnagte.recordbuf.fixture.grpcstubs;

import bijnagte.recordbuf.fixture.grpc.rec.EchoGrpc;
import bijnagte.recordbuf.fixture.grpc.rec.Note;
import bijnagte.recordbuf.runtime.Empty;
import io.grpc.stub.StreamObserver;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Echo service on recordbuf records, extending the generated server base class. {@link
 * ReferenceEcho} implements the same behavior on protobuf-java messages, so a test can swap either
 * server in behind either client and expect the same answers.
 */
final class RecordEcho extends EchoGrpc.EchoImplBase {

  /** The instant {@code Ping} answers with. */
  static final Instant PING = Instant.ofEpochSecond(42, 7);

  @Override
  public void say(Note request, StreamObserver<Note> responseObserver) {
    // toBuilder keeps the request's unknown fields, as protobuf-java's toBuilder does.
    responseObserver.onNext(
        request.toBuilder().text("echo " + request.text()).seq(request.seq() + 1).build());
    responseObserver.onCompleted();
  }

  @Override
  public void listen(Note request, StreamObserver<Note> responseObserver) {
    for (int i = 1; i <= 3; i++) {
      responseObserver.onNext(Note.builder().text(request.text() + i).seq(i).build());
    }
    responseObserver.onCompleted();
  }

  @Override
  public StreamObserver<Note> collect(StreamObserver<Note> responseObserver) {
    List<String> texts = new ArrayList<>();
    return new StreamObserver<>() {
      @Override
      public void onNext(Note value) {
        texts.add(value.text());
      }

      @Override
      public void onError(Throwable t) {}

      @Override
      public void onCompleted() {
        responseObserver.onNext(
            Note.builder().text(String.join(",", texts)).seq(texts.size()).build());
        responseObserver.onCompleted();
      }
    };
  }

  @Override
  public StreamObserver<Note> talk(StreamObserver<Note> responseObserver) {
    return new StreamObserver<>() {
      @Override
      public void onNext(Note value) {
        responseObserver.onNext(
            Note.builder().text(value.text().toUpperCase(Locale.ROOT)).seq(value.seq()).build());
      }

      @Override
      public void onError(Throwable t) {}

      @Override
      public void onCompleted() {
        responseObserver.onCompleted();
      }
    };
  }

  @Override
  public void ping(Empty request, StreamObserver<Instant> responseObserver) {
    responseObserver.onNext(PING);
    responseObserver.onCompleted();
  }

  @Override
  public void count(String request, StreamObserver<Long> responseObserver) {
    responseObserver.onNext((long) request.length());
    responseObserver.onCompleted();
  }
}
