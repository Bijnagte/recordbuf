package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Type-use annotations on a type argument, with the imports they and the argument need. */
class AnnotatedTypeArgumentTest {

  private static final TypeRef.Named LIST = TypeRef.named("java.util", "List");
  private static final TypeRef INSTANT = TypeRef.of("java.time.Instant");
  private static final TypeRef PAST = TypeRef.of("v.Past");
  private static final TypeRef.Named HOLDER = TypeRef.named("p", "Holder");

  private static final TypeRef PAST_INSTANTS =
      LIST.withGenerics(
          new TypeRef.Annotated(
              List.of(J.annotation(PAST, J.arg("message", J.str("m")))), INSTANT));

  private static String render(RecordSpec record) {
    return SourceRenderer.render(J.javaFile("p", record, Set.of())).replaceAll("\\s+", " ");
  }

  @Test
  void theAnnotationPrecedesTheArgumentAndBothAreImported() {
    String out =
        render(J.record(HOLDER).component(J.component(PAST_INSTANTS, "at").build()).build());

    assertTrue(out.contains("List<@Past(message=\"m\") Instant> at"), out);
    assertTrue(out.contains("import java.time.Instant;"), out);
    assertTrue(out.contains("import v.Past;"), out);
  }

  @Test
  void aCollidedArgumentIsAnnotatedOnItsSimpleName() {
    String out =
        render(
            J.record(HOLDER)
                .component(J.component(PAST_INSTANTS, "at").build())
                .component(J.component(TypeRef.of("q.Instant"), "other").build())
                .build());

    assertTrue(out.contains("List<java.time.@Past(message=\"m\") Instant> at"), out);
    assertFalse(out.contains("import java.time.Instant;"), out);
  }
}
