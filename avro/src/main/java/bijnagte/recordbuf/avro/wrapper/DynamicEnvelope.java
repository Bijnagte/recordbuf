package bijnagte.recordbuf.avro.wrapper;

/**
 * The dynamic well-known type envelope record: the content type (the well-known type's name, or an
 * {@code Any}'s own type URL) and the node's JSON text, tagged with the payload {@code format}.
 *
 * @param format the payload format; always {@code json} for the recordbuf bridge
 * @param contentType the content type of the payload
 * @param payload the payload text
 */
public record DynamicEnvelope(String format, String contentType, String payload) {

  /** The payload format the bridge writes. */
  public static final String JSON = "json";

  /**
   * An envelope with the {@code json} format.
   *
   * @param contentType the content type of the payload
   * @param payload the JSON text
   * @return the envelope
   */
  public static DynamicEnvelope json(String contentType, String payload) {
    return new DynamicEnvelope(JSON, contentType, payload);
  }
}
