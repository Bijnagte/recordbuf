package bijnagte.recordbuf.grpc;

import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.ProtobufMarshaller;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import bijnagte.recordbuf.runtime.wkt.Wkt;
import com.google.protobuf.Message;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.Marshaller;
import io.grpc.MethodDescriptor.MethodType;
import io.grpc.MethodDescriptor.PrototypeMarshaller;
import io.grpc.ServiceDescriptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * The runtime the generated {@code <Service>Grpc} classes call into: one marshaller per message on
 * the wire, and the method and service descriptors that carry them to grpc-java.
 *
 * <p>A marshaller decodes the request bytes into the record before anything else sees the call, the
 * same way protoc-gen-grpc-java's protobuf marshallers do, so server and client interceptors see
 * the typed record. Bytes that do not decode fail with {@code INVALID_ARGUMENT}; grpc-java decides
 * what status the peer finally receives.
 *
 * <p>Every marshaller is a {@link PrototypeMarshaller} that answers {@code null} for its prototype
 * (there is no protobuf-java default instance to give), which servers that cast every marshaller to
 * that type, such as Vert.x's gRPC server in Quarkus, need to start. The prototype is only read to
 * decode gRPC JSON, which these marshallers do not speak.
 *
 * <p>Every method and service descriptor carries a schema descriptor backed by the embedded {@link
 * FileDescriptors.Source} of its {@code .proto} file, which is what gRPC server reflection reads.
 */
public final class RecordbufGrpc {

  private RecordbufGrpc() {}

