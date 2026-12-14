package bijnagte.recordbuf.avro.wrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** The wrapper lifecycle: holding, building, the default record, and Avro's reuse behaviour. */
class RecordWrapperTest {

  private static final Point POINT = new Point(7, List.of("a", "b"), "origin");

  @Test
  void aWrapperThatWasNeverPopulatedHoldsTheDefaultRecord() {
    PointWrapper wrapper = new PointWrapper();
    assertEquals(Point.DEFAULT, wrapper.record());
    assertSame(wrapper.record(), wrapper.record());
  }

  @Test
  void aWrapperOfARecordHoldsThatRecord() {
    assertSame(POINT, PointWrapper.of(POINT).record());
  }

  @Test
  void putBuildsTheRecordOnceOnDemand() {
    PointWrapper wrapper = new PointWrapper();
    wrapper.put(0, 5);
    wrapper.put(2, "p");
    Point built = wrapper.record();
    assertEquals(new Point(5, List.of(), "p"), built);
    assertSame(built, wrapper.record());
  }

  @Test
  void putOnAHoldingWrapperKeepsTheFieldsItDoesNotSet() {
    PointWrapper wrapper = PointWrapper.of(POINT);
    wrapper.put(0, 9);
    assertEquals(new Point(9, List.of("a", "b"), "origin"), wrapper.record());
  }

  @Test
  void getReadsTheInProgressBuilderState() {
    PointWrapper wrapper = PointWrapper.of(POINT);
    wrapper.put(0, 11);
    assertEquals(11, wrapper.get(0));
    assertEquals("origin", wrapper.get(2));
    wrapper.put(2, null);
    assertNull(wrapper.get(2));
  }

  @Test
  void getHandsOutACopyOfTheCollectionTheRecordOwns() {
    PointWrapper wrapper = PointWrapper.of(POINT);
    Object handed = wrapper.get(1);
    assertTrue(handed instanceof GenericData.Array);
    ((Collection<?>) Objects.requireNonNull(handed)).clear();
    assertEquals(List.of("a", "b"), wrapper.record().tags());
    assertNotSame(handed, wrapper.get(1));
  }

  @Test
  void getAndPutByNameGoThroughTheIndexedAccessors() {
    PointWrapper wrapper = new PointWrapper();
    wrapper.put("x", 3);
    assertEquals(3, wrapper.get("x"));
  }

  @Test
  void equalsAndHashCodeDelegateToTheRecord() {
    PointWrapper first = PointWrapper.of(POINT);
    PointWrapper second = new PointWrapper();
    second.put(0, 7);
    second.put(1, List.of("a", "b"));
    second.put(2, "origin");
    assertEquals(first, second);
    assertEquals(POINT.hashCode(), first.hashCode());
    assertEquals(first.hashCode(), second.hashCode());
    assertNotEquals(first, new PointWrapper());
    assertNotEquals(first, POINT);
    assertEquals(first, first);
  }

  private static void assertReuseOverwritesAndLeavesTheOldRecordUntouched(SpecificData model)
      throws IOException {
    Point old = new Point(1, List.of("old"), "old");
    PointWrapper reuse = PointWrapper.of(old);
    byte[] bytes = write(new SpecificDatumWriter<>(PointWrapper.SCHEMA, new SpecificData()), POINT);
    PointWrapper read =
        new SpecificDatumReader<PointWrapper>(PointWrapper.SCHEMA, PointWrapper.SCHEMA, model)
            .read(reuse, DecoderFactory.get().binaryDecoder(bytes, null));
    assertSame(reuse, read);
    assertEquals(POINT, reuse.record());
    assertEquals(new Point(1, List.of("old"), "old"), old);
  }

  @Test
  void aReusedWrapperIsFullyOverwrittenOnTheFastReaderPathAndTheOldRecordIsUntouched()
      throws IOException {
    // A plain SpecificData is served by Avro's fast reader, which gets, then puts, each field.
    assertReuseOverwritesAndLeavesTheOldRecordUntouched(new SpecificData());
  }

