package bijnagte.recordbuf.fixture.grpcstubs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.InvalidProtocolBufferException;
import io.grpc.BindableService;
import io.grpc.ServerInterceptors;
import io.grpc.protobuf.services.ProtoReflectionServiceV1;
import io.grpc.reflection.v1.ServerReflectionGrpc;
import io.grpc.reflection.v1.ServerReflectionRequest;
import io.grpc.reflection.v1.ServerReflectionResponse;
import io.grpc.reflection.v1.ServiceResponse;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * U6 of the gRPC stubs plan (AE3): gRPC server reflection lists a generated recordbuf service and
 * resolves its file, including the message type declared in the file it imports, from the
 * descriptor the service embeds.
 */
class GrpcReflectionTest {

  private static List<ServerReflectionResponse> ask(
      InProcess grpc, ServerReflectionRequest... requests) throws Exception {
    Collector<ServerReflectionResponse> responses = new Collector<>();
    StreamObserver<ServerReflectionRequest> call =
        ServerReflectionGrpc.newStub(grpc.channel).serverReflectionInfo(responses);
    for (ServerReflectionRequest request : requests) {
      call.onNext(request);
    }
    call.onCompleted();
    return responses.await();
  }

  @Test
  void reflectionListsTheServiceAndResolvesItsFiles() throws Exception {
    BindableService reflection = ProtoReflectionServiceV1.newInstance();
    try (InProcess grpc =
        InProcess.serve(
            ServerInterceptors.intercept(new RecordEcho(), List.of()),
            List.of(reflection),
            List.of())) {
      List<ServerReflectionResponse> responses =
          ask(
              grpc,
              ServerReflectionRequest.newBuilder().setListServices("").build(),
              ServerReflectionRequest.newBuilder()
                  .setFileContainingSymbol("bijnagte.recordbuf.fixture.grpc.Echo")
                  .build(),
              ServerReflectionRequest.newBuilder()
                  .setFileContainingSymbol("bijnagte.recordbuf.fixture.grpc.Note")
                  .build());

      List<String> services =
          responses.get(0).getListServicesResponse().getServiceList().stream()
              .map(ServiceResponse::getName)
              .toList();
      assertTrue(services.contains("bijnagte.recordbuf.fixture.grpc.Echo"), services.toString());

      List<String> serviceFiles = fileNames(responses.get(1));
      assertTrue(serviceFiles.contains("grpc_service.proto"), serviceFiles.toString());
      FileDescriptorProto service = file(responses.get(1), "grpc_service.proto");
      assertEquals("Echo", service.getService(0).getName());
      assertEquals(6, service.getService(0).getMethodCount());

      assertEquals(List.of("grpc_messages.proto"), fileNames(responses.get(2)).subList(0, 1));
    }
  }

  private static List<String> fileNames(ServerReflectionResponse response)
      throws InvalidProtocolBufferException {
    List<String> names = new ArrayList<>();
    for (var bytes : response.getFileDescriptorResponse().getFileDescriptorProtoList()) {
      names.add(FileDescriptorProto.parseFrom(bytes).getName());
    }
    return names;
  }

  private static FileDescriptorProto file(ServerReflectionResponse response, String name)
      throws InvalidProtocolBufferException {
    for (var bytes : response.getFileDescriptorResponse().getFileDescriptorProtoList()) {
      FileDescriptorProto file = FileDescriptorProto.parseFrom(bytes);
      if (file.getName().equals(name)) {
        return file;
      }
    }
    throw new AssertionError(name + " is not in the response");
  }
}
