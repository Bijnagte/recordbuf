package bijnagte.recordbuf.graphql;

import bijnagte.recordbuf.json.InlineOneof;
import bijnagte.recordbuf.json.JsonViolations;
import graphql.GraphQLContext;
import graphql.GraphqlErrorException;
import graphql.schema.CoercingSerializeException;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLArgument;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInputType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLType;
import graphql.schema.GraphQLTypeUtil;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.cfg.ContextAttributes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a GraphQL input argument into the recordbuf record it describes, so a data fetcher needs no
 * mapping code:
 *
 * <pre>{@code
 * Pet pet = Inputs.argument(env, "input", Pet.class);
 * }</pre>
 *
 * <p>graphql-java hands an input object to a fetcher as a map of values its scalars already parsed.
 * The record is then read through its own Jackson surface, which owns {@code json_name}, the format
 * types, the temporal forms, oneof selection and constraint reporting. The GraphQL shape and the
 * Jackson shape differ in two places, so the value is first walked alongside its input type and
 * rewritten into plain maps, lists, strings and numbers:
 *
 * <ul>
 *   <li>an input object marked {@code @oneOf} is replaced by its one set member, placed flat in the
 *       parent object (the discriminator-free oneof form); with no member set the oneof stays
 *       absent;
 *   <li>a list of input objects marked {@code @recordbufMapEntry} becomes an object keyed by each
 *       entry's {@code key}, the later entry winning a duplicate key;
 *   <li>every scalar leaf is rendered through its own scalar's serialize, which produces the text
 *       or number the Jackson surface reads (a {@code Date} becomes {@code "2020-02-29"}); an enum
 *       goes by its name;
 *   <li>the placeholder field {@code _} of an input type with no fields is dropped.
 * </ul>
 *
 * <p>A {@code DateTime} keeps the offset it was sent with. An {@link java.time.Instant} field reads
 * it as the same instant (the offset is dropped, as the record could not hold it); a {@code
 * java_type} {@code OffsetDateTime} field keeps it.
 *
 * <p>A value the record cannot hold is never defaulted: it fails with a {@link
 * GraphqlErrorException}. Its message names the input path from the argument name, such as {@code
 * input.ownerId} or {@code input.pets[1].ownerId}, and its {@code inputPaths} extension lists those
 * paths. A path is where Jackson finds the problem in the record's JSON shape, so it follows that
 * shape rather than the input's: a {@code @oneOf} member appears directly under its parent (without
 * the oneof field's own segment, as in {@code input.phone.number}) and a map value appears by key
 * (as in {@code input.labels[k].street}) instead of by entry index. A problem found while the value
 * is walked, before the record is read, keeps the input's own shape, with the entry index. With
 * plain graphql-java, a data fetcher lets it propagate and it is reported as a field error with the
 * field's path and location. Spring for GraphQL instead hides unhandled exceptions behind an
 * internal error, so a Spring app maps {@code GraphqlErrorException} in its exception resolver
 * (match the outer exception: its cause is the underlying violation, without the input path).
 *
 * <p>Only what Jackson enforces is checked here ({@code not_null} and anything a value cannot be
 * read as). Bean Validation constraints such as {@code not_empty} need the application's {@code
 * Validator}, as on every other surface.
 */
public final class Inputs {

  /** The applied directive that marks a map entry input type. */
  private static final String MAP_ENTRY_DIRECTIVE = "recordbufMapEntry";

  /** The field of an input type that has no fields of its own; it carries no data. */
  private static final String PLACEHOLDER_FIELD = "_";

  private static final String INPUT_PATHS = "inputPaths";

  /** Reads each member of a oneof under its own name, as {@link Walker} leaves it. */
  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .defaultAttributes(
              ContextAttributes.getEmpty().withSharedAttribute(InlineOneof.MEMBERS_NESTED, true))
          .build();

  private Inputs() {}