  @Test
  void aReusedWrapperIsFullyOverwrittenOnTheGenericReaderPathAndTheOldRecordIsUntouched()
      throws IOException {
    // With the fast reader off, the reader gets each field, clears a collection it received, and
    // puts.
    SpecificData model = new SpecificData();
    model.setFastReaderEnabled(false);
    assertReuseOverwritesAndLeavesTheOldRecordUntouched(model);
  }

  @Test
  void customCodersAndTheIndexedPathWriteTheSameBytes() throws IOException {
    PointWrapper wrapper = PointWrapper.of(POINT);
    byte[] custom =
        write(new SpecificDatumWriter<>(PointWrapper.SCHEMA, PointWrapper.MODEL), wrapper);
    byte[] indexed =
        write(new SpecificDatumWriter<>(PointWrapper.SCHEMA, new SpecificData()), wrapper);
    GenericData.Record generic = new GenericData.Record(PointWrapper.SCHEMA);
    generic.put("x", 7);
    GenericData.Array<String> tags =
        new GenericData.Array<>(2, PointWrapper.SCHEMA.getField("tags").schema());
    tags.add("a");
    tags.add("b");
    generic.put("tags", tags);
    generic.put("label", "origin");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    new GenericDatumWriter<Object>(PointWrapper.SCHEMA).write(generic, encoder);
    encoder.flush();
    assertArrayEquals(out.toByteArray(), custom);
    assertArrayEquals(out.toByteArray(), indexed);
  }

  @Test
  void customDecodeReadsInOrderAndInAWritersOrder() throws IOException {
    byte[] bytes =
        write(
            new SpecificDatumWriter<>(PointWrapper.SCHEMA, PointWrapper.MODEL),
            PointWrapper.of(POINT));
    SpecificDatumReader<PointWrapper> sameOrder =
        new SpecificDatumReader<>(PointWrapper.SCHEMA, PointWrapper.SCHEMA, PointWrapper.MODEL);
    assertEquals(
        POINT, sameOrder.read(null, DecoderFactory.get().binaryDecoder(bytes, null)).record());

    Schema reordered =
        new Schema.Parser()
            .parse(
                "{\"type\":\"record\",\"name\":\"PointWrapper\","
                    + "\"namespace\":\"bijnagte.recordbuf.avro.wrapper\",\"fields\":["
                    + "{\"name\":\"label\",\"type\":[\"null\",\"string\"]},"
                    + "{\"name\":\"tags\",\"type\":{\"type\":\"array\",\"items\":\"string\"}},"
                    + "{\"name\":\"x\",\"type\":\"int\"}]}");
    GenericData.Record generic = new GenericData.Record(reordered);
    generic.put("label", "origin");
    generic.put("tags", new GenericData.Array<>(0, reordered.getField("tags").schema()));
    generic.put("x", 7);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    new GenericDatumWriter<Object>(reordered).write(generic, encoder);
    encoder.flush();
    SpecificDatumReader<PointWrapper> resolving =
        new SpecificDatumReader<>(reordered, PointWrapper.SCHEMA, PointWrapper.MODEL);
    PointWrapper read =
        resolving.read(null, DecoderFactory.get().binaryDecoder(out.toByteArray(), null));
    assertEquals(new Point(7, List.of(), "origin"), read.record());
  }

  @Test
  void aWrapperReadThroughCustomDecodeStartsFromAFreshBuilder() throws IOException {
    PointWrapper reuse = PointWrapper.of(new Point(1, List.of("old"), "old"));
    byte[] bytes =
        write(
            new SpecificDatumWriter<>(PointWrapper.SCHEMA, PointWrapper.MODEL),
            PointWrapper.of(new Point(2, List.of(), null)));
    new SpecificDatumReader<PointWrapper>(
            PointWrapper.SCHEMA, PointWrapper.SCHEMA, PointWrapper.MODEL)
        .read(reuse, DecoderFactory.get().binaryDecoder(bytes, null));
    assertEquals(new Point(2, List.of(), null), reuse.record());
  }

