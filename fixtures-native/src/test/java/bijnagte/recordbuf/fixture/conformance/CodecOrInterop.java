package bijnagte.recordbuf.fixture.conformance;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;

/**
 * Wire access for the conformance mirror: prefers the record codec ({@code fromBytes} / {@code
 * toByteArray}) when the run generated one, and falls back to the {@code Interop} adapter over the
 * protobuf-java reference when it did not (native mode). The codec path is what the conformance
 * suite exists to verify: strictness and wire-order properties live in the codec's parser, not in
 * protobuf-java's.
 */
final class CodecOrInterop {

  private CodecOrInterop() {}

  static <T> T decode(Class<T> recordType, byte[] bytes) throws IOException {
    try {
      return recordType.cast(
          recordType.getMethod("fromBytes", byte[].class).invoke(null, (Object) bytes));
    } catch (NoSuchMethodException noCodec) {
      // fall through to the Interop adapter
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(recordType.getName() + " is not decodable", e);
    }
    try {
      Class<?> interop = interopOf(recordType);
      Class<?> reference = interop.getMethod("to", recordType).getReturnType();
      Object parsed = reference.getMethod("parseFrom", byte[].class).invoke(null, (Object) bytes);
      return recordType.cast(interop.getMethod("from", reference).invoke(null, parsed));
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(recordType.getName() + " has no usable Interop", e);
    }
  }

  static byte[] encode(Object record) throws IOException {
    try {
      return (byte[]) record.getClass().getMethod("toByteArray").invoke(record);
    } catch (NoSuchMethodException noCodec) {
      // fall through to the Interop adapter
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(record.getClass().getName() + " is not encodable", e);
    }
    try {
      Class<?> interop = interopOf(record.getClass());
      Object reference = interop.getMethod("to", record.getClass()).invoke(null, record);
      return (byte[]) reference.getClass().getMethod("toByteArray").invoke(reference);
    } catch (InvocationTargetException e) {
      throw unwrap(e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(record.getClass().getName() + " has no usable Interop", e);
    }
  }

  private static IOException unwrap(InvocationTargetException e) {
    if (e.getCause() instanceof IOException io) {
      return io;
    }
    if (e.getCause() instanceof RuntimeException runtime) {
      throw runtime;
    }
    return new IOException(e.getCause());
  }

  private static Class<?> interopOf(Class<?> recordType) throws NoSuchMethodException {
    return Arrays.stream(recordType.getDeclaredClasses())
        .filter(nested -> nested.getSimpleName().equals("Interop"))
        .findFirst()
        .orElseThrow(() -> new NoSuchMethodException(recordType.getName() + " has no Interop"));
  }
}
