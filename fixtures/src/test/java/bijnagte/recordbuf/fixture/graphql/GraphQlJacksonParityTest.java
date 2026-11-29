package bijnagte.recordbuf.fixture.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import bijnagte.recordbuf.fixture.canonicalformat.rec.Item;
import bijnagte.recordbuf.fixture.canonicalformat.rec.Kind;
import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import graphql.ExecutionResult;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.dataloader.DataLoaderRegistry;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * R9/KTD7 (GraphQL bridge, U5): a select-all query over records of existing fixture families
 * returns, for every leaf, the value the Jackson surface renders for the same record: int64 as a
 * number (the minimum included), unsigned values as the signed bit pattern ({@code uint64} max is
 * {@code -1}), base64 bytes, ISO durations and instants, {@code FieldMask} paths, {@code Empty} as
 * {@code {}} and {@code Struct}/{@code Value} documents verbatim.
 *
 * <p>Maps and oneofs are selected by the other query tests, not here: GraphQL serves them as entry
 * lists and unions where Jackson renders objects and flat members, so their shapes differ by
 * design. Floating-point values are exactly representable, since GraphQL {@code Float} is a double.
 */
class GraphQlJacksonParityTest {

  private static final JsonMapper JACKSON = new JsonMapper();

  private static final int MAX_DEPTH = 4;

  private static final Pattern INDEX = Pattern.compile("\\[\\d+\\]");

  /** What the select-all query leaves out, as dotted paths: shapes that differ by design. */
  private record Selection(String text, Set<String> omitted) {}

