package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The Javadoc of the record's compact constructor ({@link RecordSourceMapping}) carries one clause
 * per feature the record has, and the {@code @throws} tag exactly when a null component is a
 * constraint violation.
 */
final class CompactConstructorDocTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.core.compactdoc";

  private static final String LEAD =
      "Checks and normalizes the components on every"
          + " construction path (a direct {@code new}, the builder, the JSON creator and decode):";

  private static final String STRICT =
      " a null non-nullable or not_null component is a constraint violation,";

  private static final String COLLECTIONS =
      " null repeated and map components become immutable empty collections,";

  private static final String CARRIER = " and a null carrier becomes empty().";

  private static final String THROWS =
      " @throws jakarta.validation.ConstraintViolationException naming each null non-nullable or"
          + " not_null component";

  @Test
  void strictAndCollections_listBothClausesAndKeepTheThrowsTag() {
    String doc = compactConstructorDoc(false, plainString("label"), repeatedInt("counts"));

    assertEquals(LEAD + STRICT + COLLECTIONS + CARRIER + THROWS, doc);
  }

  @Test
  void strictOnly_listsTheConstraintClauseAndKeepsTheThrowsTag() {
    String doc = compactConstructorDoc(false, plainString("label"));

    assertEquals(LEAD + STRICT + CARRIER + THROWS, doc);
  }

  @Test
  void collectionsOnly_listsTheCollectionsClauseWithoutAThrowsTag() {
    String doc = compactConstructorDoc(false, repeatedInt("counts"));

    assertEquals(LEAD + COLLECTIONS + CARRIER, doc);
    assertFalse(doc.contains("@throws"), doc);
  }

  @Test
  void neither_listsOnlyTheCarrierClause() {
    String doc = compactConstructorDoc(false, primitiveInt("count"));

    assertEquals(LEAD + CARRIER, doc);
  }

  @Test
  void jackson_addsTheJsonExtrasClause() {
    String doc = compactConstructorDoc(true, plainString("label"));

    assertTrue(
        doc.contains(
            STRICT + " the retained-JSON-properties map becomes a fresh mutable map," + CARRIER),
        doc);
    assertTrue(doc.endsWith(THROWS), doc);
  }

  /** The compact constructor's doc: {@code *} prefixes dropped, lines joined by a space. */
  private static String compactConstructorDoc(boolean jackson, Field... fields) {
    Message m =
        Message.builder()
            .name("Holder")
            .type(TypeRef.named(PKG, "Holder"))
            .fields(List.of(fields))
            .build();
    String src =
        SourceRenderer.render(
            J.javaFile(
                PKG, RecordSourceMapping.toSourceWithCodec(m, "test.proto", jackson), Set.of()),
            Formatter.IDENTITY);
    int ctor = src.indexOf("public Holder {");
    int open = src.lastIndexOf("/**", ctor);
    String comment = src.substring(open + 3, src.indexOf("*/", open));
    StringBuilder joined = new StringBuilder();
    for (String line : comment.strip().lines().toList()) {
      String text = line.strip().replaceFirst("^\\*\\s?", "");
      if (!text.isEmpty()) {
        joined.append(joined.isEmpty() ? "" : " ").append(text);
      }
    }
    return joined.toString();
  }

  private static Field plainString(String name) {
    return field(name, FieldLabel.OPTIONAL, FieldTestShapes.scalar("string"), TypeRef.STRING);
  }

  private static Field primitiveInt(String name) {
    return field(name, FieldLabel.OPTIONAL, FieldTestShapes.scalar("int32"), TypeRef.Primitive.INT);
  }

  private static Field repeatedInt(String name) {
    return field(
        name,
        FieldLabel.REPEATED,
        FieldTestShapes.scalar("int32"),
        TypeRefs.LIST.withGenerics(TypeRef.INTEGER));
  }

  private static Field field(
      String name, FieldLabel label, FieldShape.ElementShape shape, TypeRef type) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(1)
        .label(label)
        .shape(shape)
        .type(type)
        .jsonName(name)
        .build();
  }
}
