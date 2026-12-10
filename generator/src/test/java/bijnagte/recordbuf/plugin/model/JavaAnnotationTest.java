package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import org.junit.jupiter.api.Test;
import recordbuf.AnnotationArray;
import recordbuf.AnnotationValue;
import recordbuf.EnumConstant;

/**
 * Converting the value of a {@code *java_annotation} option, a {@code recordbuf.JavaAnnotation}
 * message, to the model's value tree, and the checks that reject a value the generator could not
 * write as valid Java.
 */
class JavaAnnotationTest {

  private static final String OPTION = "recordbuf.java_annotation";
  private static final String ELEMENT = "message \"Pet\"";
  private static final String KEY = "io.smallrye.graphql.api.federation.Key";
  private static final String FIELD_SET = "io.smallrye.graphql.api.federation.FieldSet";

  private static JavaAnnotation from(recordbuf.JavaAnnotation proto) {
    return JavaAnnotation.from(OPTION, ELEMENT, 1, proto);
  }

  private static recordbuf.JavaAnnotation annotation(String type, AnnotationValue... elements) {
    return recordbuf.JavaAnnotation.newBuilder()
        .setType(type)
        .addAllElement(List.of(elements))
        .build();
  }

  private static AnnotationValue.Builder named(String name) {
    return AnnotationValue.newBuilder().setName(name);
  }

  private static AnnotationValue string(String text) {
    return AnnotationValue.newBuilder().setString(text).build();
  }

  private static AnnotationValue array(AnnotationValue... items) {
    return AnnotationValue.newBuilder()
        .setArray(AnnotationArray.newBuilder().addAllValue(List.of(items)))
        .build();
  }

  /** The one element of an annotation that has exactly one. */
  private static JavaAnnotation.Value onlyValue(recordbuf.JavaAnnotation proto) {
    List<JavaAnnotation.Element> elements = from(proto).elements();
    assertEquals(1, elements.size(), elements::toString);
    return elements.get(0).value();
  }

  private static String errorOf(recordbuf.JavaAnnotation proto) {
    String message =
        String.valueOf(assertThrows(IllegalStateException.class, () -> from(proto)).getMessage());
    assertTrue(message.startsWith(OPTION + " on " + ELEMENT), message);
    return message;
  }

  @Test
  void typeOnlyAnnotationHasNoElements() {
    JavaAnnotation a = from(annotation("org.eclipse.microprofile.graphql.Ignore"));

    assertEquals(TypeRef.of("org.eclipse.microprofile.graphql.Ignore"), a.type());
    assertEquals(List.of(), a.elements());
  }

  @Test
  void elementWithoutANameIsNamedValue() {
    JavaAnnotation a = from(annotation("a.b.Name", string("PetKind")));

    assertEquals(
        List.of(new JavaAnnotation.Element("value", new JavaAnnotation.StringValue("PetKind"))),
        a.elements());
  }

  @Test
  void eachKindConvertsToItsModelValue() {
    recordbuf.JavaAnnotation proto =
        annotation(
            "a.b.Kinds",
            named("s").setString("text").build(),
            named("z").setBool(true).build(),
            named("i").setInt(-7).build(),
            named("l").setLong(9_000_000_000L).build(),
            named("f").setFloat(0.5f).build(),
            named("d").setDouble(1.0e-5).build(),
            named("c").setChar(";").build(),
            named("k").setClass_("a.b.Money").build(),
            named("e")
                .setEnum(
                    EnumConstant.newBuilder()
                        .setType("com.fasterxml.jackson.annotation.JsonFormat.Shape")
                        .setConstant("STRING"))
                .build(),
            named("n").setAnnotation(annotation("a.b.Inner", string("id"))).build(),
            named("a")
                .setArray(
                    AnnotationArray.newBuilder()
                        .addValue(AnnotationValue.newBuilder().setAnnotation(annotation("a.b.X")))
                        .addValue(AnnotationValue.newBuilder().setAnnotation(annotation("a.b.Y"))))
                .build());

    List<JavaAnnotation.Value> values =
        from(proto).elements().stream().map(JavaAnnotation.Element::value).toList();

    assertEquals(
        List.of(
            new JavaAnnotation.StringValue("text"),
            new JavaAnnotation.BoolValue(true),
            new JavaAnnotation.IntValue(-7),
            new JavaAnnotation.LongValue(9_000_000_000L),
            new JavaAnnotation.FloatValue(0.5f),
            new JavaAnnotation.DoubleValue(1.0e-5),
            new JavaAnnotation.CharValue(';'),
            new JavaAnnotation.ClassLiteralValue(TypeRef.of("a.b.Money")),
            new JavaAnnotation.EnumValue(
                TypeRef.of("com.fasterxml.jackson.annotation.JsonFormat.Shape"), "STRING"),
            new JavaAnnotation.NestedValue(
                new JavaAnnotation(
                    TypeRef.of("a.b.Inner"),
                    List.of(
                        new JavaAnnotation.Element(
                            "value", new JavaAnnotation.StringValue("id"))))),
            new JavaAnnotation.ArrayValue(
                List.of(
                    new JavaAnnotation.NestedValue(
                        new JavaAnnotation(TypeRef.of("a.b.X"), List.of())),
                    new JavaAnnotation.NestedValue(
                        new JavaAnnotation(TypeRef.of("a.b.Y"), List.of()))))),
        values);
  }