  private static <T> void assertParity(T record) {
    String typeName = record.getClass().getSimpleName();
    SchemaFile file =
        GraphQlSchemas.generatedFiles().values().stream()
            .filter(f -> f.javaPackage().equals(record.getClass().getPackageName()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no schema file for " + record.getClass()));
    GraphQLSchema schema =
        GraphQlSchemas.build(
            GraphQlSchemas.withDependencies(file, GraphQlSchemas.generatedFiles()),
            "type Query { record: " + typeName + " }",
            wiring -> wiring.type("Query", type -> type.dataFetcher("record", env -> record)),
            false);
    Selection selection = selectAll((GraphQLObjectType) schema.getType(typeName), "", 0);

    ExecutionResult result =
        GraphQlSchemas.execute(
            schema, new DataLoaderRegistry(), "{ record " + selection.text() + " }");

    assertTrue(result.getErrors().isEmpty(), typeName + ": " + result.getErrors());
    Object actual = GraphQlSchemas.at(result.getData(), "record");
    assertSame(actual, JACKSON.valueToTree(record), "", selection.omitted());
  }

  /** The select-all selection set of {@code type}: leaves and objects, not unions or maps. */
  private static Selection selectAll(GraphQLObjectType type, String path, int depth) {
    StringBuilder text = new StringBuilder("{ ");
    Set<String> omitted = new LinkedHashSet<>();
    for (GraphQLFieldDefinition field : type.getFieldDefinitions()) {
      GraphQLType bare = GraphQLTypeUtil.unwrapAll(field.getType());
      String fieldPath = path + field.getName();
      if (field.getName().equals("_")) {
        continue;
      }
      if (bare instanceof GraphQLUnionType
          || (bare instanceof GraphQLObjectType entry
              && entry.getName().endsWith("Entry")
              && GraphQLTypeUtil.isList(GraphQLTypeUtil.unwrapNonNull(field.getType())))) {
        omitted.add(fieldPath);
      } else if (bare instanceof GraphQLObjectType object) {
        if (depth >= MAX_DEPTH) {
          omitted.add(fieldPath);
          continue;
        }
        Selection nested = selectAll(object, fieldPath + ".", depth + 1);
        text.append(field.getName()).append(' ').append(nested.text()).append(' ');
        omitted.addAll(nested.omitted());
      } else {
        text.append(field.getName()).append(' ');
      }
    }
    return new Selection(text.append('}').toString(), omitted);
  }

  /** Asserts the GraphQL value {@code actual} is what {@code jackson} renders, leaf by leaf. */
  private static void assertSame(
      @Nullable Object actual, @Nullable JsonNode jackson, String path, Set<String> omitted) {
    boolean jacksonAbsent = jackson == null || jackson.isNull() || jackson.isMissingNode();
    if (actual == null) {
      assertTrue(jacksonAbsent, path + ": GraphQL null, Jackson " + jackson);
      return;
    }
    if (jacksonAbsent) {
      fail(path + ": GraphQL " + actual + ", Jackson absent");
      return;
    }
    switch (actual) {
      case Map<?, ?> object -> {
        assertTrue(jackson.isObject(), path + ": GraphQL object, Jackson " + jackson);
        for (var entry : object.entrySet()) {
          assertSame(
              entry.getValue(),
              jackson.get((String) entry.getKey()),
              child(path, (String) entry.getKey()),
              omitted);
        }
        for (String name : jackson.propertyNames()) {
          if (!object.containsKey(name)
              && !omitted.contains(INDEX.matcher(child(path, name)).replaceAll(""))) {
            if (!jackson.get(name).isNull()) {
              fail(path + ": Jackson renders " + name + ", GraphQL does not select it");
            }
          }
        }
      }
      case List<?> list -> {
        assertTrue(jackson.isArray(), path + ": GraphQL list, Jackson " + jackson);
        assertEquals(list.size(), jackson.size(), path + ": size");
        for (int i = 0; i < list.size(); i++) {
          assertSame(list.get(i), jackson.get(i), path + "[" + i + "]", omitted);
        }
      }
      case Number number -> {
        assertTrue(
            jackson.isNumber(), path + ": GraphQL number " + number + ", Jackson " + jackson);
        assertEquals(
            0,
            new BigDecimal(number.toString()).compareTo(jackson.decimalValue()),
            path + ": " + number + " vs " + jackson);
      }
      case Boolean flag -> assertEquals(jackson.asBoolean(), flag, path);
      default -> assertEquals(jackson.asString(), actual.toString(), path);
    }
  }

  private static String child(String path, String name) {
    return path.isEmpty() ? name : path + "." + name;
  }

  // --- the cases ---

  @Test
  void everyNumericScalarIncludingInt64MinAndUint64MaxRendersAsJackson() {
    assertParity(
        bijnagte.recordbuf.fixture.fixed.rec.Sample.builder()
            .a(-1) // uint32 max: the signed bit pattern
            .b(Integer.MIN_VALUE)
            .c(Long.MIN_VALUE)
            .d(-1L) // uint64 max: the signed bit pattern
            .e(7)
            .f(Long.MAX_VALUE)
            .g(-5)
            .h(Long.MIN_VALUE + 1)
            .i(1.5)
            .j(2.5f)
            .k(-3)
            .l(Long.MAX_VALUE)
            .build());
  }

  @Test
  void aRecordOfDefaultsRendersAsJackson() {
    assertParity(bijnagte.recordbuf.fixture.fixed.rec.Sample.builder().build());
  }

  @Test
  void bytesRenderAsBase64() {
    assertParity(
        bijnagte.recordbuf.fixture.bytes.rec.Sample.builder()
            .a(Bytes.of(new byte[] {0, 1, 127, (byte) 128, (byte) 255}))
            .b(Bytes.of(new byte[0]))
            .build());
  }

  @Test
  void wellKnownTypesRenderAsJackson() {
    assertParity(
        bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder()
            .at(Instant.parse("2024-02-29T12:34:56.789Z"))
            .span(Duration.ofMillis(-3500))
            .mask(FieldMask.of("user.display_name", "b"))
            .i32(5)
            .i64(Long.MIN_VALUE)
            .dbl(0.25)
            .flt(1.5f)
            .flag(false)
            .text("h\u00e9llo \"quoted\"")
            .blob(Bytes.of(new byte[] {9, 8, 7}))
            .empty(Empty.instance())
            .whens(List.of(Instant.EPOCH, Instant.ofEpochSecond(1, 500)))
            .build());
  }

  @Test
  void unsetWellKnownTypesRenderAsJackson() {
    assertParity(bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder().build());
  }

  @Test
  void durationsRenderAsIsoWithSignedAndLongParts() {
    for (Duration span :
        List.of(
            Duration.ZERO,
            Duration.ofSeconds(90_061, 5),
            Duration.ofMillis(-1500),
            Duration.ofDays(3_652_500))) {
      assertParity(bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder().span(span).build());
    }
  }

  @Test
  void structValueListAndAnyRenderAsTheirJsonDocuments() throws Exception {
    assertParity(
        bijnagte.recordbuf.fixture.dynamic.rec.Sample.builder()
            .doc(
                (ObjectNode)
                    JACKSON.readTree("{\"a\":1.5,\"b\":[true,null,\"x\"],\"c\":{\"d\":\"e\"}}"))
            .value(JACKSON.readTree("{\"k\":[1.25,2.5]}"))
            .items((ArrayNode) JACKSON.readTree("[1.5,\"two\",false]"))
            .payload(
                JACKSON.readTree(
                    "{\"typeUrl\":\"type.googleapis.com/google.protobuf.Struct\",\"value\":{\"z\":1.5}}"))
            .values(List.of(JACKSON.readTree("\"s\""), JACKSON.readTree("2.5")))
            .label("tag")
            .build());
  }

  @Test
  void enumsNestedMessagesAndRepeatedFieldsRenderAsJackson() {
    assertParity(
        bijnagte.recordbuf.fixture.canonicalformat.rec.Sample.builder()
            .i32(-7)
            .i64(Long.MIN_VALUE)
            .u64(-1L)
            .s32(-9)
            .f64(Long.MAX_VALUE)
            .flt(0.5f)
            .dbl(0.25)
            .flag(true)
            .text("a\"b\\c")
            .blob(Bytes.of(new byte[] {1, 2, 3}))
            .kind(Kind.BETA)
            .item(Item.builder().id(3).label("three").build())
            .tags(new ArrayList<>(List.of("z", "a", "m")))
            .build());
  }
}
