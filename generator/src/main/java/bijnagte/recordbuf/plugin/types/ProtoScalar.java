package bijnagte.recordbuf.plugin.types;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The fifteen protobuf scalar types. A constant keeps its proto name, so a format that tells {@code
 * sfixed64} from {@code fixed64} (Avro, JSON Schema, GraphQL) still can, and the {@link WireScalar}
 * the codec frames it with, which collapses {@code sfixed32} to {@code FIXED32} and {@code
 * sfixed64} to {@code FIXED64}.
 */
public enum ProtoScalar {
  INT32("int32", WireScalar.INT32),
  UINT32("uint32", WireScalar.UINT32),
  SINT32("sint32", WireScalar.SINT_32),
  FIXED32("fixed32", WireScalar.FIXED32),
  SFIXED32("sfixed32", WireScalar.FIXED32),
  INT64("int64", WireScalar.INT64),
  UINT64("uint64", WireScalar.UINT64),
  SINT64("sint64", WireScalar.SINT_64),
  FIXED64("fixed64", WireScalar.FIXED64),
  SFIXED64("sfixed64", WireScalar.FIXED64),
  FLOAT("float", WireScalar.FLOAT),
  DOUBLE("double", WireScalar.DOUBLE),
  BOOL("bool", WireScalar.BOOL),
  STRING("string", WireScalar.STRING),
  BYTES("bytes", WireScalar.BYTES);

  private static final Map<String, ProtoScalar> BY_PROTO_NAME =
      Arrays.stream(values())
          .collect(Collectors.toUnmodifiableMap(ProtoScalar::protoName, Function.identity()));

  private final String protoName;
  private final WireScalar wire;

  ProtoScalar(String protoName, WireScalar wire) {
    this.protoName = protoName;
    this.wire = wire;
  }

  /** The proto scalar name, such as {@code "int32"} or {@code "sfixed64"}. */
  public String protoName() {
    return protoName;
  }

  /** The wire primitive the codec frames this scalar with. */
  public WireScalar wire() {
    return wire;
  }

  /**
   * Resolve a proto scalar name to its constant.
   *
   * @param protoName the proto scalar name (for example {@code "int32"}, {@code "string"})
   * @throws IllegalStateException if {@code protoName} is not one of the fifteen scalar names
   */
  public static ProtoScalar of(String protoName) {
    ProtoScalar scalar = BY_PROTO_NAME.get(protoName);
    if (scalar == null) {
      throw new IllegalStateException("unknown scalar type " + protoName);
    }
    return scalar;
  }
}
