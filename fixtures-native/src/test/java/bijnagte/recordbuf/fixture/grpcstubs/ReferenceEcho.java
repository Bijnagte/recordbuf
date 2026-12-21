package bijnagte.recordbuf.fixture.grpcstubs;

import bijnagte.recordbuf.fixture.grpc.EchoGrpc;
import bijnagte.recordbuf.fixture.grpc.Note;
import com.google.protobuf.Empty;
import com.google.protobuf.Int64Value;
import com.google.protobuf.StringValue;
import com.google.protobuf.Timestamp;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Echo service on protobuf-java messages, extending protoc-gen-grpc-java's base class: the
 * reference implementation of {@link RecordEcho}'s behavior.
 */
final class ReferenceEcho extends EchoGrpc.EchoImplBase {

  @Override
  public void say(Note request, StreamObserver<Note> responseObserver) {
    responseObserver.onNext(
        request.toBuilder()
            .setText("echo " + request.getText())
            .setSeq(request.getSeq() + 1)
            .build());
    responseObserver.onCompleted();
  }

  @Override
  public void listen(Note request, StreamObserver<Note> responseObserver) {
    for (int i = 1; i <= 3; i++) {
      responseObserver.onNext(Note.newBuilder().setText(request.getText() + i).setSeq(i).build());
    }
    responseObserver.onCompleted();
  }

  @Override
  public StreamObserver<Note> collect(StreamObserver<Note> responseObserver) {
    List<String> texts = new ArrayList<>();
    return new StreamObserver<>() {
      @Override
      public void onNext(Note value) {
        texts.add(value.getText());
      }

      @Override
      public void onError(Throwable t) {}

      @Override
      public void onCompleted() {
        responseObserver.onNext(
            Note.newBuilder().setText(String.join(",", texts)).setSeq(texts.size()).build());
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
            Note.newBuilder()
                .setText(value.getText().toUpperCase(Locale.ROOT))
                .setSeq(value.getSeq())
                .build());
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
  public void ping(Empty request, StreamObserver<Timestamp> responseObserver) {
    responseObserver.onNext(
        Timestamp.newBuilder()
            .setSeconds(RecordEcho.PING.getEpochSecond())
            .setNanos(RecordEcho.PING.getNano())
            .build());
    responseObserver.onCompleted();
  }

  @Override
  public void count(StringValue request, StreamObserver<Int64Value> responseObserver) {
    responseObserver.onNext(Int64Value.of(request.getValue().length()));
    responseObserver.onCompleted();
  }
}
