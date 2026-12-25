package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;

/**
 * A protobuf field the schema does not have, which the record keeps in its {@code unknownFields}.
 *
 * @param path the record's unknown fields, with the field number as key: {@code unknownFields[12]}
 * @param value the field number
 */
public record UnknownNumber(RecordPath path, Integer value) implements Unknown {

  @Override
  public String message() {
    return "unknown field " + value;
  }

  @Override
  public String toString() {
    return path.toString();
  }
}
