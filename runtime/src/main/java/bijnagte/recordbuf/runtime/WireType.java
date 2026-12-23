package bijnagte.recordbuf.runtime;

/**
 * The protobuf wire types a field's value occupies on the wire, in the 0-5 range carried by the low
 * three bits of a tag. {@code I64} and {@code FIXED32} are the 8-byte and 4-byte fixed types.
 * {@code START_GROUP} opens a proto2 group or an editions {@code DELIMITED} message, and {@code
 * END_GROUP} closes it; a captured group has the type {@code START_GROUP}.
 *
 * <p>{@code wireType} is the on-wire code ({@code tag & 0x7}); {@code fieldNumber} is {@code tag
 * >>> 3}. This mirrors {@code com.google.protobuf.WireFormat}'s tag packing so a captured field
 * re-emits the exact same tag.
 */
public enum WireType {

  /** Varint value: int32, uint32, int64, uint64, sint{32,64}, bool, enum. */
  VARINT(0),

  /** 8 fixed bytes: double, fixed64, sfixed64. */
  I64(1),

  /** Length-prefixed bytes: string, bytes, embedded messages, packed repeated. */
  LENGTH_DELIMITED(2),

  /** Opening tag of a group (proto3 never emits this). */
  START_GROUP(3),

  /** Closing tag of a group (proto3 never emits this). */
  END_GROUP(4),

  /** 4 fixed bytes: float, fixed32, sfixed32. */
  FIXED32(5);

  private final int code;

  WireType(int code) {
    this.code = code;
  }

  /** The on-wire low bits of a tag for this type. */
  public int code() {
    return code;
  }

  /** The wire type encoded in a tag's low three bits. */
  public static WireType fromCode(int code) {
    return switch (code) {
      case 0 -> VARINT;
      case 1 -> I64;
      case 2 -> LENGTH_DELIMITED;
      case 3 -> START_GROUP;
      case 4 -> END_GROUP;
      case 5 -> FIXED32;
      default -> throw new IllegalArgumentException("unknown wire type code: " + code);
    };
  }

  /** The wire type packed in a tag, {@code tag & 0x7}. */
  public static WireType fromTag(int tag) {
    return fromCode(tag & 0x7);
  }

  /** Re-pack a field number and this wire type into a tag, {@code (n << 3) | code}. */
  public int tagFor(int fieldNumber) {
    return (fieldNumber << 3) | code;
  }
}
