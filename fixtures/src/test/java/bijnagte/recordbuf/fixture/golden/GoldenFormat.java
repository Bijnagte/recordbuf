package bijnagte.recordbuf.fixture.golden;

import java.util.List;
import java.util.Optional;

/**
 * One serialization format a golden case is checked in. An implementation owns the four things the
 * matrix needs: the golden file {@link #extension()}, whether a record takes part at all ({@link
 * #notApplicableReason}), how to serialize a record, and how to deserialize golden content back to
 * a record.
 *
 * <p>The sealed subtypes fix the golden content type and with it the comparison rule: {@link Json}
 * goldens are text compared by {@link GoldenAssertions#assertJsonMatches}, {@link Binary} goldens
 * are hex files holding bytes compared by {@link GoldenAssertions#assertBinaryMatches}.
 */
public sealed interface GoldenFormat permits GoldenFormat.Json, GoldenFormat.Binary {

  /** Returns the golden file extension without the leading dot, e.g. {@code "pb.hex"}. */
  String extension();

  /**
   * Returns the label of this format in test names. It is the {@link #extension()} unless the
   * format is a {@linkplain #variants() variant} of another.
   */
  default String label() {
    return extension();
  }

  /**
   * Returns other ways through the same format, which the matrix runs against the same goldens and
   * with the same outcome as this format, under their own {@link #label()}. A variant shares this
   * format's extension and has no variants of its own.
   */
  default List<GoldenFormat> variants() {
    return List.of();
  }

  /** Returns whether this format only decodes: the matrix runs no forward test for it. */
  default boolean reverseOnly() {
    return false;
  }

  /**
   * Returns why this format cannot represent {@code record}, or empty if it can. A case that
   * declares an outcome other than not-applicable for a record the format rejects fails
   * construction.
   */
  default Optional<String> notApplicableReason(Object record) {
    return Optional.empty();
  }

  /** A format whose goldens are JSON text. */
  non-sealed interface Json extends GoldenFormat {

    /** Serializes {@code record} to JSON text. */
    String serialize(Object record) throws Exception;

    /** Deserializes golden JSON text to a record of {@code recordType}. */
    Object deserialize(String goldenText, Class<?> recordType) throws Exception;
  }

  /** A format whose goldens are hex-encoded bytes. */
  non-sealed interface Binary extends GoldenFormat {

    /** Serializes {@code record} to bytes. */
    byte[] serialize(Object record) throws Exception;

    /** Deserializes golden bytes to a record of {@code recordType}. */
    Object deserialize(byte[] goldenBytes, Class<?> recordType) throws Exception;
  }
}
