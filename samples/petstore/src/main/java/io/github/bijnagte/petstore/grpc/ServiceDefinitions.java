package io.github.bijnagte.petstore.grpc;

import bijnagte.recordbuf.runtime.ProtobufMarshaller;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import io.github.bijnagte.petstore.domain.NotFoundException;
import io.grpc.BindableService;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.MethodType;
import io.grpc.ServerServiceDefinition;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCalls;
import io.grpc.stub.StreamObserver;
import jakarta.validation.ConstraintViolationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The small piece of gRPC plumbing this sample needs. recordbuf generates records, not gRPC stubs,
 * so the service definitions are assembled by hand: a {@link MethodDescriptor} per RPC whose
 * marshallers are recordbuf's {@link ProtobufMarshaller}, and a handler per method.
 *
 * <p>This is the part a future runtime helper could absorb. Everything else in the gRPC package
 * only says which methods exist and what they do.
 */
final class ServiceDefinitions {

  private ServiceDefinitions() {}

  /**
   * Builds a gRPC marshaller for a recordbuf record from the record's generated {@code fromBytes}.
   *
   * @param decode the record's static byte-array decoder
   * @return a marshaller that reads and writes the record on the protobuf wire
   * @param <T> the record type
   */
  static <T extends ProtobufMessage> MethodDescriptor.Marshaller<T> marshaller(
      ProtobufMarshaller.ByteDecoder<T> decode) {
    return new RecordMarshaller<>(decode);
  }