  /**
   * Reads the argument {@code name} of the field being fetched into {@code recordClass}.
   *
   * @param env the fetcher's environment; the argument's declared type comes from its field
   *     definition
   * @param name the argument name
   * @param recordClass the generated record the argument's input type was generated from
   * @param <T> the record type
   * @return the record, or {@code null} when the argument was omitted or {@code null}
   * @throws GraphqlErrorException when the value cannot be held by the record
   * @throws IllegalArgumentException when the field declares no such argument
   */
  public static <T> @Nullable T argument(
      DataFetchingEnvironment env, String name, Class<T> recordClass) {
    GraphQLArgument declared = env.getFieldDefinition().getArgument(name);
    if (declared == null) {
      throw new IllegalArgumentException(
          "field " + env.getFieldDefinition().getName() + " declares no argument " + name);
    }
    Object value = env.getArgument(name);
    if (value == null) {
      return null;
    }
    return read(
        name, value, declared.getType(), recordClass, env.getGraphQlContext(), env.getLocale());
  }

  /**
   * Reads an input value into {@code recordClass}, with no data fetching environment.
   *
   * @param value the value graphql-java delivered for an input of {@code type}
   * @param type the input type of {@code value}, which is what the walk follows
   * @param recordClass the generated record the input type was generated from
   * @param <T> the record type
   * @return the record, or {@code null} when {@code value} is {@code null}
   * @throws GraphqlErrorException when the value cannot be held by the record; the message names
   *     the path from the input's root
   */
  public static <T> @Nullable T read(
      @Nullable Object value, GraphQLInputType type, Class<T> recordClass) {
    if (value == null) {
      return null;
    }
    return read("input", value, type, recordClass, GraphQLContext.getDefault(), Locale.ROOT);
  }

  private static <T> T read(
      String root,
      Object value,
      GraphQLType type,
      Class<T> recordClass,
      GraphQLContext context,
      Locale locale) {
    Object reshaped = new Walker(context, locale).reshape(root, value, type);
    try {
      return MAPPER.convertValue(reshaped, recordClass);
    } catch (JacksonException e) {
      throw failure(root, JsonViolations.translate(e));
    }
  }

  /**
   * Converts {@code value}, a map of JSON values, into {@code recordClass} with the mapper that
   * reads arguments, without the schema-driven reshape: the representation of an entity keyed by an
   * id view is already the view's flat JSON shape.
   *
   * @throws RuntimeException the violation the value is, as {@link JsonViolations} translates it
   */
  static <T> T convert(Object value, Class<T> recordClass) {
    try {
      return MAPPER.convertValue(value, recordClass);
    } catch (JacksonException e) {
      throw JsonViolations.translate(e);
    }
  }

  private static GraphqlErrorException failure(String root, RuntimeException translated) {
    List<String> paths = new ArrayList<>();
    String message;
    if (translated instanceof ConstraintViolationException violations) {
      List<String> parts = new ArrayList<>();
      for (ConstraintViolation<?> violation : violations.getConstraintViolations()) {
        String path = join(root, violation.getPropertyPath().toString());
        paths.add(path);
        parts.add(path + ": " + violation.getMessage());
      }
      message = String.join("; ", parts);
    } else {
      paths.add(root);
      String detail =
          translated instanceof JacksonException jackson
              ? jackson.getOriginalMessage()
              : translated.getMessage();
      message = root + ": " + detail;
    }
    return error(message, paths, translated);
  }

  private static GraphqlErrorException error(
      String message, List<String> paths, @Nullable Throwable cause) {
    GraphqlErrorException.Builder builder = GraphqlErrorException.newErrorException();
    builder.message(message);
    builder.extensions(Map.of(INPUT_PATHS, paths));
    if (cause != null) {
      builder.cause(cause);
    }
    return builder.build();
  }

  private static String join(String root, String path) {
    if (path.isEmpty()) {
      return root;
    }
    return path.startsWith("[") ? root + path : root + "." + path;
  }

  /** Rewrites one argument value along its input type; see {@link Inputs}. */
  private static final class Walker {
    private final GraphQLContext context;
    private final Locale locale;

    Walker(GraphQLContext context, Locale locale) {
      this.context = context;
      this.locale = locale;
    }

    @Nullable Object reshape(String path, @Nullable Object value, GraphQLType type) {
      if (value == null) {
        return null;
      }
      GraphQLType unwrapped = GraphQLTypeUtil.unwrapNonNull(type);
      if (unwrapped instanceof GraphQLList list) {
        return reshapeList(path, value, list);
      }
      if (unwrapped instanceof GraphQLInputObjectType object) {
        return reshapeObject(path, value, object);
      }
      if (unwrapped instanceof GraphQLEnumType enumType) {
        return render(path, () -> enumType.serialize(value, context, locale));
      }
      if (unwrapped instanceof GraphQLScalarType scalar) {
        return render(path, () -> scalar.getCoercing().serialize(value, context, locale));
      }
      throw error(
          path + ": cannot read a value of type " + GraphQLTypeUtil.simplePrint(unwrapped),
          List.of(path),
          null);
    }