  /**
   * A marshaller for a generated record, from its class and its static {@code fromBytes}. Prefer
   * this to {@link #marshaller(ProtobufMarshaller.ByteDecoder)}: its {@link
   * PrototypeMarshaller#getMessageClass()} reports the record class, which grpc-java tooling reads.
   * The generated {@code <Service>Grpc} stubs call this one.
   *
   * @param type the record class
   * @param decode the record type's byte-array decoder
   * @return a marshaller that writes and reads the record on the protobuf wire
   * @param <T> the record type
   */
  public static <T extends ProtobufMessage> Marshaller<T> marshaller(
      Class<T> type, ProtobufMarshaller.ByteDecoder<T> decode) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(decode, "decode");
    return new BytesMarshaller<>(type, RecordbufGrpc::encode, decode::decode);
  }

  /**
   * A marshaller for a generated record, from its static {@code fromBytes}. The decoder does not
   * name its record class, so {@link PrototypeMarshaller#getMessageClass()} reports {@link
   * ProtobufMessage}; prefer {@link #marshaller(Class, ProtobufMarshaller.ByteDecoder)}.
   *
   * @param decode the record type's byte-array decoder
   * @return a marshaller that writes and reads the record on the protobuf wire
   * @param <T> the record type
   */
  @SuppressWarnings("unchecked")
  public static <T extends ProtobufMessage> Marshaller<T> marshaller(
      ProtobufMarshaller.ByteDecoder<T> decode) {
    Objects.requireNonNull(decode, "decode");
    // The decoder does not name its record class, so the base class of every record stands in.
    return new BytesMarshaller<>(
        (Class<T>) ProtobufMessage.class, RecordbufGrpc::encode, decode::decode);
  }

  /**
   * A marshaller for a record in {@code native} proto mode, which has no recordbuf codec: encoding
   * goes through the record's {@code Interop} adapter to its protobuf-java reference type and its
   * {@code toByteArray}, decoding parses with the reference type's static {@code parseFrom} and
   * converts back through {@code Interop.from}. The generated {@code <Service>Grpc} stubs call this
   * one in {@code native} mode; the codec overloads above serve {@code direct} and {@code both}.
   *
   * @param type the record class
   * @param parse the protobuf-java reference type's {@code parseFrom(byte[])} as a {@link
   *     ByteParser}
   * @param to the adapter's {@code to} conversion, record to reference type
   * @param from the adapter's {@code from} conversion, reference type to record
   * @return a marshaller that writes and reads the record on the protobuf wire through
   *     protobuf-java
   * @param <T> the record type
   * @param <R> the protobuf-java reference type
   */
  public static <T, R extends Message> Marshaller<T> marshaller(
      Class<T> type, ByteParser<R> parse, Function<T, R> to, Function<R, T> from) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(parse, "parse");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(from, "from");
    return new BytesMarshaller<>(
        type, value -> to.apply(value).toByteArray(), bytes -> from.apply(parse.parse(bytes)));
  }

  /** Parses a protobuf-java reference type from its message bytes. */
  @FunctionalInterface
  public interface ByteParser<T> {
    T parse(byte[] bytes) throws IOException;
  }

  /**
   * A marshaller for {@code google.protobuf.Empty}, which recordbuf maps to {@link Empty}.
   *
   * @return the marshaller
   */
  public static Marshaller<Empty> empty() {
    return new BytesMarshaller<>(Empty.class, Wkt::empty, Wkt::parseEmpty);
  }

  /**
   * A marshaller for {@code google.protobuf.Timestamp}, which recordbuf maps to {@link Instant}.
   *
   * @return the marshaller
   */
  public static Marshaller<Instant> timestamp() {
    return new BytesMarshaller<>(Instant.class, Wkt::timestamp, Wkt::parseTimestamp);
  }

  /**
   * A marshaller for {@code google.protobuf.Duration}, which recordbuf maps to {@link Duration}.
   *
   * @return the marshaller
   */
  public static Marshaller<Duration> duration() {
    return new BytesMarshaller<>(Duration.class, Wkt::duration, Wkt::parseDuration);
  }

  /**
   * A marshaller for {@code google.protobuf.FieldMask}, which recordbuf maps to {@link FieldMask}.
   *
   * @return the marshaller
   */
  public static Marshaller<FieldMask> fieldMask() {
    return new BytesMarshaller<>(FieldMask.class, Wkt::fieldMask, Wkt::parseFieldMask);
  }

  /**
   * A marshaller for a scalar wrapper ({@code google.protobuf.Int32Value} and friends), which
   * recordbuf maps to the boxed value it wraps.
   *
   * @param wire the wrapper's wire scalar
   * @param type the boxed Java type the wrapper maps to
   * @return the marshaller
   * @param <T> the boxed type
   */
  public static <T> Marshaller<T> wrapper(Wkt.Wrap wire, Class<T> type) {
    Objects.requireNonNull(wire, "wire");
    Objects.requireNonNull(type, "type");
    return new BytesMarshaller<T>(
        type, value -> Wkt.wrap(wire, value), bytes -> type.cast(Wkt.parse(wire, bytes)));
  }

  /**
   * The descriptor of one rpc.
   *
   * @param type the gRPC method type
   * @param serviceName the full service name, such as {@code petstore.v1.PetService}
   * @param methodName the rpc name as declared, such as {@code GetPet}
   * @param request the request marshaller
   * @param response the response marshaller
   * @param file the embedded descriptor of the {@code .proto} file declaring the service
   * @return the method descriptor, usable by servers and clients
   * @param <ReqT> the request type
   * @param <RespT> the response type
   */
  public static <ReqT, RespT> MethodDescriptor<ReqT, RespT> method(
      MethodType type,
      String serviceName,
      String methodName,
      Marshaller<ReqT> request,
      Marshaller<RespT> response,
      FileDescriptors.Source file) {
    return MethodDescriptor.<ReqT, RespT>newBuilder()
        .setType(type)
        .setFullMethodName(MethodDescriptor.generateFullMethodName(serviceName, methodName))
        .setSampledToLocalTracing(true)
        .setRequestMarshaller(request)
        .setResponseMarshaller(response)
        .setSchemaDescriptor(new Schemas.MethodSchema(file, simpleName(serviceName), methodName))
        .build();
  }

  /**
   * The descriptor of a service.
   *
   * @param serviceName the full service name
   * @param file the embedded descriptor of the {@code .proto} file declaring the service
   * @param methods every method of the service
   * @return the service descriptor
   */
  public static ServiceDescriptor service(
      String serviceName, FileDescriptors.Source file, MethodDescriptor<?, ?>... methods) {
    ServiceDescriptor.Builder builder =
        ServiceDescriptor.newBuilder(serviceName)
            .setSchemaDescriptor(new Schemas.ServiceSchema(file, simpleName(serviceName)));
    for (MethodDescriptor<?, ?> method : methods) {
      builder.addMethod(method);
    }
    return builder.build();
  }

  private static String simpleName(String serviceName) {
    return serviceName.substring(serviceName.lastIndexOf('.') + 1);
  }

  private static byte[] encode(ProtobufMessage value) throws IOException {
    return value.toByteArray();
  }

  /** Encodes a value to its message bytes. */
  @FunctionalInterface
  private interface Encoder<T> {
    byte[] encode(T value) throws IOException;
  }

  /** Decodes a value from its message bytes. */
  @FunctionalInterface
  private interface Decoder<T> {
    T decode(byte[] bytes) throws IOException;
  }

  /** A marshaller over a byte-array encoder and decoder. */
  private static final class BytesMarshaller<T> implements PrototypeMarshaller<T> {

    private final Class<T> messageClass;
    private final Encoder<T> encoder;
    private final Decoder<T> decoder;

    private BytesMarshaller(Class<T> messageClass, Encoder<T> encoder, Decoder<T> decoder) {
      this.messageClass = messageClass;
      this.encoder = encoder;
      this.decoder = decoder;
    }

    @Override
    public Class<T> getMessageClass() {
      return messageClass;
    }

    @Override
    public @Nullable T getMessagePrototype() {
      return null;
    }

    @Override
    public InputStream stream(T value) {
      try {
        return new ByteArrayInputStream(encoder.encode(value));
      } catch (IOException e) {
        throw Status.INTERNAL
            .withDescription("Could not encode the message")
            .withCause(e)
            .asRuntimeException();
      }
    }

    @Override
    public T parse(InputStream stream) {
      try {
        return decoder.decode(stream.readAllBytes());
      } catch (StatusRuntimeException e) {
        throw e;
      } catch (IOException | RuntimeException e) {
        throw invalid(e);
      }
    }

    private static StatusRuntimeException invalid(Exception e) {
      String detail = e.getMessage();
      return Status.INVALID_ARGUMENT
          .withDescription(
              detail == null ? "Not a valid message" : "Not a valid message: " + detail)
          .withCause(e)
          .asRuntimeException();
    }
  }
}
