package bijnagte.recordbuf.fixture.grpcstubs;

import io.grpc.stub.StreamObserver;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/** A response observer that collects every message and completes when the call does. */
final class Collector<T> implements StreamObserver<T> {

  private final List<T> values = new CopyOnWriteArrayList<>();
  private final CompletableFuture<List<T>> done = new CompletableFuture<>();

  @Override
  public void onNext(T value) {
    values.add(value);
  }

  @Override
  public void onError(Throwable t) {
    done.completeExceptionally(t);
  }

  @Override
  public void onCompleted() {
    done.complete(List.copyOf(values));
  }

  /** The messages of the call, once it completed. */
  List<T> await() throws Exception {
    return done.get(5, TimeUnit.SECONDS);
  }
}
