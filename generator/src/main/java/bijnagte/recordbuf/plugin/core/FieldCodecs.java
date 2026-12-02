package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;

/** Picks the {@link FieldCodec} of a field: the one place codec writers dispatch on its shape. */
final class FieldCodecs {

  private FieldCodecs() {}

  /** The strategy that encodes, sizes and decodes {@code f}, by its shape. */
  static FieldCodec of(Field f) {
    return switch (f.shape()) {
      case FieldShape.Scalar _ -> ScalarCodec.INSTANCE;
      case FieldShape.Enum _, FieldShape.Message _, FieldShape.Wkt _, FieldShape.Map _ ->
          CodecSourceMapping.UNMIGRATED;
    };
  }
}
