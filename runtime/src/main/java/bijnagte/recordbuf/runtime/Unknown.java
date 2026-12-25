package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;

/**
 * Something a record received that its schema does not know, usually because the sender has a newer
 * one. The record keeps it and passes it on; {@link UnknownChecks} lists and rejects it.
 */
public sealed interface Unknown
    permits UnrecognizedEnum, UnrecognizedMember, UnknownProperty, UnknownNumber {

  /** Where it is, from the record that was asked: {@code items[2].status}. */
  RecordPath path();

  /** What was received: a name or a number. */
  Object value();

  /** What is wrong with it: {@code unknown value 99, expected one of RED, GREEN}. */
  String message();
}