  @Test
  void elementsKeepTheirDeclaredOrder() {
    JavaAnnotation a =
        from(
            annotation(
                "a.b.C",
                named("z").setInt(1).build(),
                named("a").setInt(2).build(),
                named("m").setInt(3).build()));

    assertEquals(
        List.of("z", "a", "m"), a.elements().stream().map(JavaAnnotation.Element::name).toList());
  }

  @Test
  void emptyArrayIsAnArrayWithoutValues() {
    assertEquals(new JavaAnnotation.ArrayValue(List.of()), onlyValue(annotation("a.b.C", array())));
  }

  @Test
  void federationKeyNestsItsFieldSet() {
    JavaAnnotation key =
        from(
            annotation(
                KEY, named("fields").setAnnotation(annotation(FIELD_SET, string("id"))).build()));

    JavaAnnotation.Element fields = key.elements().get(0);
    assertEquals("fields", fields.name());
    JavaAnnotation fieldSet = ((JavaAnnotation.NestedValue) fields.value()).annotation();
    assertEquals(TypeRef.of(FIELD_SET), fieldSet.type());
  }

  // ---- AE5: an array in an array, and a char that is not one character ----

  @Test
  void arrayInsideAnArrayFailsNamingTheOptionAndTheElement() {
    String nested =
        errorOf(
            annotation(
                "a.b.C",
                named("names")
                    .setArray(AnnotationArray.newBuilder().addValue(array(string("x"))))
                    .build()));

    assertTrue(nested.contains("element \"names\" > item 1"), nested);
    assertTrue(nested.contains("an array cannot hold an array"), nested);
  }

  @Test
  void charOfTwoCharactersFails() {
    String message = errorOf(annotation("a.b.C", named("sep").setChar("ab").build()));

    assertTrue(message.contains("element \"sep\""), message);
    assertTrue(message.contains("exactly one"), message);
    assertTrue(message.contains("\"ab\""), message);
  }

  @Test
  void emptyCharFails() {
    String message = errorOf(annotation("a.b.C", named("sep").setChar("").build()));

    assertTrue(message.contains("exactly one"), message);
  }

  @Test
  void charOutsideTheBasicPlaneFailsBecauseItIsTwoCodeUnits() {
    String message = errorOf(annotation("a.b.C", named("sep").setChar("\uD83D\uDE00").build()));

    assertTrue(message.contains("exactly one"), message);
  }

  @Test
  void nanFloatFails() {
    String message = errorOf(annotation("a.b.C", named("ratio").setFloat(Float.NaN).build()));

    assertTrue(message.contains("element \"ratio\""), message);
    assertTrue(message.contains("NaN"), message);
  }

  @Test
  void infiniteFloatFails() {
    String message =
        errorOf(annotation("a.b.C", named("ratio").setFloat(Float.NEGATIVE_INFINITY).build()));

    assertTrue(message.contains("Infinity"), message);
  }

  @Test
  void infiniteDoubleFails() {
    String message =
        errorOf(annotation("a.b.C", named("ratio").setDouble(Double.POSITIVE_INFINITY).build()));

    assertTrue(message.contains("element \"ratio\""), message);
    assertTrue(message.contains("Infinity"), message);
  }

  @Test
  void nanDoubleFails() {
    String message = errorOf(annotation("a.b.C", named("ratio").setDouble(Double.NaN).build()));

    assertTrue(message.contains("NaN"), message);
  }

  @Test
  void twoElementsWithOneNameFail() {
    String message =
        errorOf(
            annotation(
                KEY,
                named("fields").setString("a").build(),
                named("fields").setString("b").build()));

    assertTrue(message.contains("element \"fields\""), message);
    assertTrue(message.contains("more than one element"), message);
  }

  @Test
  void explicitValueAndUnnamedElementClash() {
    String message =
        errorOf(annotation("a.b.C", named("value").setString("a").build(), string("b")));

    assertTrue(message.contains("\"value\""), message);
    assertTrue(message.contains("more than one element"), message);
  }

