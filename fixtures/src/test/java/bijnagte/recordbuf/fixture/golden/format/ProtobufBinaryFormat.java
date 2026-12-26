package bijnagte.recordbuf.fixture.golden.format;

import bijnagte.recordbuf.fixture.golden.GoldenAssertions;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import com.google.protobuf.MessageLite;
import java.lang.reflect.InvocationTargetException;
import java.util.Optional;

/**
 * The protobuf binary wire format of a record, as {@code .pb.hex} goldens.
 *
 * <p>{@link #serialize} is the record's own codec when the run generated one ({@code direct} or
 * {@code both}); in {@code native} mode, where there is no codec, it crosses through the
 * generated {@code Interop} to the protobuf-java reference instead. {@link #deserialize} runs two
 * checks on the golden bytes, in this order:
 *
 * <ol>
 *   <li>the live protobuf-java oracle: the golden is parsed by the reference message class (see
 *       {@link ReferenceTypes}) and re-serialized, and the result must equal the golden byte for
 *       byte. This proves the golden is exactly what protobuf-java itself writes, so a golden can
 *       never encode a recordbuf quirk;
 *   <li>the record's generated {@code fromBytes} decodes the golden, or, in {@code native} mode,
 *       the reference message parsed from the golden crosses back through {@code Interop.from}.
 * </ol>
 *
 * The format applies to records with a codec, or with an {@code Interop} and a reference class.
 */
public final class ProtobufBinaryFormat implements GoldenFormat.Binary {

  @Override
  public String extension() {
    return "pb.hex";
  }

  @Override
  public Optional<String> notApplicableReason(Object record) {
    // Every ProtobufMessage record decodes through its own fromBytes, with or without a
    // protobuf-java reference class; only non-record types (enums, map entries) are inapplicable.
    // The oracle below runs only when a reference class resolves. A native-mode record has no
    // codec, so it applies only through its Interop and a reference class.
    if (record instanceof ProtobufMessage) {
      return Optional.empty();
    }
    if (Proto3JsonFormat.interopOf(MessageTypes.of(record)).isPresent()) {
      return ReferenceTypes.missingReason(MessageTypes.of(record));
    }
    return Optional.of(
        record.getClass().getName()
            + " has neither a recordbuf codec nor a generated Interop converter, so it cannot"
            + " be serialized as protobuf binary");
  }

  @Override
  public byte[] serialize(Object record) throws Exception {
    if (record instanceof ProtobufMessage message) {
      return message.toByteArray();
    }
    Class<?> interop =
        Proto3JsonFormat.interopOf(MessageTypes.of(record))
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        record.getClass().getName()
                            + " is not a recordbuf ProtobufMessage record and has no Interop"));
    return ((MessageLite) interop.getMethod("to", MessageTypes.of(record)).invoke(null, record))
        .toByteArray();
  }

  @Override
  public Object deserialize(byte[] goldenBytes, Class<?> recordType) throws Exception {
    checkProtobufJavaOracle(goldenBytes, recordType);
    try {
      return recordType.getMethod("fromBytes", byte[].class).invoke(null, (Object) goldenBytes);
    } catch (NoSuchMethodException noCodec) {
      // Native mode: no codec, so parse the reference and cross back through Interop.
      Class<? extends MessageLite> reference =
          ReferenceTypes.referenceFor(recordType)
              .orElseThrow(
                  () ->
                      new IllegalArgumentException(
                          ReferenceTypes.missingReason(recordType)
                              .orElse(recordType.getName())));
      MessageLite parsed =
          ((MessageLite) reference.getMethod("getDefaultInstance").invoke(null))
              .getParserForType()
              .parseFrom(goldenBytes);
      Class<?> interop =
          Proto3JsonFormat.interopOf(recordType)
              .orElseThrow(
                  () ->
                      new IllegalArgumentException(
                          recordType.getName() + " has no generated Interop converter"));
      return interop.getMethod("from", reference).invoke(null, parsed);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof Exception cause) {
        throw cause;
      }
      throw e;
    }
  }

  private static void checkProtobufJavaOracle(byte[] goldenBytes, Class<?> recordType)
      throws Exception {
    Optional<Class<? extends MessageLite>> reference = ReferenceTypes.referenceFor(recordType);
    if (reference.isEmpty()) {
      return;
    }
    MessageLite defaultInstance =
        (MessageLite) reference.get().getMethod("getDefaultInstance").invoke(null);
    byte[] reserialized = defaultInstance.getParserForType().parseFrom(goldenBytes).toByteArray();
    GoldenAssertions.assertBinaryMatches(
        goldenBytes,
        reserialized,
        "the protobuf-java oracle check of "
            + reference.get().getName()
            + " (golden bytes vs protobuf-java parse + re-serialize)");
  }
}
