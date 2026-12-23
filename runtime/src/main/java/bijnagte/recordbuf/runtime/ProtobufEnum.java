package bijnagte.recordbuf.runtime;

/** What every generated enum has: the number its constants have in the schema. */
public interface ProtobufEnum {

  /** The number of this constant. */
  int getNumber();
}
