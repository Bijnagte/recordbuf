package bijnagte.recordbuf.json;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.deser.std.StdDeserializer;

/**
 * Reading a oneof back from its flat JSON rendering (U7 of the 2026-11-20 Jackson plan). A
 * generated record writes the set member as a top-level property under the member's JSON name, next
 * to a discriminator property naming it ({@code {"name":"blue","choice":"name"}}); an unset oneof
 * writes neither. The record's generated {@code @JsonCreator} factory receives every member
 * property and the discriminator as parameters and asks {@link #select} which member is set.
 */
public final class JsonOneof {

  /**
   * What {@link DiscriminatorDeserializer} gives for a name that the mapper keeps, so that the
   * creator sees a property. Compared by identity: no text in the JSON is this object.
   */
  @SuppressWarnings("StringOperationCanBeSimplified") // A string of its own.
  private static final String KEPT = new String("(kept)");

  private JsonOneof() {}

  /**
   * On the parameter of a record's creator that takes a oneof's discriminator: the JSON names of
   * the members. A mapper with {@link RecordbufJsonModule#keepUnknowns} then keeps another name and
   * reads the oneof as not set. Any other mapper passes it to {@link #select}, which fails.
   */
  @Target(ElementType.PARAMETER)
  @Retention(RetentionPolicy.RUNTIME)
  @JacksonAnnotationsInside
  @JsonDeserialize(using = DiscriminatorDeserializer.class)
  public @interface Discriminator {

    /** The JSON names of the members. */
    String[] value();

    /** The other names that the discriminator may have. */
    Alias[] aliases() default {};
  }

  /** Another name of a oneof's member ({@code recordbuf.json_alias}). */
  @Target({})
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Alias {

    /** The name to read. */
    String name();

    /** The JSON name of the member. */
    String member();
  }

  /** The members by their other names. */
  static Map<String, String> byAlias(Alias... aliases) {
    Map<String, String> members = new HashMap<>();
    for (Alias alias : aliases) {
      members.put(alias.name(), alias.member());
    }
    return members;
  }

  /** Reads the string that a {@link Discriminator} parameter takes. */
  public static final class DiscriminatorDeserializer extends StdDeserializer<String> {

    private final List<String> members;
    private final Map<String, String> aliases;
    private final @Nullable BeanProperty property;

    /** For Jackson, which then asks for the deserializer of the parameter at hand. */
    public DiscriminatorDeserializer() {
      this(List.of(), Map.of(), null);
    }

    private DiscriminatorDeserializer(
        List<String> members, Map<String, String> aliases, @Nullable BeanProperty property) {
      super(String.class);
      this.members = members;
      this.aliases = aliases;
      this.property = property;
    }

    @Override
    public ValueDeserializer<?> createContextual(
        DeserializationContext ctxt, @Nullable BeanProperty property) {
      Discriminator declared =
          property == null ? null : property.getAnnotation(Discriminator.class);
      return declared == null
          ? this
          : new DiscriminatorDeserializer(
              List.of(declared.value()), byAlias(declared.aliases()), property);
    }

    @Override
    public @Nullable String deserialize(JsonParser p, DeserializationContext ctxt) {
      String name = StringDeserializer.instance.deserialize(p, ctxt);
      return kept(p, ctxt, property, name, members, aliases);
    }
  }

  /**
   * The name of a member as {@link #select} takes it: its own when it was read by another, and
   * marked when only the mapper keeps it.
   */
  static @Nullable String kept(
      JsonParser p,
      DeserializationContext ctxt,
      @Nullable BeanProperty property,
      @Nullable String name,
      List<String> members,
      Map<String, String> aliases) {
    String member = name == null ? null : aliases.get(name);
    if (member != null) {
      return member;
    }
    return name != null
            && !members.contains(name)
            && KeepUnknowns.keepMember(p, ctxt, property, name, members)
        ? KEPT
        : name;
  }

  /**
   * The index of the set member, or {@code -1} when the oneof is unset.
   *
   * <p>With a discriminator, it must name one of {@code names} and exactly that member's value must
   * be present. Without one, at most one member value may be present (it is the set member). Any
   * other combination -- an unknown discriminator, a discriminator naming an absent member, or a
   * second member present -- is malformed input and fails.
   *
   * @param oneof the oneof's name, for the error message
   * @param discriminator the discriminator property's value, or {@code null} when absent
   * @param names the members' JSON names, in the same order as {@code values}
   * @param values the members' bound values, {@code null} for an absent property
   * @return the set member's index, or {@code -1} for an unset oneof
   * @throws IllegalArgumentException if the properties do not describe exactly one member (or none)
   */
  public static int select(
      String oneof,
      @Nullable String discriminator,
      List<String> names,
      @Nullable Object... values) {
    if (names.size() != values.length) {
      throw new IllegalArgumentException(
          "oneof " + oneof + ": " + names.size() + " names but " + values.length + " values");
    }
    List<String> present = new ArrayList<>();
    int set = -1;
    for (int i = 0; i < values.length; i++) {
      if (values[i] != null) {
        present.add(names.get(i));
        set = i;
      }
    }
    if (present.size() > 1) {
      throw new IllegalArgumentException(
          "oneof " + oneof + " has more than one member set: " + present);
    }
    if (discriminator == null) {
      return set;
    }
    if (isKept(discriminator)) {
      if (set >= 0) {
        throw new IllegalArgumentException(
            "oneof "
                + oneof
                + ": the discriminator names an unknown member but \""
                + names.get(set)
                + "\" is set");
      }
      return -1;
    }
    int named = names.indexOf(discriminator);
    if (named < 0) {
      throw new IllegalArgumentException(
          "oneof "
              + oneof
              + ": unknown member \""
              + discriminator
              + "\"; expected one of "
              + names);
    }
    if (set != named) {
      throw new IllegalArgumentException(
          "oneof "
              + oneof
              + ": the discriminator names \""
              + discriminator
              + "\" but "
              + (set < 0 ? "no member is set" : "\"" + names.get(set) + "\" is set"));
    }
    return set;
  }

  @SuppressWarnings("ReferenceEquality")
  private static boolean isKept(String discriminator) {
    return discriminator == KEPT;
  }
}
