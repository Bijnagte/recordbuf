package bijnagte.recordbuf.plugin.avro;

import java.util.ArrayList;
import java.util.List;

/**
 * The shapes the Avro wrapper tests cover, as proto text and one or more sample values per root
 * message in proto text format.
 */
final class WrapperShapes {

  /** The proto package of the shapes. */
  static final String PACKAGE = "wrapfx";

  /**
   * One sample of a root message: its name and the value in proto text format. A sample that is not
   * {@code exact} reads back as a record that differs from the original in a way native mode has
   * too: a singular enum without presence that is absent reads back as its first constant. A sample
   * that does not {@code reorder} cannot be read under a writer schema with its fields in another
   * order, because its message contains itself.
   */
  record Sample(String root, String name, String text, boolean exact, boolean reorder) {

    Sample(String root, String name, String text) {
      this(root, name, text, true, true);
    }

    @Override
    public String toString() {
      return root + "/" + name;
    }
  }

  /** The package of the message two oneof cases share, so neither case is an identity subtype. */
  static final String FAR_PACKAGE = "wrapfar";

  /** The message the {@code Duo} oneofs hold in two cases. */
  static String farProto() {
    return "message Far { string label = 1; int64 n = 2; }";
  }

  /** The package of the {@code WktOneof} shape: its shared oneof wrapper is defined by it alone. */
  static final String WKT_PACKAGE = PACKAGE + ".wkt";

  /** The package of the {@code Dynamic} shape: its shared oneof wrapper lists the envelope. */
  static final String DYNAMIC_PACKAGE = PACKAGE + ".dyn";

  /** The number of fields of the {@code Wide} message. */
  static final int WIDE_FIELDS = 130;

  private WrapperShapes() {}

  /** The shapes file, with the {@code Wide} message generated. */
  static String proto() {
    StringBuilder wide = new StringBuilder("message Wide {\n");
    for (int i = 0; i < WIDE_FIELDS; i++) {
      String type =
          switch (i % 5) {
            case 0 -> "int32";
            case 1 -> "string";
            case 2 -> "optional int64";
            case 3 -> "repeated string";
            default -> "bool";
          };
      wide.append("  ")
          .append(type)
          .append(" a_rather_long_descriptive_wide_field_name_number_")
          .append(i)
          .append(" = ")
          .append(i + 1)
          .append(";\n");
    }
    wide.append("}\n");
    return """
    enum Color { RED = 0; GREEN = 1; BLUE = 2; }
    message Inner { string label = 1; int64 n = 2; }
    message Other { string note = 1; }
    message Scalars {
      int32 i32 = 1; int64 i64 = 2; uint32 u32 = 3; uint64 u64 = 4; sint32 s32 = 5;
      sint64 s64 = 6; fixed32 f32 = 7; fixed64 f64 = 8; sfixed32 sf32 = 9; sfixed64 sf64 = 10;
      float fl = 11; double db = 12; bool flag = 13; string text = 14; bytes data = 15;
    }
    message Optionals {
      optional int32 i = 1; optional int64 l = 2; optional uint64 u = 3; optional float f = 4;
      optional double d = 5; optional bool b = 6; optional string s = 7;
      optional Color c = 9; optional uint32 w = 10;
    }
    message Repeats {
      repeated int32 ints = 1; repeated int64 longs = 2; repeated string strings = 3;
      repeated bytes blobs = 4; repeated Color colors = 5; repeated double doubles = 6;
      repeated bool flags = 7; repeated Inner items = 8; repeated float floats = 9;
    }
    message Outer { Inner inner = 1; repeated Inner items = 2; Color color = 3; Scalars scalars = 4; }
    message Maps {
      map<string, string> names = 1; map<string, int32> counts = 2; map<int32, string> by_id = 3;
      map<int64, bytes> blobs = 4; map<bool, string> flags = 5; map<string, Inner> inners = 6;
      map<int32, Inner> inners_by_id = 7; map<string, Color> colors = 8;
      map<uint64, double> ratios = 9; map<string, bytes> raw = 10; map<sint32, Color> palette = 11;
    }
    message Chain { string name = 1; Chain next = 2; }
    message Wkts {
      google.protobuf.Timestamp at = 1; google.protobuf.Duration span = 2;
      google.protobuf.Empty nothing = 3; google.protobuf.FieldMask mask = 4;
      google.protobuf.Int32Value i32 = 5; google.protobuf.UInt32Value u32 = 6;
      google.protobuf.Int64Value i64 = 7; google.protobuf.UInt64Value u64 = 8;
      google.protobuf.FloatValue fl = 9; google.protobuf.DoubleValue db = 10;
      google.protobuf.BoolValue flag = 11; google.protobuf.StringValue text = 12;
      google.protobuf.BytesValue data = 13;
      repeated google.protobuf.Timestamp ats = 14; repeated google.protobuf.Duration spans = 15;
      repeated google.protobuf.FieldMask masks = 16; repeated google.protobuf.StringValue texts = 17;
      repeated google.protobuf.Int32Value ints = 18; repeated google.protobuf.Empty nothings = 19;
      repeated google.protobuf.BytesValue blobs = 20;
    }
    message ScalarOneof {
      oneof pick {
        string name = 1; int32 id = 2; int64 big = 3; bool flag = 4; double ratio = 5;
        bytes data = 6; Color color = 7; float f = 8; uint64 u = 10;
      }
      string tail = 9;
    }
    message MessageOneof { oneof pick { Inner inner = 1; Other other = 2; } }
    message MixedOneof { oneof pick { Inner inner = 1; string name = 2; Color color = 3; } }
    message Duo { oneof pair { wrapfar.Far left = 1; wrapfar.Far right = 2; } }
    message DuoMixed {
      oneof pair {
            wrapfar.Far left = 1; wrapfar.Far right = 2; string name = 3; google.protobuf.Duration span = 4;
          }
      oneof extra { string note = 5; int32 count = 6; }
    }
    message Formats {
      string id = 1 [java_type = "java.util.UUID"];
      string day = 2 [java_type = "java.time.LocalDate"];
      string at = 3 [java_type = "java.time.Instant"];
      string time = 4 [java_type = "java.time.LocalTime"];
      string moment = 5 [java_type = "java.time.LocalDateTime"];
      string link = 6 [java_type = "java.net.URI"];
      repeated string ids = 7 [java_type = "java.util.UUID"];
      oneof pick { string uid = 8 [java_type = "java.util.UUID"]; string other = 9; }
    }
    message Unknowns { string known = 1; }
    """
        + wide;
  }

