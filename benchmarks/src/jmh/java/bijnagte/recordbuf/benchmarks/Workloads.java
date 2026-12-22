package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchConfig;
import bijnagte.recordbuf.benchmarks.rec.BenchEvent;
import bijnagte.recordbuf.benchmarks.rec.BenchOrder;
import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * The order, event and config workloads at both sizes, shared by both benchmark modules. Each
 * record is converted from a protobuf-java message, so its maps iterate in the order the generated
 * converters produce and every compared path can write the same bytes.
 */
final class Workloads {

  static final String SMALL = "small";
  static final String LARGE = "large";

  /* Protobuf wire sizes, asserted by the protobuf benchmarks and read by run_benchmarks.py. */
  static final int ORDER_SMALL_PROTO_BYTES = 228;
  static final int ORDER_LARGE_PROTO_BYTES = 5152;
  static final int EVENT_SMALL_PROTO_BYTES = 101;
  static final int EVENT_LARGE_PROTO_BYTES = 3754;
  static final int CONFIG_SMALL_PROTO_BYTES = 132;
  static final int CONFIG_LARGE_PROTO_BYTES = 19702;

  static final String ORDER_SMALL =
      "232:571570b26537dcc6fc73228eb020b5bc3e4e90cbea7a9c88602b7ed98e3606af";
  static final String ORDER_LARGE =
      "4611:519887451f1936dc1dbda33ad799feab154c6a3808ebd1cc7ec8e97b88186cb1";
  static final String EVENT_SMALL =
      "116:6e5a0e11612d0aad9dcf12386cf1d092577210a84c80bcb764d8b29de43751d3";
  static final String EVENT_LARGE =
      "3376:b026770ce0c9a2520ea6495be6634a05c0e819b123005990260c2f7dd8ce8897";
  static final String CONFIG_SMALL =
      "202:1e3dba3b6a7a69cf05669b06d29ba60bf8f4ec1992d63430656f3a9124ae36bd";
  static final String CONFIG_LARGE =
      "30950:b93a5dd8327f0598c537d143428d9f928729d0ae0aa8dd07a439ed0f9b1804e1";

  private Workloads() {}

  /**
   * Fails unless the datum is the expected one, given as {@code length:sha256}. Both benchmark
   * modules check their paths against it.
   */
  static void checkDatum(byte[] datum, String expected) {
    try {
      String actual =
          datum.length
              + ":"
              + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datum));
      if (!actual.equals(expected)) {
        throw new IllegalStateException("datum is " + actual + ", expected " + expected);
      }
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static BenchOrder order(String size) {
    boolean large = large(size);
    var order =
        bijnagte.recordbuf.benchmarks.BenchOrder.newBuilder()
            .setId(100_042)
            .setNumber("SO-2026-100042")
            .setStatus(bijnagte.recordbuf.benchmarks.BenchOrderStatus.BENCH_ORDER_STATUS_PLACED)
            .setCustomer(
                bijnagte.recordbuf.benchmarks.BenchCustomer.newBuilder()
                    .setId(7)
                    .setName("Ada Lovelace")
                    .setEmail("ada@example.com")
                    .setAddress(address("12 Analytical Way")))
            .setCreatedAt(time(1_790_000_000L))
            .setUpdatedAt(time(1_790_000_600L))
            .setCurrency("USD")
            .setSubtotalCents(12_500)
            .setTaxCents(1_031)
            .setShippingCents(599)
            .setTotalCents(14_130)
            .setPaid(true)
            .setChannel("web");
    for (int i = 0; i < (large ? 100 : 1); i++) {
      order.addLines(
          bijnagte.recordbuf.benchmarks.BenchLine.newBuilder()
              .setSku("SKU-" + (10_000 + i))
              .setDescription("Line item number " + i)
              .setQuantity(1 + i % 4)
              .setUnitPriceCents(1_250 + i));
    }
    for (int i = 0; i < (large ? 30 : 2); i++) {
      order.putMetadata("key-" + i, "value-" + i);
    }
    if (large) {
      order
          .setDiscountRate(0.05)
          .setNote("Leave the parcel with the front desk. ".repeat(10))
          .setShippingAddress(address("99 Difference Engine Road"));
      for (int i = 0; i < 10; i++) {
        order.addTags("tag-" + i);
      }
    }
    return BenchOrder.Interop.from(order.build());
  }

  static BenchEvent event(String size) {
    boolean large = large(size);
    var event =
        bijnagte.recordbuf.benchmarks.BenchEvent.newBuilder()
            .setEventId(new UUID(0x1234_5678L, 0x9abc_def0L).toString())
            .setAt(time(1_790_000_000L))
            .setType(bijnagte.recordbuf.benchmarks.BenchEventType.BENCH_EVENT_TYPE_UPDATED)
            .setSource("orders");
    if (large) {
      var changes = bijnagte.recordbuf.benchmarks.BenchChangeSet.newBuilder();
      for (int i = 0; i < 60; i++) {
        changes.addChanges(
            bijnagte.recordbuf.benchmarks.BenchChange.newBuilder()
                .setField("field_" + i)
                .setBefore("previous value " + i)
                .setAfter("updated value " + i));
      }
      event.setChangeSet(changes);
    } else {
      event.setRaw(ByteString.copyFromUtf8("ok"));
    }
    for (int i = 0; i < (large ? 40 : 2); i++) {
      event.putTags("tag-" + i, "value-" + i);
    }
    return BenchEvent.Interop.from(event.build());
  }

  static BenchConfig config(String size) {
    boolean large = large(size);
    return BenchConfig.Interop.from(node("root", large ? 3 : 1, large ? 4 : 1, large ? 8 : 2));
  }

  private static bijnagte.recordbuf.benchmarks.BenchConfig node(
      String name, int depth, int children, int settings) {
    var node = bijnagte.recordbuf.benchmarks.BenchConfig.newBuilder().setName(name);
    for (int i = 0; i < settings; i++) {
      node.putSettings(
          "setting-" + i,
          bijnagte.recordbuf.benchmarks.BenchSetting.newBuilder()
              .setKind(bijnagte.recordbuf.benchmarks.BenchValueKind.BENCH_VALUE_KIND_STRING)
              .setValue("value-" + i)
              .build());
    }
    if (depth > 0) {
      for (int i = 0; i < children; i++) {
        String child = "child-" + i;
        node.putChildren(child, node(child, depth - 1, children, settings));
      }
    }
    return node.build();
  }

  private static bijnagte.recordbuf.benchmarks.BenchAddress address(String street) {
    return bijnagte.recordbuf.benchmarks.BenchAddress.newBuilder()
        .setStreet(street)
        .setCity("London")
        .setRegion("LDN")
        .setPostalCode("N1 9GU")
        .setCountry("GB")
        .build();
  }

  private static Timestamp time(long seconds) {
    return Timestamp.newBuilder().setSeconds(seconds).setNanos(123_000_000).build();
  }

  private static boolean large(String size) {
    return switch (size) {
      case SMALL -> false;
      case LARGE -> true;
      default -> throw new IllegalArgumentException(size);
    };
  }
}
