package bijnagte.recordbuf.plugin.avro;

/**
 * Raised by the Avro bridge when a {@code .proto} declaration has no representable Avro mapping: a
 * dynamic well-known type ({@code Struct}/{@code Value}/{@code ListValue}/{@code Any}) that has no
 * JSON envelope to ride, a message reference that resolves to nothing, or a name the bridge cannot
 * disambiguate. Rather than emit malformed or wrong-typed Avro, the generation aborts with a clear
 * message.
 */
public final class AvroUnsupportedException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /**
   * @param protoName the offending proto type or field
   * @param reason why it cannot be bridged
   */
  public AvroUnsupportedException(String protoName, String reason) {
    super("avro bridge: " + protoName + " -> " + reason);
  }
}
