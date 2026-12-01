package bijnagte.recordbuf.plugin.graphql;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.OTHER_FILE;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.SHOP_FILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U3 of the GraphQL bridge plan: KTD6 type naming, GraphQL name validity and collisions, the proto
 * scalar mapping and the file's output names.
 */
class GraphQlNamesTest {

  private static String failureOf(Runnable action) {
    IllegalStateException e = assertThrows(IllegalStateException.class, action::run);
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  @Test
  void topLevelTypeKeepsItsNameAndNestedTypesJoinTheirOuterNames() {
    assertEquals("Pet", GraphQlNames.typeName(List.of("Pet")));
    assertEquals("OuterInner", GraphQlNames.typeName(List.of("Outer", "Inner")));
    assertEquals("AB", GraphQlNames.typeName(List.of("A", "B")));
  }

  @Test
  void derivedNamesUseTheUpperCamelFormOfTheProtoName() {
    assertEquals("Sku", GraphQlNames.pascal("sku"));
    assertEquals("PetIds", GraphQlNames.pascal("pet_ids"));
  }

  @Test
  void referencedTypeNameDropsTheDeclaringFilesPackage() {
    var table = GraphQlFixtures.table(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());

    assertEquals("Pet", GraphQlNames.typeNameOf(table, "shop.Pet"));
    assertEquals("Badge", GraphQlNames.typeNameOf(table, "other.Badge"));
    assertEquals(
        "OrderAttributesEntry", GraphQlNames.typeNameOf(table, "shop.Order.AttributesEntry"));
  }

  @Test
  void unknownReferencedTypeFailsGeneration() {
    var table = GraphQlFixtures.table(GraphQlFixtures.shop());

    assertTrue(failureOf(() -> GraphQlNames.typeNameOf(table, "shop.Nope")).contains("shop.Nope"));
  }

  @Test
  void validNamesPass() {
    GraphQlNames.requireName("displayName", "field");
    GraphQlNames.requireName("_", "field");
    GraphQlNames.requireName("a_1", "field");
  }

  @Test
  void invalidNamesFailGeneration() {
    assertTrue(
        failureOf(() -> GraphQlNames.requireName("display-name", "field"))
            .contains("display-name"));
    assertTrue(failureOf(() -> GraphQlNames.requireName("1abc", "field")).contains("1abc"));
    assertTrue(
        failureOf(() -> GraphQlNames.requireName("", "field")).contains("valid GraphQL name"));
  }

  @Test
  void aNameStartingWithTwoUnderscoresFailsGeneration() {
    assertTrue(failureOf(() -> GraphQlNames.requireName("__typename", "field")).contains("__"));
  }

  @Test
  void enumValuesTrueFalseAndNullFailGeneration() {
    for (String reserved : List.of("true", "false", "null")) {
      assertTrue(
          failureOf(() -> GraphQlNames.requireEnumValue(reserved, "enum value"))
              .contains(reserved));
    }
    GraphQlNames.requireEnumValue("NONE", "enum value");
  }

  @Test
  void protoScalarsMapPerKtd7() {
    for (String intLike : List.of("int32", "uint32", "sint32", "fixed32", "sfixed32")) {
      assertEquals("Int", GraphQlNames.scalarOf(ProtoScalar.of(intLike)));
    }
    for (String longLike : List.of("int64", "uint64", "sint64", "fixed64", "sfixed64")) {
      assertEquals("Long", GraphQlNames.scalarOf(ProtoScalar.of(longLike)));
    }
    assertEquals("Float", GraphQlNames.scalarOf(ProtoScalar.FLOAT));
    assertEquals("Float", GraphQlNames.scalarOf(ProtoScalar.DOUBLE));
    assertEquals("Boolean", GraphQlNames.scalarOf(ProtoScalar.BOOL));
    assertEquals("String", GraphQlNames.scalarOf(ProtoScalar.STRING));
    assertEquals("Bytes", GraphQlNames.scalarOf(ProtoScalar.BYTES));
  }

  @Test
  void aTypeNameClaimedTwiceFailsNamingBothOrigins() {
    var names = new GraphQlNames.TypeNames();
    names.claim("OuterInner", "message Outer.Inner");

    String failure = failureOf(() -> names.claim("OuterInner", "message OuterInner"));

    assertTrue(failure.contains("message Outer.Inner"));
    assertTrue(failure.contains("message OuterInner"));
  }

  @Test
  void reservedAndFederationTypeNamesFailGenerationAskingForARename() {
    for (String reserved :
        List.of(
            "Int",
            "Float",
            "String",
            "Boolean",
            "ID",
            "Long",
            "DateTime",
            "Duration",
            "Bytes",
            "JSON",
            "Query",
            "Mutation",
            "Subscription",
            "_Entity",
            "_Service",
            "_Any")) {
      var names = new GraphQlNames.TypeNames();

      String failure = failureOf(() -> names.claim(reserved, "message " + reserved));

      assertTrue(failure.contains("\"" + reserved + "\""), failure);
      assertTrue(failure.contains("reserved"), failure);
      assertTrue(failure.contains("rename the message or enum"), failure);
    }
  }

  @Test
  void aNameThatMerelyContainsAReservedNameIsFine() {
    var names = new GraphQlNames.TypeNames();

    names.claim("QueryLog", "message QueryLog");
    names.claim("IDCard", "message IDCard");
    names.claim("Int64Box", "message Int64Box");
  }

  @Test
  void outputNamesFollowTheFileStemAndJavaPackage() {
    var shopFile = GraphQlFixtures.shop();
    var otherFile = GraphQlFixtures.otherFile();
    ProtoFile shop = GraphQlFixtures.load(shopFile, shopFile, otherFile);
    ProtoFile other = GraphQlFixtures.load(otherFile, shopFile, otherFile);

    assertEquals("shop", JavaNames.fileStem(SHOP_FILE));
    assertEquals("graphql/shop/shop.graphqls", GraphQlNames.schemaPath(shop));
    assertEquals("shop/ShopGraphQlWiring.java", GraphQlNames.wiringPath(shop));
    assertEquals("OtherGraphQlWiring", GraphQlNames.wiringClassName(other));
    assertEquals("other", JavaNames.fileStem(OTHER_FILE));
  }

  @Test
  void wiringClassNameCamelCasesAnUnderscoredStem() {
    var file =
        GraphQlFixtures.load(
            GraphQlFixtures.file("pkg/test_messages_proto3.proto", "pkg", null, null).build());

    assertEquals("TestMessagesProto3GraphQlWiring", GraphQlNames.wiringClassName(file));
  }
}
