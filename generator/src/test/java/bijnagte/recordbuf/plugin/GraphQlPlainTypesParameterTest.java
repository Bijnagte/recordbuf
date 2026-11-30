package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The {@code graphql_plain_types} plugin parameter: Java types joined with {@code +}. */
class GraphQlPlainTypesParameterTest {

  @Test
  void absentIsEmpty() {
    assertEquals(Set.of(), BridgeContext.empty().graphqlPlainTypes());
    assertEquals(Set.of(), BridgeContext.parse("graphql=on").graphqlPlainTypes());
  }

  @Test
  void typesAreJoinedWithAPlusBecauseACommaSeparatesParameters() {
    BridgeContext ctx =
        BridgeContext.parse(
            "graphql=on,graphql_plain_types=java.time.LocalDate+java.math.BigDecimal,avro=off");
    assertEquals(Set.of("java.time.LocalDate", "java.math.BigDecimal"), ctx.graphqlPlainTypes());
  }

  @Test
  void aNameWithNoScalarFailsLoudNamingIt() {
    BridgeContext ctx = BridgeContext.parse("graphql_plain_types=java.time.LocalDat");
    IllegalStateException e = assertThrows(IllegalStateException.class, ctx::graphqlPlainTypes);
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("java.time.LocalDat"), message);
    assertTrue(message.contains("java.time.LocalDate"), message);
  }
}
