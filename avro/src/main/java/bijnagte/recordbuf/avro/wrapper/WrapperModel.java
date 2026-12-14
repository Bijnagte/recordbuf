package bijnagte.recordbuf.avro.wrapper;

import org.apache.avro.specific.SpecificData;

/**
 * The {@code SpecificData} model of a generated wrapper: custom coders are on, so a datum writer or
 * reader built over it calls the wrapper's {@code customEncode} and {@code customDecode}.
 *
 * <p>It is a subclass because Avro serves a plain {@code SpecificData} with its fast reader, which
 * reads through the indexed {@code put} and never calls {@code customDecode}. A wrapper holds one
 * as its {@code MODEL$}, which is where {@code SpecificData.getForClass} looks for the model of a
 * specific record class, and registers the logical-type conversions its schema uses.
 */
public final class WrapperModel extends SpecificData {

  /**
   * A model that finds record classes through {@code classLoader}.
   *
   * @param classLoader the loader of the wrapper that holds the model, so a record is instantiated
   *     by name from the loader that defines the generated classes
   */
  public WrapperModel(ClassLoader classLoader) {
    super(classLoader);
    setCustomCoders(true);
  }
}
