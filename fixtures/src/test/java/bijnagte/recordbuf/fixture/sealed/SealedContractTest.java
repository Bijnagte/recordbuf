package bijnagte.recordbuf.fixture.sealed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.format.ProtobufBinaryFormat;
import bijnagte.recordbuf.fixture.sealed.rec.Companion;
import bijnagte.recordbuf.fixture.sealed.rec.Hound;
import bijnagte.recordbuf.fixture.sealed.rec.Listing;
import bijnagte.recordbuf.fixture.sealed.rec.Offer;
import bijnagte.recordbuf.fixture.sealed.rec.Outer;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PetData;
import bijnagte.recordbuf.fixture.sealed.rec.PetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Stable;
import bijnagte.recordbuf.runtime.UnknownChecks;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.json.JsonMapper;

/** What holds for every record of every sealed message, whatever its member is. */
class SealedContractTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  @TestFactory
  Stream<DynamicTest> everyRecord() {
    return Stream.of(
            Pet.class,
            PetData.class,
            PetRecord.class,
            Offer.class,
            Listing.class,
            Stable.class,
            Outer.Inner.class,
            Hound.class,
            Companion.class)
        .flatMap(message ->
            Stream.of(message.getPermittedSubclasses())
                .map(record ->
                    DynamicTest.dynamicTest(
                        record.getSimpleName(), () -> check(message, record))));
  }

  private static void check(Class<?> message, Class<?> type) throws Exception {
    Object record = sample(type);
    assertSame(type, record.getClass());

    // Built again by its own builder and by the one of the message.
    Object own = type.getMethod("toBuilder").invoke(record);
    assertEquals(record, build(own));
    assertEquals(
        record, build(message.getMethod("builder", message).invoke(null, record)));

    // Every setter takes what the accessor gives, returns the builder and leaves the rest alone.
    for (Method setter : setters(own.getClass())) {
      Object builder = type.getMethod("toBuilder").invoke(record);
      Object value = type.getMethod(setter.getName()).invoke(record);

      Object next = setter.invoke(builder, value);

      if (setter.getReturnType() == own.getClass()) {
        assertSame(builder, next, setter.getName());
      }
      assertEquals(record, build(next), setter.getName());
    }

    // The same as a value of the message and as one of its own type.
    ProtobufBinaryFormat wire = new ProtobufBinaryFormat();
    assertEquals(record, wire.deserialize(wire.serialize(record), message));
    String json = M.writeValueAsString(record);
    assertEquals(record, M.readValue(json, message));
    assertEquals(record, M.readValue(json, type));

    assertTrue(((UnknownChecks<?>) record).unknowns().isEmpty());
    assertSame(record, ((UnknownChecks<?>) record).requireNoUnknowns());
    for (Method accessor : message.getMethods()) {
      if (accessor.getParameterCount() == 0 && !Modifier.isStatic(accessor.getModifiers())) {
        accessor.invoke(record);
      }
    }
  }

  private static Object build(Object builder) throws Exception {
    return builder.getClass().getMethod("build").invoke(builder);
  }

  private static List<Method> setters(Class<?> builder) {
    return Stream.of(builder.getDeclaredMethods())
        .filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isBridge())
        .filter(m -> m.getParameterCount() == 1)
        .toList();
  }

  /** A record of {@code type} with its texts, times and int numbers set. */
  private static Object sample(Class<?> type) throws Exception {
    Object builder = type.getMethod("builder").invoke(null);
    for (Method setter : setters(builder.getClass())) {
      Class<?> parameter = setter.getParameterTypes()[0];
      if (parameter == String.class) {
        setter.invoke(builder, "x");
      } else if (parameter == int.class) {
        setter.invoke(builder, 3);
      } else if (parameter == Instant.class) {
        setter.invoke(builder, Instant.EPOCH);
      }
    }
    return build(builder);
  }
}