  @Test
  void unqualifiedTypeFails() {
    String message = errorOf(annotation("Tag"));

    assertTrue(message.contains("type"), message);
    assertTrue(message.contains("\"Tag\""), message);
    assertTrue(message.contains("fully-qualified"), message);
  }

  @Test
  void typeWithAReservedWordFails() {
    String message = errorOf(annotation("com.class.Tag"));

    assertTrue(message.contains("'class' is a reserved word"), message);
  }

  @Test
  void typeWithAnEmptySegmentFails() {
    assertTrue(errorOf(annotation("a..C")).contains("\"a..C\""));
    assertTrue(errorOf(annotation("a.b.")).contains("\"a.b.\""));
    assertTrue(errorOf(annotation("a.b-c.D")).contains("\"a.b-c.D\""));
  }

  @Test
  void emptyOrMissingTypeFails() {
    assertTrue(errorOf(annotation("")).contains("no type"));
    assertTrue(errorOf(recordbuf.JavaAnnotation.getDefaultInstance()).contains("no type"));
  }

  @Test
  void elementNameThatIsNotAnIdentifierFails() {
    String message = errorOf(annotation("a.b.C", named("a-b").setInt(1).build()));

    assertTrue(message.contains("element \"a-b\""), message);
    assertTrue(message.contains("\"a-b\""), message);
    assertTrue(message.contains("not a Java identifier"), message);
  }

  @Test
  void reservedElementNameFails() {
    String message = errorOf(annotation("a.b.C", named("class").setInt(1).build()));

    assertTrue(message.contains("'class' is a reserved word"), message);
  }

  @Test
  void emptyElementNameFails() {
    String message = errorOf(annotation("a.b.C", named("").setInt(1).build()));

    assertTrue(message.contains("element 1"), message);
    assertTrue(message.contains("empty"), message);
  }

  @Test
  void elementWithNoValueFails() {
    String message = errorOf(annotation("a.b.C", named("x").build()));

    assertTrue(message.contains("element \"x\""), message);
    assertTrue(message.contains("no value"), message);
  }

  @Test
  void arrayItemWithNoValueFails() {
    String message =
        errorOf(annotation("a.b.C", array(string("a"), AnnotationValue.getDefaultInstance())));

    assertTrue(message.contains("element 1 > item 2"), message);
    assertTrue(message.contains("no value"), message);
  }

  @Test
  void arrayItemWithANameFails() {
    String message = errorOf(annotation("a.b.C", array(named("x").setString("a").build())));

    assertTrue(message.contains("element 1 > item 1"), message);
    assertTrue(message.contains("an array item cannot have a name"), message);
  }

  @Test
  void enumConstantWithoutItsConstantFails() {
    String message =
        errorOf(
            annotation(
                "a.b.C",
                named("shape").setEnum(EnumConstant.newBuilder().setType("a.b.Shape")).build()));

    assertTrue(message.contains("element \"shape\" > enum"), message);
    assertTrue(message.contains("no constant"), message);
  }

  @Test
  void enumConstantWithoutItsTypeFails() {
    String message =
        errorOf(
            annotation(
                "a.b.C",
                named("shape").setEnum(EnumConstant.newBuilder().setConstant("STRING")).build()));

    assertTrue(message.contains("element \"shape\" > enum"), message);
    assertTrue(message.contains("no type"), message);
  }

  @Test
  void enumConstantThatIsNotAnIdentifierFails() {
    String message =
        errorOf(
            annotation(
                "a.b.C",
                named("shape")
                    .setEnum(EnumConstant.newBuilder().setType("a.b.Shape").setConstant("A.B"))
                    .build()));

    assertTrue(message.contains("\"A.B\""), message);
    assertTrue(message.contains("not a Java identifier"), message);
  }

  @Test
  void invalidClassLiteralTypeFails() {
    String message = errorOf(annotation("a.b.C", named("using").setClass_("int").build()));

    assertTrue(message.contains("element \"using\""), message);
    assertTrue(message.contains("\"int\""), message);
  }

  @Test
  void invalidValueInANestedAnnotationNamesThePathToIt() {
    String message =
        errorOf(
            annotation(
                KEY,
                named("fields")
                    .setAnnotation(annotation(FIELD_SET, named("x").setChar("ab").build()))
                    .build()));

    assertTrue(message.contains("element \"fields\" > annotation > element \"x\""), message);
  }

  @Test
  void errorNamesTheFailingValueByPositionAndType() {
    recordbuf.JavaAnnotation proto = annotation(KEY, named("x").setChar("ab").build());

    String message =
        String.valueOf(
            assertThrows(
                    IllegalStateException.class,
                    () -> JavaAnnotation.from(OPTION, ELEMENT, 2, proto))
                .getMessage());

    assertTrue(
        message.startsWith(OPTION + " on " + ELEMENT + " is invalid at value 2 (" + KEY + ")"),
        message);
    assertTrue(message.contains("value 2 (" + KEY + ") > element \"x\": "), message);
  }

