package bijnagte.recordbuf.fixture.unrecognized;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.reserved.rec.Plain;
import bijnagte.recordbuf.fixture.reserved.rec.WalkLists;
import bijnagte.recordbuf.fixture.reserved.rec.WalkNames;
import bijnagte.recordbuf.fixture.reserved.rec.WalkOneofs;
import bijnagte.recordbuf.fixture.unrecognized.rec.Gapped;
import bijnagte.recordbuf.fixture.unrecognized.rec.Herd;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.fixture.unrecognized.rec.Report;
import bijnagte.recordbuf.fixture.unrecognized.rec.ReportsGrpc;
import bijnagte.recordbuf.grpc.RejectUnknowns;
import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.UnknownChecks;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.sun.management.ThreadMXBean;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the schema does not know, where the service that owns the schema meets them: the
 * record's own check, the gRPC interceptor and JSON all report them the same way.
 */
class RejectUnknownsTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String EXPECTED_LEVELS =
      "expected one of LEVEL_UNSET, LEVEL_LOW, LEVEL_HIGH";

  @Test
  void aRecordWithOnlyKnownValuesIsReturned() {
    Report report =
        Report.builder()
            .main(Levels.builder().level(Level.LEVEL_LOW).build())
            .gapped(Gapped.GAPPED_TEN)
            .build();

    assertEquals(List.of(), report.unknowns());
    assertSame(report, report.requireNoUnknowns());
  }

  @Test
  void everyValueIsReportedWithItsPath() {
    Report report =
        Report.builder()
            .main(levels(1))
            .parts(List.of(Levels.builder().build(), levels(3)))
            .named(Map.of("k", levels(4)))
            .extra(levels(1))
            .unknownFields(varint(6, 7))
            .build();

    assertEquals(
        List.of(
            "main.level = 99",
            "parts[1].all = 99",
            "named[k].picked = 99",
            "gapped = 7",
            "other.level = 99"),
        report.unknowns().stream().map(Object::toString).toList());
  }

  /** One check for all of them, in nested messages too. */
  @Test
  void everyKindOfUnknownIsReported() {
    JsonMapper keeping =
        JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknowns(u -> {})).build();
    Herd herd =
        keeping
            .readValue(
                "{\"animals\":[{\"kind\":\"fish\"}],\"level\":\"NEW\",\"colour\":\"red\"}", Herd.class)
            .toBuilder()
            .unknownFields(varint(12, 1))
            .build();
    Herd wire =
        herd.toBuilder()
            .unknownFields(
                UnknownFields.of(
                    List.of(
                        new UnknownField(2, WireType.VARINT, new byte[] {99}),
                        new UnknownField(12, WireType.VARINT, new byte[] {1}),
                        new UnknownField(12, WireType.VARINT, new byte[] {2}),
                        new UnknownField(4, WireType.VARINT, new byte[] {1}))))
            .build();

    assertEquals(
        List.of(
            "level: unknown value 99, " + EXPECTED_LEVELS,
            "animals[0].data.kind: unknown member \"fish\", expected one of dog, sku",
            "unknownFields[12]: unknown field 12",
            "unknownFields[4]: unknown field 4",
            "colour: unknown property"),
        violations(assertThrows(RecordViolationException.class, wire::requireNoUnknowns)).stream()
            .sorted(Comparator.comparing(v -> !v.startsWith("level")))
            .toList());
  }

  @Test
  void allValuesFailTogetherLikeOtherViolations() {
    Report report =
        Report.builder().main(levels(1)).parts(List.of(levels(3))).build();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, report::requireNoUnknowns);

    assertEquals(
        List.of(
            "main.level: unknown value 99, " + EXPECTED_LEVELS,
            "parts[0].all: unknown value 99, " + EXPECTED_LEVELS),
        violations(e));
    assertEquals(Report.class, e.recordClass());
  }

  /** A packed enum field holds a value per byte: the check must not make an object for each. */
  @Test
  void aFloodOfUnknownValuesIsCountedWithoutKeepingThem() {
    int count = 1_000_000;
    UnknownFields.Builder flood = UnknownFields.builder();
    for (int i = 0; i < count; i++) {
      flood.addVarint(3, 99);
    }
    Report report =
        Report.builder()
            .main(Levels.builder().unknownFields(flood.build()).build())
            .gapped(Gapped.GAPPED_FIVE)
            .unknownFields(varint(99, 1))
            .build();
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    long before = threads.getCurrentThreadAllocatedBytes();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, report::requireNoUnknowns);

    long allocated = threads.getCurrentThreadAllocatedBytes() - before;
    assertTrue(allocated < 32L * count, "allocated " + allocated + " bytes");
    assertEquals(count + 1, e.totalViolations());
    assertEquals(ViolationCollector.MAX_VIOLATIONS, e.getConstraintViolations().size());
    assertEquals("main.all: unknown value 99, " + EXPECTED_LEVELS, violations(e).get(0));
    assertEquals(count + 1, report.unknowns().size());
  }

  /** The generated walk has parameters with these names. */
  @Test
  void fieldsNamedLikeTheParametersOfTheWalkAreChecked() {
    Plain plain = Plain.builder().unknownFields(varint(9, 1)).build();

    assertEquals(
        List.of("found.unknownFields[9]", "rewriter.unknownFields[9]"),
        paths(WalkNames.builder().found(plain).rewriter(plain).build()));
    assertEquals(
        List.of("found[0].unknownFields[9]", "rewriter[0].unknownFields[9]"),
        paths(WalkLists.builder().found(List.of(plain)).rewriter(List.of(plain)).build()));
    assertEquals(
        List.of("rewriter[k].unknownFields[9]", "first.unknownFields[9]"),
        paths(
            WalkOneofs.builder()
                .rewriter(Map.of("k", plain))
                .found(plain)
                .build()));
  }

  @Test
  void aMapEntryIsReportedByKey() {
    UnknownFields entry =
        UnknownFields.of(
            List.of(
                new UnknownField(
                    6, WireType.LENGTH_DELIMITED, new byte[] {5, 0x0a, 1, 'b', 0x10, 98})));
    Levels levels =
        Levels.builder().byName(Map.of("b", Level.LEVEL_UNSET)).unknownFields(entry).build();

    assertEquals("byName[b] = 98", levels.unknowns().get(0).toString());
  }

  @Test
  void jsonReportsAnUnknownNameOrNumberInTheSameForm() {
    assertEquals(
        List.of("main.level: unknown value \"LEVEL_NEW\", " + EXPECTED_LEVELS),
        jsonViolations("{\"main\":{\"level\":\"LEVEL_NEW\"}}"));
    assertEquals(
        List.of("parts[0].byName[b]: unknown value 99, " + EXPECTED_LEVELS),
        jsonViolations("{\"parts\":[{\"byName\":{\"b\":99}}]}"));
    // One is a position in the enum, and no number of it.
    assertEquals(
        List.of("gapped: unknown value 1, expected one of GAPPED_ZERO, GAPPED_FIVE, GAPPED_TEN"),
        jsonViolations("{\"gapped\":1}"));
  }

  @Test
  void jsonReadsANumberAsTheConstantThatHasIt() {
    Report report =
        MAPPER.readValue(
            "{\"gapped\":5,\"gaps\":[10,0,\"GAPPED_FIVE\",\"10\"],\"gapByName\":{\"a\":10}}",
            Report.class);

    assertEquals(Gapped.GAPPED_FIVE, report.gapped());
    assertEquals(
        List.of(Gapped.GAPPED_TEN, Gapped.GAPPED_ZERO, Gapped.GAPPED_FIVE, Gapped.GAPPED_TEN),
        report.gaps());
    assertEquals(Map.of("a", Gapped.GAPPED_TEN), report.gapByName());
    assertEquals(
        "GAPPED_FIVE", MAPPER.readTree(MAPPER.writeValueAsString(report)).get("gapped").asString());
  }

  @Test
  void theInterceptorRejectsTheRequestBeforeTheService() throws Exception {
    AtomicInteger received = new AtomicInteger();
    withServer(
        received,
        channel -> {
          var stub = ReportsGrpc.newBlockingStub(channel);
          Report valid = Report.builder().gapped(Gapped.GAPPED_FIVE).build();
          assertEquals(valid, stub.send(valid));

          StatusRuntimeException e =
              assertThrows(
                  StatusRuntimeException.class,
                  () -> stub.send(Report.builder().main(levels(1)).build()));

          assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
          assertEquals(
              "main.level: unknown value 99, " + EXPECTED_LEVELS, e.getStatus().getDescription());
          StatusRuntimeException field =
              assertThrows(
                  StatusRuntimeException.class,
                  () -> stub.send(Report.builder().unknownFields(varint(99, 1)).build()));
          assertEquals(
              "unknownFields[99]: unknown field 99", field.getStatus().getDescription());
          assertEquals(1, received.get());
        });
  }

  @Test
  void theInterceptorEndsAStreamAtTheFirstSuchRequest() throws Exception {
    AtomicInteger received = new AtomicInteger();
    withServer(
        received,
        channel -> {
          List<Throwable> errors = new ArrayList<>();
          List<Report> answers = new ArrayList<>();
          StreamObserver<Report> requests =
              ReportsGrpc.newStub(channel).sendAll(observer(answers, errors));
          requests.onNext(Report.builder().build());
          requests.onNext(Report.builder().main(levels(1)).build());
          requests.onNext(Report.builder().build());
          requests.onCompleted();

          assertEquals(List.of(), answers);
          assertEquals(1, errors.size());
          assertEquals(
              Status.Code.INVALID_ARGUMENT, Status.fromThrowable(errors.get(0)).getCode());
          assertEquals(1, received.get());
        });
  }

  private static List<String> paths(UnknownChecks<?> record) {
    return record.unknowns().stream().map(u -> u.path().toString()).toList();
  }

  /** A record whose enum field with this number holds 99. */
  private static Levels levels(int field) {
    return Levels.builder().unknownFields(varint(field, 99)).build();
  }

  private static UnknownFields varint(int field, int number) {
    return UnknownFields.of(
        List.of(new UnknownField(field, WireType.VARINT, new byte[] {(byte) number})));
  }

  private static List<String> jsonViolations(String json) {
    JacksonException e =
        assertThrows(JacksonException.class, () -> MAPPER.readValue(json, Report.class));
    return violations(Objects.requireNonNull(JsonViolations.from(e)));
  }

  private static List<String> violations(RecordViolationException e) {
    return e.getConstraintViolations().stream()
        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
        .toList();
  }

  private interface Calls {
    void run(ManagedChannel channel) throws Exception;
  }

  private static void withServer(AtomicInteger received, Calls calls) throws Exception {
    ReportsGrpc.ReportsImplBase service =
        new ReportsGrpc.ReportsImplBase() {
          @Override
          public void send(Report request, StreamObserver<Report> response) {
            received.incrementAndGet();
            response.onNext(request);
            response.onCompleted();
          }

          @Override
          public StreamObserver<Report> sendAll(StreamObserver<Report> response) {
            return new StreamObserver<>() {
              @Override
              public void onNext(Report value) {
                received.incrementAndGet();
              }

              @Override
              public void onError(Throwable t) {}

              @Override
              public void onCompleted() {
                response.onNext(Report.builder().build());
                response.onCompleted();
              }
            };
          }
        };
    String name = InProcessServerBuilder.generateName();
    Server server =
        InProcessServerBuilder.forName(name)
            .directExecutor()
            .intercept(new RejectUnknowns())
            .addService(service)
            .build()
            .start();
    ManagedChannel channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    try {
      calls.run(channel);
    } finally {
      channel.shutdownNow();
      server.shutdownNow();
    }
  }

  private static StreamObserver<Report> observer(List<Report> answers, List<Throwable> errors) {
    return new StreamObserver<>() {
      @Override
      public void onNext(Report value) {
        answers.add(value);
      }

      @Override
      public void onError(Throwable t) {
        errors.add(t);
      }

      @Override
      public void onCompleted() {}
    };
  }
}
