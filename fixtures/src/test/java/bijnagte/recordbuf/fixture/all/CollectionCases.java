package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Lists;
import bijnagte.recordbuf.fixture.all.rec.MapKeys;
import bijnagte.recordbuf.fixture.all.rec.Maps;
import bijnagte.recordbuf.fixture.all.rec.Nesting;
import bijnagte.recordbuf.fixture.all.rec.Node;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.Ping;
import bijnagte.recordbuf.fixture.all.rec.Pong;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of the all-cases collection theme: {@link Lists} (packed numeric lists and the
 * unpacked repeated string and bytes), {@link Nesting} (a singular and a repeated message), {@link
 * Maps} and {@link MapKeys} (every key type and every value kind) and the recursive {@link Node}.
 * They replace the families {@code packed}, {@code repeated}, {@code message}, {@code map}, {@code
 * mapvalues}, {@code interopmapvalues}, {@code avromapvalues}, {@code interopbytes} and {@code
 * avrorecursive}, with the same values.
 */
public final class CollectionCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-collections";

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "lists-populated", listsPopulated())),
        build(jacksonLossless(FAMILY, "lists-all-empty", Lists.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "lists-empty-bytes-element-only",
                Lists.builder().blobs(List.of(Bytes.of(new byte[] {}))).build())),
        build(
            jacksonLossless(
                FAMILY,
                "lists-high-bit-bytes",
                Lists.builder()
                    .blobs(
                        List.of(
                            Bytes.of(new byte[] {0x00, 0x7F, (byte) 0xFF, 0x01}),
                            Bytes.of(
                                new byte[] {
                                  (byte) 0x80,
                                  (byte) 0x81,
                                  (byte) 0x88,
                                  (byte) 0x90,
                                  (byte) 0xA0,
                                  (byte) 0xC0,
                                  (byte) 0xE0,
                                  (byte) 0xFF
                                })))
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "nesting-populated",
                Nesting.builder()
                    .single(part(7, "seven"))
                    .items(List.of(part(1, "one"), part(2, "two")))
                    .build())),
        build(jacksonLossless(FAMILY, "nesting-all-default", Nesting.builder().build())),
        build(
            jacksonLossless(
                FAMILY, "nesting-single-only", Nesting.builder().single(part(7, "seven")).build())),
        build(
            jacksonLossless(
                FAMILY,
                "nesting-items-only",
                Nesting.builder().items(List.of(part(1, "one"))).build())),
        build(
            jacksonLossless(
                FAMILY,
                "nesting-single-default-part",
                Nesting.builder().single(Part.builder().build()).build())),
        build(
            jacksonLossless(
                FAMILY,
                "nesting-items-with-default-element",
                Nesting.builder().items(List.of(Part.builder().build(), part(2, "two"))).build())),
        build(jacksonLossless(FAMILY, "maps-populated", mapsPopulated())),
        build(jacksonLossless(FAMILY, "maps-all-empty", Maps.builder().build())),
        build(jacksonLossless(FAMILY, "maps-default-entries", mapsDefaultEntries())),
        build(jacksonLossless(FAMILY, "map-keys-all-key-types", allKeyTypes())),
        build(jacksonLossless(FAMILY, "map-keys-extreme-keys", extremeKeys())),
        build(jacksonLossless(FAMILY, "node-chain", nodeChain())),
        build(jacksonLossless(FAMILY, "node-all-default", Node.builder().build())));
  }

  /** A non-empty list for every field, negative for the signed families. */
  public static Lists listsPopulated() {
    return Lists.builder()
        .i32s(List.of(1, -2, Integer.MAX_VALUE, 0))
        .i64s(List.of(1L, -2L, 1_000_000L))
        .f32s(List.of(7, -7, 0))
        .f64s(List.of(7L, -7L, 1_000_000L))
        .flts(List.of(1.5f, -2.5f, 0f))
        .dbls(List.of(1.25, -3.75, 0.0))
        .s32s(List.of(1, -5, 100))
        .s64s(List.of(1L, -7L, 1_000L))
        .u32s(List.of(1, 42, 1_000))
        .u64s(List.of(1L, 12_345L, 9_000_000_000L))
        .texts(List.of("one", "", "dré", "x".repeat(200)))
        .blobs(
            List.of(
                Bytes.of(new byte[] {1, 2, 3}),
                Bytes.of(new byte[0]),
                Bytes.of(new byte[] {(byte) 0xff, 0, (byte) 0x80})))
        .build();
  }

  private static Part part(int id, String name) {
    return Part.builder().id(id).name(name).build();
  }

  /** Every map populated, two entries each, in the order the maps are written. */
  public static Maps mapsPopulated() {
    return Maps.builder()
        .byName(ordered("x", 1, "k", -2, "z", 7))
        .byNumber(ordered(1, "one", 2, "two"))
        .flags(ordered("on", true, "off", false))
        .blobs(ordered("y", Bytes.of(new byte[] {1, 2, 3}), "x", Bytes.of(new byte[] {9})))
        .nested(
            ordered(
                "y",
                Maps.Nested.builder().a(7).label("seven").build(),
                "x",
                Maps.Nested.builder().a(-1).build()))
        .colors(ordered("y", Maps.Color.BLUE, "x", Maps.Color.GREEN))
        .nestedByNumber(
            ordered(
                20,
                Maps.Nested.builder().label("twenty").build(),
                3,
                Maps.Nested.builder().a(3).build()))
        .build();
  }

  /** One entry per map, key and value at their defaults. */
  public static Maps mapsDefaultEntries() {
    return Maps.builder()
        .byName(ordered("", 0))
        .byNumber(ordered(0, ""))
        .flags(ordered("", false))
        .blobs(ordered("k", Bytes.empty()))
        .nested(ordered("k", Maps.Nested.builder().build()))
        .colors(ordered("k", Maps.Color.RED))
        .nestedByNumber(ordered(0, Maps.Nested.builder().build()))
        .build();
  }

  /** Two entries for every key type. */
  public static MapKeys allKeyTypes() {
    return MapKeys.builder()
        .i64(ordered(20L, "twenty", -10L, "minus ten"))
        .u32(ordered(30, "thirty", 3, "three"))
        .u64(ordered(40L, "forty", 4L, "four"))
        .s32(ordered(50, "fifty", -5, "minus five"))
        .s64(ordered(60L, "sixty", -6L, "minus six"))
        .f32(ordered(70, "seventy", 7, "seven"))
        .f64(ordered(80L, "eighty", 8L, "eight"))
        .sf32(ordered(90, "ninety", -9, "minus nine"))
        .sf64(ordered(100L, "hundred", -1L, "minus one"))
        .flag(ordered(true, "yes", false, "no"))
        .build();
  }

  /** The extreme key of every integral key type. */
  public static MapKeys extremeKeys() {
    return MapKeys.builder()
        .i64(ordered(Long.MAX_VALUE, "max", Long.MIN_VALUE, "min"))
        .u32(ordered(Integer.MAX_VALUE, "max", 0, "zero"))
        .u64(ordered(Long.MAX_VALUE, "max", 0L, "zero"))
        .s32(ordered(Integer.MAX_VALUE, "max", Integer.MIN_VALUE, "min"))
        .s64(ordered(Long.MAX_VALUE, "max", Long.MIN_VALUE, "min"))
        .f32(ordered(Integer.MAX_VALUE, "max", 0, "zero"))
        .f64(ordered(Long.MAX_VALUE, "max", 0L, "zero"))
        .sf32(ordered(Integer.MAX_VALUE, "max", Integer.MIN_VALUE, "min"))
        .sf64(ordered(Long.MAX_VALUE, "max", Long.MIN_VALUE, "min"))
        .build();
  }

  /** A finite recursive value: a self-reference chain, a Ping/Pong cycle and a repeated child. */
  public static Node nodeChain() {
    Node leaf = Node.builder().label("leaf").ping(Ping.builder().n(3).build()).build();
    Node mid = Node.builder().label("mid").child(leaf).ping(Ping.builder().n(2).build()).build();
    Node kid = Node.builder().label("kid").ping(Ping.builder().n(5).build()).build();
    Ping innermost = Ping.builder().n(4).build();
    Pong middle = Pong.builder().s("b").ping(innermost).build();
    return Node.builder()
        .label("root")
        .child(mid)
        .ping(Ping.builder().n(1).pong(middle).build())
        .kids(List.of(kid))
        .build();
  }

  private static <K, V> Map<K, V> ordered(K key1, V value1) {
    Map<K, V> map = new LinkedHashMap<>();
    map.put(key1, value1);
    return map;
  }

  private static <K, V> Map<K, V> ordered(K key1, V value1, K key2, V value2) {
    Map<K, V> map = ordered(key1, value1);
    map.put(key2, value2);
    return map;
  }

  private static <K, V> Map<K, V> ordered(K key1, V value1, K key2, V value2, K key3, V value3) {
    Map<K, V> map = ordered(key1, value1, key2, value2);
    map.put(key3, value3);
    return map;
  }
}
