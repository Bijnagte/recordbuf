package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.ProtobufEnum;
import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Collection;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Leaves a property out of the JSON when it has the default of its protobuf type ({@code
 * recordbuf.json_omit_default}): zero, false, empty, or the zero constant of an enum.
 */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = JsonOmitDefault.Filter.class)
public @interface JsonOmitDefault {

  /** Equal to every default, which is how Jackson asks a filter what to leave out. */
  final class Filter {

    /** For Jackson. */
    public Filter() {}

    @Override
    public boolean equals(@Nullable Object value) {
      return switch (value) {
        case null -> true;
        case ProtobufEnum e -> e.getNumber() == 0;
        case Boolean b -> !b;
        // Negative zero is not the default.
        case Double d -> Double.doubleToRawLongBits(d) == 0;
        case Float f -> Float.floatToRawIntBits(f) == 0;
        case Number n -> n.longValue() == 0;
        case String s -> s.isEmpty();
        case Bytes b -> b.isEmpty();
        case byte[] b -> b.length == 0;
        case Collection<?> c -> c.isEmpty();
        case Map<?, ?> m -> m.isEmpty();
        default -> false;
      };
    }

    @Override
    public int hashCode() {
      return 0;
    }
  }
}