    private static @Nullable Object render(String path, Supplier<@Nullable Object> serialize) {
      try {
        return serialize.get();
      } catch (CoercingSerializeException e) {
        throw error(path + ": " + e.getMessage(), List.of(path), e);
      }
    }

    private Object reshapeList(String path, Object value, GraphQLList list) {
      if (!(value instanceof Collection<?> elements)) {
        throw error(path + ": expected a list", List.of(path), null);
      }
      GraphQLType elementType = list.getWrappedType();
      if (GraphQLTypeUtil.unwrapNonNull(elementType) instanceof GraphQLInputObjectType entry
          && entry.getAppliedDirective(MAP_ENTRY_DIRECTIVE) != null) {
        return reshapeMap(path, elements, entry);
      }
      List<@Nullable Object> out = new ArrayList<>(elements.size());
      int index = 0;
      for (Object element : elements) {
        out.add(reshape(path + "[" + index + "]", element, elementType));
        index++;
      }
      return out;
    }

    private Map<String, Object> reshapeMap(
        String path, Collection<?> entries, GraphQLInputObjectType entryType) {
      GraphQLInputObjectField keyField = entryType.getField("key");
      GraphQLInputObjectField valueField = entryType.getField("value");
      if (keyField == null || valueField == null) {
        throw error(
            path
                + ": map entry type "
                + entryType.getName()
                + " needs a key field and a value field",
            List.of(path),
            null);
      }
      Map<String, Object> out = new LinkedHashMap<>();
      int index = 0;
      for (Object entry : entries) {
        String entryPath = path + "[" + index + "]";
        index++;
        if (!(entry instanceof Map<?, ?> fields)) {
          throw error(entryPath + ": expected a map entry", List.of(entryPath), null);
        }
        Object key = reshape(entryPath + ".key", fields.get("key"), keyField.getType());
        if (key == null) {
          throw error(entryPath + ".key: a map key is required", List.of(entryPath + ".key"), null);
        }
        Object value = reshape(entryPath + ".value", fields.get("value"), valueField.getType());
        if (value == null) {
          throw error(
              entryPath + ".value: a map value is required", List.of(entryPath + ".value"), null);
        }
        out.put(String.valueOf(key), value);
      }
      return out;
    }

    private Map<String, @Nullable Object> reshapeObject(
        String path, Object value, GraphQLInputObjectType type) {
      if (!(value instanceof Map<?, ?> fields)) {
        throw error(path + ": expected an object", List.of(path), null);
      }
      Map<String, @Nullable Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> field : fields.entrySet()) {
        String name = String.valueOf(field.getKey());
        if (name.equals(PLACEHOLDER_FIELD)) {
          continue;
        }
        GraphQLInputObjectField declared = type.getField(name);
        if (declared == null) {
          throw error(
              join(path, name) + ": " + type.getName() + " has no field " + name,
              List.of(join(path, name)),
              null);
        }
        String fieldPath = join(path, name);
        if (GraphQLTypeUtil.unwrapNonNull(declared.getType())
                instanceof GraphQLInputObjectType oneof
            && oneof.isOneOf()) {
          flattenOneof(fieldPath, field.getValue(), oneof, out);
        } else {
          out.put(name, reshape(fieldPath, field.getValue(), declared.getType()));
        }
      }
      return out;
    }

    /**
     * Puts the one set member of a {@code @oneOf} value into {@code parent}; none leaves it out.
     */
    private void flattenOneof(
        String path,
        @Nullable Object value,
        GraphQLInputObjectType oneof,
        Map<String, @Nullable Object> parent) {
      if (value == null) {
        return;
      }
      if (!(value instanceof Map<?, ?> members)) {
        throw error(path + ": expected an object", List.of(path), null);
      }
      for (Map.Entry<?, ?> member : members.entrySet()) {
        String name = String.valueOf(member.getKey());
        GraphQLInputObjectField declared = oneof.getField(name);
        if (declared == null || member.getValue() == null) {
          continue;
        }
        parent.put(name, reshape(join(path, name), member.getValue(), declared.getType()));
      }
    }
  }
}