  /** The marshaller {@link #marshaller} builds; it keeps the decoder so a server can reuse it. */
  private static final class RecordMarshaller<T extends ProtobufMessage>
      implements MethodDescriptor.Marshaller<T> {

    private final ProtobufMarshaller.ByteDecoder<T> decode;
    private final ProtobufMarshaller<T> wire;

    private RecordMarshaller(ProtobufMarshaller.ByteDecoder<T> decode) {
      this.decode = decode;
      this.wire = ProtobufMarshaller.of(decode);
    }

    @Override
    public InputStream stream(T value) {
      try {
        return new ByteArrayInputStream(value.toByteArray());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    @Override
    public T parse(InputStream stream) {
      try {
        return wire.read(stream);
      } catch (ConstraintViolationException e) {
        throw invalidArgument(e).asRuntimeException();
      } catch (IOException | UncheckedIOException e) {
        throw notAMessage(e).asRuntimeException();
      }
    }
  }

  /**
   * Hands a request to the handler as bytes. grpc-java answers a request {@code parse} that throws
   * with {@code UNKNOWN}, whatever the exception is, so a server cannot map a bad request to {@code
   * INVALID_ARGUMENT} from inside a marshaller. It decodes in the handler instead, where a failure
   * can be turned into a status.
   */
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

  /**
   * Decodes a request on the server, failing the call with {@code INVALID_ARGUMENT} when the bytes
   * are not a valid record: not protobuf, or violating a constraint.
   */
  private static <Req extends ProtobufMessage> Req decodeRequest(
      MethodDescriptor<Req, ?> method, byte[] bytes) {
    if (!(method.getRequestMarshaller() instanceof RecordMarshaller<Req> marshaller)) {
      throw new IllegalArgumentException(method.getFullMethodName() + " was not built by method()");
    }
    try {
      return marshaller.decode.decode(bytes);
    } catch (ConstraintViolationException e) {
      throw invalidArgument(e).asRuntimeException();
    } catch (IOException e) {
      throw notAMessage(e).asRuntimeException();
    }
  }

  private static Status notAMessage(Exception e) {
    return Status.INVALID_ARGUMENT.withDescription("Not a valid message").withCause(e);
  }

  /**
   * The {@code INVALID_ARGUMENT} status for a constraint violation, whether recordbuf's decode
   * found it or a {@code Validator} did. The description lists the violations as {@code path:
   * message} pairs.
   *
   * @param e the violation exception
   * @return the status to fail the call with
   */
  static Status invalidArgument(ConstraintViolationException e) {
    String description =
        e.getConstraintViolations().stream()
            .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
            .collect(Collectors.joining("; "));
    return Status.INVALID_ARGUMENT.withDescription(description).withCause(e);
  }

  /**
   * Describes one RPC.
   *
   * @param service the full service name, for example {@code petstore.v1.PetService}
   * @param method the method name
   * @param type unary or server streaming
   * @param request the request record's decoder
   * @param response the response record's decoder
   * @return the method descriptor, usable by both server and client
   * @param <Req> the request type
   * @param <Resp> the response type
   */
  static <Req extends ProtobufMessage, Resp extends ProtobufMessage>
      MethodDescriptor<Req, Resp> method(
          String service,
          String method,
          MethodType type,
          ProtobufMarshaller.ByteDecoder<Req> request,
          ProtobufMarshaller.ByteDecoder<Resp> response) {
    return MethodDescriptor.<Req, Resp>newBuilder()
        .setType(type)
        .setFullMethodName(MethodDescriptor.generateFullMethodName(service, method))
        .setRequestMarshaller(marshaller(request))
        .setResponseMarshaller(marshaller(response))
        .build();
  }

  /**
   * Starts a service definition.
   *
   * @param name the full service name
   * @return a builder to add methods to
   */
  static Builder service(String name) {
    return new Builder(name);
  }

  /** Collects handlers into a {@link BindableService} that gRPC servers can register. */
  static final class Builder {

    private final ServerServiceDefinition.Builder definition;

    private Builder(String name) {
      this.definition = ServerServiceDefinition.builder(name);
    }

    /**
     * Adds a unary method. A {@link NotFoundException} from the handler becomes {@code NOT_FOUND}
     * and a {@code ConstraintViolationException} becomes {@code INVALID_ARGUMENT}.
     *
     * @param method the method descriptor
     * @param handler computes the response
     * @return this builder
     * @param <Req> the request type
     * @param <Resp> the response type
     */
    <Req extends ProtobufMessage, Resp extends ProtobufMessage> Builder unary(
        MethodDescriptor<Req, Resp> method, Function<Req, Resp> handler) {
      definition.addMethod(
          serverSide(method),
          ServerCalls.asyncUnaryCall((byte[] bytes, StreamObserver<Resp> observer) -> {
            try {
              observer.onNext(handler.apply(decodeRequest(method, bytes)));
              observer.onCompleted();
            } catch (NotFoundException e) {
              observer.onError(notFound(e));
            } catch (ConstraintViolationException e) {
              observer.onError(invalidArgument(e).asRuntimeException());
            } catch (StatusRuntimeException e) {
              observer.onError(e);
            }
          }));
      return this;
    }

    /**
     * Adds a server-streaming method. The handler owns the stream and completes it.
     *
     * @param method the method descriptor
     * @param handler writes responses to the observer
     * @return this builder
     * @param <Req> the request type
     * @param <Resp> the response type
     */
    <Req extends ProtobufMessage, Resp extends ProtobufMessage> Builder serverStreaming(
        MethodDescriptor<Req, Resp> method, BiConsumer<Req, StreamObserver<Resp>> handler) {
      definition.addMethod(
          serverSide(method),
          ServerCalls.asyncServerStreamingCall((byte[] bytes, StreamObserver<Resp> observer) -> {
            try {
              handler.accept(decodeRequest(method, bytes), observer);
            } catch (NotFoundException e) {
              observer.onError(notFound(e));
            } catch (ConstraintViolationException e) {
              observer.onError(invalidArgument(e).asRuntimeException());
            } catch (StatusRuntimeException e) {
              observer.onError(e);
            }
          }));
      return this;
    }

    /**
     * Finishes the definition.
     *
     * @return a service gRPC servers can bind
     */
    BindableService build() {
      ServerServiceDefinition built = definition.build();
      return () -> built;
    }

    /** The method as the server sees it: the request arrives as bytes, see {@link RawBytes}. */
    private static <Req, Resp> MethodDescriptor<byte[], Resp> serverSide(
        MethodDescriptor<Req, Resp> method) {
      return method.toBuilder(new RawBytes(), method.getResponseMarshaller()).build();
    }

    private static Throwable notFound(NotFoundException e) {
      return Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException();
    }
  }
}