  @Test
  void getRejectsAnUnknownField() {
    assertThrows(IndexOutOfBoundsException.class, () -> new PointWrapper().get(9));
  }

  private static byte[] write(SpecificDatumWriter<PointWrapper> writer, PointWrapper datum)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    writer.write(datum, encoder);
    encoder.flush();
    return out.toByteArray();
  }

  private static byte[] write(SpecificDatumWriter<PointWrapper> writer, Point point)
      throws IOException {
    return write(writer, PointWrapper.of(point));
  }

  /** A wrapper over a record whose default is a constraint violation, as a required field is. */
  private static final class RequiredWrapper extends RecordWrapper<Point, Point.Builder> {

    @Override
    public Schema getSchema() {
      return PointWrapper.SCHEMA;
    }

    @Override
    protected Point.Builder createBuilder() {
      return Point.builder();
    }

    @Override
    protected Point.Builder createBuilder(Point from) {
      return from.toBuilder();
    }

    @Override
    protected Point build(Point.Builder builder) {
      ViolationCollector.throwIfAny(ViolationCollector.notNull(null, Point.class, "x"));
      return builder.build();
    }

    @Override
    public @Nullable Object get(int field) {
      return null;
    }

    @Override
    public void put(int field, Object value) {}

    @Nullable Point readable() {
      return recordOrNull();
    }
  }

  @Test
  void recordOrNullIsNullWhereTheDefaultRecordViolatesItsConstraints() {
    RequiredWrapper wrapper = new RequiredWrapper();

    assertNull(wrapper.readable());
    assertThrows(RuntimeException.class, wrapper::record);
  }

  @Test
  void recordOrNullIsTheRecordOtherwise() {
    assertSame(POINT, PointWrapper.of(POINT).record());
    assertEquals(Point.DEFAULT, new PointWrapper().record());
  }

  @Test
  @SuppressWarnings("NullAway") // the null is the point of the test
  void holdRejectsNull() {
    assertThrows(NullPointerException.class, () -> PointWrapper.of(null));
  }

  @Test
  void anUnbuildableWrapperIsEqualOnlyToItselfAndHashesByIdentity() {
    RequiredWrapper wrapper = new RequiredWrapper();

    assertEquals(wrapper, wrapper);
    assertNotEquals(wrapper, new RequiredWrapper());
    assertNotEquals(new RequiredWrapper(), wrapper);
    assertNotEquals(wrapper, PointWrapper.of(POINT));
    assertEquals(System.identityHashCode(wrapper), wrapper.hashCode());
  }

  /** A wrapper that counts, and slows, each build, to expose callers that race to build. */
  private static final class SlowWrapper extends RecordWrapper<Point, Point.Builder> {

    private final AtomicInteger builds = new AtomicInteger();

    @Override
    public Schema getSchema() {
      return PointWrapper.SCHEMA;
    }

    @Override
    protected Point.Builder createBuilder() {
      return Point.builder();
    }

    @Override
    protected Point.Builder createBuilder(Point from) {
      return from.toBuilder();
    }

    @Override
    protected Point build(Point.Builder builder) {
      builds.incrementAndGet();
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return builder.build();
    }

    @Override
    public @Nullable Object get(int field) {
      return null;
    }

    @Override
    public void put(int field, Object value) {
      Point.Builder b = builder();
      b.x = (Integer) value;
    }
  }

  @Test
  void concurrentCallersOfRecordShareOneBuiltRecord() throws Exception {
    int threads = 8;
    SlowWrapper wrapper = new SlowWrapper();
    wrapper.put(0, 5);
    CyclicBarrier start = new CyclicBarrier(threads);
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Future<Point>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(
            pool.submit(() -> {
              start.await();
              return wrapper.record();
            }));
      }
      Point first = results.get(0).get();
      for (Future<Point> result : results) {
        assertSame(first, result.get());
      }
      assertEquals(5, first.x());
    }
    assertEquals(1, wrapper.builds.get());
  }
}