  @Test
  void errorOnAValueWithoutATypeNamesItByPosition() {
    assertTrue(errorOf(annotation("")).contains("is invalid at value 1 > type: "));
  }

  @Test
  void nestedAnnotationWithAnInvalidTypeNamesThePathToIt() {
    String message =
        errorOf(annotation(KEY, named("fields").setAnnotation(annotation("FieldSet")).build()));

    assertTrue(message.contains("element \"fields\" > annotation > type"), message);
  }

  // ---- names javac would read differently from the option ----

  @Test
  void typeWithADollarSignFailsAskingForTheCanonicalName() {
    for (String type : List.of("a.b.Foo$Bar", "a.b.$Foo", "a.b.Foo$$Bar")) {
      String message = errorOf(annotation(type));

      assertTrue(message.contains("\"" + type + "\""), message);
      assertTrue(message.contains("Outer.Inner"), message);
    }
  }

  @Test
  void classLiteralAndEnumTypeWithADollarSignFail() {
    String classLiteral =
        errorOf(annotation("a.b.C", named("using").setClass_("a.b.Outer$Inner").build()));
    String enumType =
        errorOf(
            annotation(
                "a.b.C",
                named("shape")
                    .setEnum(EnumConstant.newBuilder().setType("a.b.Json$Shape").setConstant("A"))
                    .build()));

    assertTrue(classLiteral.contains("element \"using\""), classLiteral);
    assertTrue(classLiteral.contains("'$' is not allowed"), classLiteral);
    assertTrue(enumType.contains("element \"shape\" > enum"), enumType);
    assertTrue(enumType.contains("'$' is not allowed"), enumType);
  }

  @Test
  void nameWithACharacterJavaIgnoresFails() {
    // A zero-width space, a soft hyphen, a right-to-left override and a control character: javac
    // drops each from an identifier, so "fie<ZWSP>lds" would be the element "fields".
    String element = errorOf(annotation("a.b.C", named("fie\u200Blds").setInt(1).build()));
    String constant =
        errorOf(
            annotation(
                "a.b.C",
                named("shape")
                    .setEnum(EnumConstant.newBuilder().setType("a.b.Shape").setConstant("A\u00ADB"))
                    .build()));
    String type = errorOf(annotation("a.b.Ta\u202Eg"));
    String control = errorOf(annotation("a.b.C", named("x\u0001").setInt(1).build()));

    assertTrue(element.contains("an element name holds U+200B"), element);
    assertTrue(constant.contains("an enum constant holds U+00AD"), constant);
    assertTrue(type.contains("the type name holds U+202E"), type);
    assertTrue(control.contains("holds U+0001"), control);
  }

  @Test
  void typeNamedWithAWordATypeCannotHaveFails() {
    for (String word : List.of("var", "record", "yield", "sealed", "permits")) {
      String message = errorOf(annotation("a.b." + word));

      assertTrue(message.contains("a type cannot be named '" + word + "'"), message);
    }
    String classLiteral = errorOf(annotation("a.b.C", named("using").setClass_("a.b.var").build()));
    assertTrue(classLiteral.contains("a type cannot be named 'var'"), classLiteral);
  }

  @Test
  void wordATypeCannotHaveIsFineAsAPackageOrElementName() {
    JavaAnnotation a = from(annotation("a.record.Tag", named("var").setInt(1).build()));

    assertEquals(TypeRef.of("a.record.Tag"), a.type());
    assertEquals("var", a.elements().get(0).name());
  }

  // ---- arrays of one kind ----

  @Test
  void arrayWithItemsOfDifferentKindsFails() {
    String message =
        errorOf(
            annotation(
                "a.b.C",
                named("names")
                    .setArray(
                        AnnotationArray.newBuilder()
                            .addValue(string("a"))
                            .addValue(string("b"))
                            .addValue(AnnotationValue.newBuilder().setInt(3)))
                    .build()));

    assertTrue(message.contains("element \"names\" > item 3"), message);
    assertTrue(message.contains("item 1 is a string and item 3 is an int"), message);
  }

  @Test
  void arrayOfIntsAndLongsIsTwoKindsToo() {
    String message =
        errorOf(
            annotation(
                "a.b.C",
                array(
                    AnnotationValue.newBuilder().setLong(1).build(),
                    AnnotationValue.newBuilder().setInt(2).build())));

    assertTrue(message.contains("item 1 is a long and item 2 is an int"), message);
  }
}
