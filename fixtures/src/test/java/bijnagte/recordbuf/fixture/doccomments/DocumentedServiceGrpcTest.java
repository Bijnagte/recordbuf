package bijnagte.recordbuf.fixture.doccomments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import bijnagte.recordbuf.fixture.doccomments.rec.Documented;
import bijnagte.recordbuf.fixture.doccomments.rec.DocumentedServiceGrpc;
import bijnagte.recordbuf.fixture.doccomments.rec.Shade;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The documented service and enum of {@code doc_comments.proto} are generated code like any other:
 * their escaped comments must not cost the stubs or the enum their behavior.
 */
class DocumentedServiceGrpcTest {

  @Test
  void documentedRpcRoundTripsThroughTheGeneratedStubs() throws Exception {
    DocumentedServiceGrpc.DocumentedServiceImplBase service =
        new DocumentedServiceGrpc.DocumentedServiceImplBase() {
          @Override
          public void fetch(Documented request, StreamObserver<Documented> responseObserver) {
            responseObserver.onNext(request.toBuilder().name("fetched " + request.name()).build());
            responseObserver.onCompleted();
          }
        };
    String name = InProcessServerBuilder.generateName();
    Server server =
        InProcessServerBuilder.forName(name).directExecutor().addService(service).build().start();
    ManagedChannel channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    try {
      Documented request = Documented.builder().name("doc").build();

      assertEquals(
          "fetched doc", DocumentedServiceGrpc.newBlockingStub(channel).fetch(request).name());

      List<Documented> answers = new ArrayList<>();
      DocumentedServiceGrpc.newStub(channel)
          .fetch(
              request,
              new StreamObserver<>() {
                @Override
                public void onNext(Documented value) {
                  answers.add(value);
                }

                @Override
                public void onError(Throwable t) {
                  throw new AssertionError(t);
                }

                @Override
                public void onCompleted() {}
              });
      assertEquals(1, answers.size());
      assertEquals("fetched doc", answers.get(0).name());
    } finally {
      channel.shutdownNow();
      server.shutdownNow();
    }
  }

  @Test
  void documentedEnumMapsNumbers() {
    assertEquals(1, Shade.SHADE_DARK.getNumber());
    assertEquals(Shade.SHADE_DARK, Shade.forNumber(1));
    assertEquals(Shade.SHADE_UNSPECIFIED, Shade.forNumber(7));
    assertNull(Shade.forNumberOrNull(7));
  }
}
