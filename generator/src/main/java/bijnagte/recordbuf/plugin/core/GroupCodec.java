package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.function.Function;

/**
 * The codec of a message or well-known-type field in the group encoding. It uses the
 * length-delimited code of the type: the runtime puts a group that was read in that form, and turns
 * what is written in that form into a group. A message's own codec so needs nothing for the fields
 * of other messages that hold it as a group.
 */
final class GroupCodec implements FieldCodec {

  static final GroupCodec INSTANCE = new GroupCodec();

  /** The wire type of the tag that starts a group. */
  static final int WIRE_TYPE = 3;

  /** The local with the group that is being read. */
  static final String SOURCE = "group$";

  private GroupCodec() {}

  private static FieldCodec delimited(Field f) {
    return f.shape() instanceof FieldShape.Message ? MessageCodec.INSTANCE : WktCodec.INSTANCE;
  }

  @Override
  public Element writeSlot(Field f) {
    return eachValue(f, value -> writeValue(f, value));
  }

  @Override
  public Element sizeSlot(Field f) {
    return eachValue(f, value -> sizeValue(f, value));
  }

  /** Each element of a repeated field, or the value of a singular one that is set. */
  private static Element eachValue(Field f, Function<RawExpr, Element> use) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    return f.isRepeated()
        ? J.forEachVar("_m", "@E0", getter).body(use.apply(J.raw("_m"))).build()
        // A local, because a null check of an accessor does not hold inside the lambda.
        : J.ifThen("@E0 != null", getter)
            .body(J.var("_m", "@E0", getter), use.apply(J.raw("_m")))
            .build();
  }

  @Override
  public Element writeValue(Field f, RawExpr value) {
    String out = "out$";
    RawExpr write =
        f.shape() instanceof FieldShape.Message
            ? MessageCodec.nestedWrite(f, out, value)
            : WktCodec.nestedWrite(f, out, value);
    return J.expr("@T0.writeGroup(out, @L1, @N2 -> @E3)", TypeRefs.WIRE, f.number(), out, write);
  }

  @Override
  public Element sizeValue(Field f, RawExpr value) {
    RawExpr size =
        f.shape() instanceof FieldShape.Message
            ? MessageCodec.nestedSize(f, value)
            : WktCodec.nestedSize(f, value);
    return J.expr("size += @T0.groupSize(@L1, @E2)", TypeRefs.WIRE, f.number(), size);
  }

  @Override
  public Element decodeLocal(Field f) {
    return delimited(f).decodeLocal(f);
  }

  @Override
  public Case decodeCase(Field f) {
    return delimited(f).decodeCase(f);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    return delimited(f).decodeValueCase(f, held, assign);
  }

  @Override
  public int wireType(Field f) {
    return WIRE_TYPE;
  }

  @Override
  public boolean catchesViolations(Field f) {
    return delimited(f).catchesViolations(f);
  }

  /** The stream a decode arm reads the value of {@code f} from. */
  static RawExpr source(Field f) {
    return J.raw(f.facts().delimited() ? SOURCE : "in");
  }

  /** The statement ahead of an arm that puts the group in {@link #SOURCE}. */
  static Element readGroup() {
    return J.local(TypeRefs.CODED_INPUT_STREAM, SOURCE, "@T0.readGroup(in, tag)", TypeRefs.WIRE);
  }
}
