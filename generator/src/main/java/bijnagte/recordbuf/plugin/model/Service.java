package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A {@code service} declaration of a {@code .proto} file, as the gRPC bridge sees it.
 *
 * <p>{@code name} is the proto service name ({@code PetService}) and {@code fullName} the
 * package-qualified name gRPC puts on the wire ({@code petstore.v1.PetService}); a full method name
 * is {@code fullName + "/" + rpc.name()}. {@code comment} is the leading comment of the
 * declaration, if any.
 */
@RecordBuilder
public record Service(String name, String fullName, @Nullable String comment, List<Rpc> rpcs) {

  /** Take a defensive copy of {@link #rpcs}; a {@code null} list becomes empty. */
  public Service {
    rpcs = (rpcs == null) ? List.of() : List.copyOf(rpcs);
  }

  /**
   * Returns a new {@code ServiceBuilder} for {@code Service}; set each component on it, then call
   * {@code build()}.
   */
  public static ServiceBuilder builder() {
    return ServiceBuilder.builder();
  }

  /**
   * How many messages each side of an rpc sends: gRPC's four method types. The constants are named
   * after grpc-java's {@code MethodDescriptor.MethodType}, so the gRPC bridge renders {@code
   * name()} as the method type; keep the two in step.
   */
  public enum Kind {
    /** One request, one response. */
    UNARY,
    /** A stream of requests, one response. */
    CLIENT_STREAMING,
    /** One request, a stream of responses. */
    SERVER_STREAMING,
    /** A stream each way. */
    BIDI_STREAMING;

    /** The kind for the {@code client_streaming} and {@code server_streaming} flags of an rpc. */
    public static Kind of(boolean clientStreaming, boolean serverStreaming) {
      if (clientStreaming) {
        return serverStreaming ? BIDI_STREAMING : CLIENT_STREAMING;
      }
      return serverStreaming ? SERVER_STREAMING : UNARY;
    }
  }

  /**
   * One {@code rpc} of a service.
   *
   * @param name the rpc name as declared ({@code GetPet})
   * @param kind the gRPC method type
   * @param request the request message
   * @param response the response message
   * @param comment the leading comment of the rpc, if any
   */
  public record Rpc(
      String name,
      Kind kind,
      MessageType request,
      MessageType response,
      @Nullable String comment) {}

  /**
   * The message on one side of an rpc.
   *
   * @param protoFqn the proto type name without the leading dot ({@code petstore.v1.Pet})
   * @param javaType the Java type the stubs use: the generated record, or a well-known type's
   *     native type
   * @param wkt the well-known type entry when the message is one, otherwise {@code null}
   */
  public record MessageType(
      String protoFqn, @Nullable TypeRef javaType, @Nullable WellKnownType wkt) {

    /** Whether the message has no gRPC marshaller ({@code Any}, {@code Struct}, ...). */
    public boolean unsupported() {
      return javaType == null;
    }
  }
}