  /** The proto package a root message is declared in. */
  static String packageOf(String root) {
    return switch (root) {
      case "WktOneof" -> WKT_PACKAGE;
      case "Dynamic" -> DYNAMIC_PACKAGE;
      default -> PACKAGE;
    };
  }

  /** The {@code WktOneof} file: a shared oneof wrapper with the Duration and Empty branches. */
  static String wktProto() {
    return """
    message WktOneof {
      oneof pick {
        google.protobuf.Timestamp at = 1; google.protobuf.Duration span = 2;
        google.protobuf.Empty nothing = 3; google.protobuf.FieldMask mask = 4;
        google.protobuf.StringValue text = 5; google.protobuf.BytesValue blob = 6;
        google.protobuf.Int64Value l = 7; google.protobuf.UInt32Value u = 8;
        google.protobuf.BoolValue b = 9; google.protobuf.FloatValue f = 10;
        google.protobuf.DoubleValue d = 11; google.protobuf.Int32Value i = 12;
        google.protobuf.UInt64Value ul = 13;
      }
    }
    """;
  }

  /** The {@code Dynamic} file: a shared oneof wrapper with the envelope branch. */
  static String dynamicProto() {
    return """
    message Dynamic {
      google.protobuf.Struct meta = 1; google.protobuf.Value val = 2;
      google.protobuf.ListValue list = 3; google.protobuf.Any any = 4;
      repeated google.protobuf.Struct metas = 5;
      oneof pick { google.protobuf.Struct s = 6; int32 n = 7; }
    }
    """;
  }

