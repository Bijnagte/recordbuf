package bijnagte.recordbuf.plugin.types;

/**
 * Wire-level primitive type for encoding — used by the codec generator to emit protobuf wire
 * primitives regardless of the Java boxed/primitive mapping. Distinguishes int from long, and
 * signed vs unsigned.
 */
public enum WireScalar {
  INT32,
  UINT32,
  SINT_32, /* zigzag */
  FIXED32, /* fixed-width */
  INT64,
  UINT64,
  SINT_64, /* zigzag */
  FIXED64, /* fixed-width */
  FLOAT,
  DOUBLE,
  BOOL,
  STRING,
  BYTES
}
