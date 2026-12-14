package bijnagte.recordbuf.fixture.golden.format;

/**
 * The way an Avro golden format reaches the specific record's coders. Every path is compared with
 * the same golden.
 */
enum AvroPath {

  /**
   * The specific record's own model: a wrapper's {@code MODEL$} (custom coders on), or the native
   * class's. Binary goes through {@code toByteBuffer} and {@code fromByteBuffer}.
   */
  CUSTOM_CODERS("custom coders"),

  /**
   * A datum writer and reader on {@code SpecificData.get()}, which has custom coders off: a wrapper
   * is read through its indexed {@code get} and {@code put}.
   */
  INDEXED("indexed"),

  /**
   * Decode only: the golden is re-encoded under a writer schema whose record fields are in reverse
   * order, and read by a reader with the record's own schema. That runs the wrapper's
   * field-order-differs decode branch.
   */
  REVERSED_WRITER("reversed writer");

  private final String label;

  AvroPath(String label) {
    this.label = label;
  }

  /** Returns the label that tells a variant's tests from the default path's. */
  String label() {
    return label;
  }
}