  /** The samples of every root message. */
  @SuppressWarnings("StringSplitter") // the pick names are plain
  static List<Sample> samples() {
    List<Sample> out = new ArrayList<>();
    out.add(
        new Sample(
            "Scalars",
            "full",
            """
            i32: -7 i64: -9000000000 u32: 4000000000 u64: 18446744073709551615 s32: -3 s64: -4
            f32: 5 f64: 6 sf32: -8 sf64: -9 fl: 1.5 db: -2.25 flag: true text: "héllo" data: "\\000\\377x"
            """));
    out.add(new Sample("Scalars", "empty", ""));
    out.add(
        new Sample(
            "Optionals",
            "full",
            """
            i: 0 l: -5 u: 18446744073709551615 f: 0.5 d: 9.75 b: false s: "" c: GREEN w: 3000000000
            """));
    out.add(new Sample("Optionals", "partial", "i: 4 s: \"x\" c: RED"));
    out.add(new Sample("Optionals", "empty", ""));
    out.add(
        new Sample(
            "Repeats",
            "full",
            """
            ints: [1, -2, 3] longs: [4, 5] strings: ["a", "bé"] blobs: ["\\001", ""] colors: [GREEN, BLUE, RED]
            doubles: [1.25, -0.5] flags: [true, false, true] floats: [2.5]
            items { label: "x" n: 1 } items { label: "y" n: 2 }
            """));
    out.add(new Sample("Repeats", "empty", ""));
    out.add(
        new Sample(
            "Outer",
            "full",
            """
            inner { label: "in" n: 9 } items { label: "a" } items { n: 3 } color: BLUE
            scalars { i32: 1 text: "t" }
            """));
    out.add(new Sample("Outer", "empty", "", false, true));
    out.add(new Sample("Outer", "emptyInner", "inner {}", false, true));
    out.add(
        new Sample(
            "Maps",
            "full",
            """
            names { key: "k1" value: "v1" } names { key: "k2" value: "v2" }
            counts { key: "a" value: 1 } counts { key: "b" value: -2 }
            by_id { key: 5 value: "five" } by_id { key: -1 value: "neg" }
            blobs { key: 9 value: "\\001\\002" } flags { key: true value: "yes" } flags { key: false value: "no" }
            inners { key: "x" value { label: "lx" n: 1 } } inners_by_id { key: 2 value { label: "two" } }
            colors { key: "c" value: BLUE } ratios { key: 18446744073709551615 value: 0.5 }
            raw { key: "r" value: "zz" } palette { key: -4 value: GREEN }
            """));
    out.add(new Sample("Maps", "single", "names { key: \"only\" value: \"one\" }"));
    out.add(new Sample("Maps", "empty", ""));
    out.add(
        new Sample(
            "Chain",
            "depth3",
            "name: \"a\" next { name: \"b\" next { name: \"c\" next { name: \"d\" } } }",
            true,
            false));
    out.add(new Sample("Chain", "empty", "", true, false));
    out.add(
        new Sample(
            "Wkts",
            "full",
            """
            at { seconds: 1700000000 nanos: 123456000 } span { seconds: -2 nanos: -500000000 }
            nothing {} mask { paths: "a.b" paths: "c" }
            i32 { value: -1 } u32 { value: 5 } i64 { value: 6 } u64 { value: 7 } fl { value: 1.5 }
            db { value: 2.5 } flag { value: true } text { value: "s" } data { value: "\\001" }
            ats { seconds: 1 } ats { seconds: -1 nanos: 999999000 } spans { seconds: 3 } spans { seconds: 1 nanos: 5 }
            masks { paths: "x" } masks {} texts { value: "p" } texts { value: "" } ints { value: 0 }
            nothings {} blobs { value: "q" }
            """));
    out.add(new Sample("Wkts", "defaults", "i32 {} text {} flag {} mask {} span {}"));
    out.add(new Sample("Wkts", "empty", ""));
    for (String pick :
        List.of(
            "name: \"n\"",
            "id: 12",
            "big: -9000000000",
            "flag: true",
            "ratio: 0.125",
            "data: \"\\001\\002\"",
            "color: BLUE",
            "f: 3.5",
            "u: 18446744073709551615")) {
      out.add(new Sample("ScalarOneof", pick.split(":")[0], pick + " tail: \"t\""));
    }
    out.add(new Sample("ScalarOneof", "none", "tail: \"only\""));
    out.add(new Sample("MessageOneof", "inner", "inner { label: \"l\" n: 4 }"));
    out.add(new Sample("MessageOneof", "other", "other { note: \"o\" }"));
    out.add(new Sample("MessageOneof", "none", ""));
    out.add(new Sample("MixedOneof", "inner", "inner { label: \"l\" }"));
    out.add(new Sample("MixedOneof", "name", "name: \"nm\""));
    out.add(new Sample("MixedOneof", "color", "color: GREEN"));
    out.add(new Sample("MixedOneof", "none", ""));
    for (String pick :
        List.of(
            "at { seconds: 1700000000 nanos: 7000 }",
            "span { seconds: -1 nanos: -500000000 }",
            "nothing {}",
            "mask { paths: \"a\" paths: \"b\" }",
            "mask {}",
            "text { value: \"t\" }",
            "blob { value: \"b\" }",
            "l { value: -5 }",
            "u { value: 4000000000 }",
            "b { value: true }",
            "f { value: 1.5 }",
            "d { value: 2.5 }",
            "i { value: -3 }",
            "ul { value: 18446744073709551615 }")) {
      out.add(new Sample("WktOneof", pick.split(" ")[0], pick));
    }
    out.add(new Sample("WktOneof", "none", ""));
    out.add(new Sample("Duo", "left", "left { label: \"L\" n: 1 }"));
    out.add(new Sample("Duo", "right", "right { label: \"R\" n: 2 }"));
    out.add(new Sample("Duo", "none", ""));
    out.add(new Sample("DuoMixed", "left", "left { label: \"L\" } note: \"x\""));
    out.add(new Sample("DuoMixed", "right", "right { label: \"R\" } count: 5"));
    out.add(new Sample("DuoMixed", "name", "name: \"n\""));
    out.add(new Sample("DuoMixed", "span", "span { seconds: 2 nanos: 3 }"));
    out.add(new Sample("DuoMixed", "none", ""));
    out.add(
        new Sample(
            "Dynamic",
            "full",
            """
            meta { fields { key: "a" value { string_value: "x" } } fields { key: "n" value { number_value: 1.5 } } }
            val { list_value { values { bool_value: true } values { null_value: NULL_VALUE } } }
            list { values { string_value: "q" } } any { type_url: "type.googleapis.com/wrapfx.Inner" value: "\\n\\001a" }
            metas { fields { key: "m" value { bool_value: false } } } s { fields { key: "s" value { string_value: "y" } } }
            """));
    out.add(new Sample("Dynamic", "number", "n: 4 val { number_value: 2 }"));
    out.add(new Sample("Dynamic", "empty", ""));
    out.add(
        new Sample(
            "Formats",
            "full",
            """
            id: "123e4567-e89b-12d3-a456-426614174000" day: "2024-02-29" at: "2024-01-02T03:04:05.123456Z"
            time: "03:04:05.123456" moment: "2024-01-02T03:04:05.123456" link: "https://example.com/a"
            ids: "123e4567-e89b-12d3-a456-426614174001" ids: "123e4567-e89b-12d3-a456-426614174002"
            uid: "123e4567-e89b-12d3-a456-426614174003"
            """));
    out.add(new Sample("Formats", "other", "other: \"plain\""));
    out.add(new Sample("Formats", "empty", ""));
    out.add(new Sample("Unknowns", "known", "known: \"k\""));
    out.add(new Sample("Wide", "empty", ""));
    out.add(new Sample("Wide", "full", wideSample()));
    return out;
  }

  private static String wideSample() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < WIDE_FIELDS; i++) {
      String name = "a_rather_long_descriptive_wide_field_name_number_" + i;
      switch (i % 5) {
        case 0 -> text.append(name).append(": ").append(i + 1).append(' ');
        case 1 -> text.append(name).append(": \"s").append(i).append("\" ");
        case 2 -> text.append(name).append(": ").append(-i).append(' ');
        case 3 -> text.append(name).append(": [\"r").append(i).append("\", \"q\"] ");
        default -> text.append(name).append(": true ");
      }
    }
    return text.toString();
  }

  /** The names of the root messages with at least one sample. */
  static List<String> roots() {
    return samples().stream().map(Sample::root).distinct().toList();
  }
}
