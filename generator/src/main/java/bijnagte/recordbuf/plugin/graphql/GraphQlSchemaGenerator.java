package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import graphql.language.Argument;
import graphql.language.AstPrinter;
import graphql.language.BooleanValue;
import graphql.language.Description;
import graphql.language.Directive;
import graphql.language.Document;
import graphql.language.EnumTypeDefinition;
import graphql.language.EnumValueDefinition;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ListType;
import graphql.language.NonNullType;
import graphql.language.ObjectTypeDefinition;
import graphql.language.StringValue;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import graphql.language.Value;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Writes the {@code .graphqls} schema of one proto file: object types for its messages, enum types
 * for its enums, interfaces for its views, and the unions, wrapper types and map entry types its
 * oneofs and maps introduce, plus the input types of the messages that emit one. The SDL is built
 * as a graphql-java language AST ({@link Document} of type definitions) from the {@link
 * GraphQlModel} and printed with {@link AstPrinter}; it is not Java, so it does not go through the
 * codegen AST. A {@code GraphQLSchema} and {@code SchemaPrinter} are not used: a per-file schema
 * has no {@code Query} root and names types that other files define.
 *
 * <p>The order is deterministic: enums, then the view interfaces, then messages in declaration
 * order with each nested message after its parent, then each union followed by its wrapper types,
 * then the map entry types, then the input types, the oneof input objects and the map entry input
 * types. The shared scalar definitions and the federation {@code @link} are not repeated per file;
 * they ship once in the {@code :recordbuf-graphql} resources.
 */
public final class GraphQlSchemaGenerator {

  private GraphQlSchemaGenerator() {}

  /**
   * The schema text of {@code file}.
   *
   * @param table the request's type table
   * @return the SDL, ending in a newline
   * @throws IllegalStateException when the file cannot be expressed as a valid GraphQL schema
   */
  public static String generate(ProtoFile file, FileTable table) {
    return generate(file, table, Set.of());
  }

  /**
   * As {@link #generate(ProtoFile, FileTable)}, leaving the Java types in {@code plainTypes} as
   * {@code String}.
   */
  public static String generate(ProtoFile file, FileTable table, Set<String> plainTypes) {
    return generate(file, table, plainTypes, GraphQlInputs.none());
  }

  /**
   * As {@link #generate(ProtoFile, FileTable, Set)}, with the request's input index: the file also
   * defines the input types of its messages that emit one, and no object type for a message that
   * does not emit a regular type.
   */
  public static String generate(
      ProtoFile file, FileTable table, Set<String> plainTypes, GraphQlInputs graphqlInputs) {
    return render(file, GraphQlModel.of(file, table, plainTypes, graphqlInputs));
  }

  static String render(ProtoFile file, GraphQlModel model) {
    // AstPrinter does not print AST comments, so the two header comment lines are written here.
    return "# "
        + GeneratedFiles.MARKER
        + "\n# Proto: "
        + file.fileName()
        + "\n\n"
        + AstPrinter.printAst(document(model));
  }

  private static Document document(GraphQlModel model) {
    Document.Builder document = Document.newDocument();
    for (GraphQlModel.EnumDecl e : model.enums()) {
      document.definition(enumType(e));
    }
    for (GraphQlModel.InterfaceDecl i : model.interfaces()) {
      document.definition(interfaceType(i));
    }
    for (GraphQlModel.ObjectDecl o : model.objects()) {
      document.definition(objectType(o));
    }
    for (GraphQlModel.UnionDecl u : model.unions()) {
      document.definition(unionType(u));
      for (GraphQlModel.UnionCase c : u.cases()) {
        if (c.wrapperType()) {
          document.definition(wrapperType(c));
        }
      }
    }
    for (GraphQlModel.EntryDecl e : model.entries()) {
      document.definition(entryType(e));
    }
    for (GraphQlModel.InputDecl i : model.inputs()) {
      document.definition(inputType(i));
    }
    for (GraphQlModel.InputOneofDecl o : model.inputOneofs()) {
      document.definition(oneofInputType(o));
    }
    for (GraphQlModel.EntryDecl e : model.inputEntries()) {
      document.definition(entryInputType(e));
    }
    return document.build();
  }

  private static EnumTypeDefinition enumType(GraphQlModel.EnumDecl e) {
    EnumTypeDefinition.Builder type =
        EnumTypeDefinition.newEnumTypeDefinition()
            .name(e.name())
            .description(description(e.model().comment()));
    for (Enum.EnumConstant c : e.model().constants()) {
      type.enumValueDefinition(
          EnumValueDefinition.newEnumValueDefinition()
              .name(c.name())
              .description(description(c.comment()))
              .directives(deprecatedIf(c.deprecated()))
              .build());
    }
    return type.build();
  }

  private static ObjectTypeDefinition objectType(GraphQlModel.ObjectDecl o) {
    ObjectTypeDefinition.Builder type =
        ObjectTypeDefinition.newObjectTypeDefinition()
            .name(o.name())
            .description(description(o.message().comment()));
    for (String implemented : o.interfaces()) {
      type.implementz(named(implemented));
    }
    GraphQlModel.EntityDecl entity = o.entity();
    if (entity != null) {
      type.directive(keyDirective(entity));
    }
    for (GraphQlModel.Slot slot : o.slots()) {
      type.fieldDefinition(slotField(slot));
    }
    return type.build();
  }

  private static InterfaceTypeDefinition interfaceType(GraphQlModel.InterfaceDecl i) {
    InterfaceTypeDefinition.Builder type =
        InterfaceTypeDefinition.newInterfaceTypeDefinition()
            .name(i.name())
            .description(description(i.view().comment()));
    for (String implemented : i.interfaces()) {
      type.implementz(named(implemented));
    }
    for (GraphQlModel.Slot slot : i.slots()) {
      type.definition(slotField(slot));
    }
    return type.build();
  }

  private static Directive keyDirective(GraphQlModel.EntityDecl entity) {
    Directive.Builder key =
        Directive.newDirective()
            .name("key")
            .argument(argument("fields", StringValue.of(entity.fields())));
    if (!entity.resolvable()) {
      key.argument(argument("resolvable", BooleanValue.of(false)));
    }
    return key.build();
  }

  private static Argument argument(String name, Value<?> value) {
    return Argument.newArgument().name(name).value(value).build();
  }

  private static FieldDefinition slotField(GraphQlModel.Slot slot) {
    boolean deprecated =
        switch (slot) {
          case GraphQlModel.PlainSlot p -> p.field().deprecated();
          case GraphQlModel.MapSlot m -> m.field().deprecated();
          // The edge is declared on the id field, and goes away with it.
          case GraphQlModel.EdgeSlot e -> e.idField().deprecated();
          case GraphQlModel.UnionSlot _, GraphQlModel.PlaceholderSlot _ -> false;
        };
    return field(slot.name(), slotType(slot), slot.comment())
        .transform(f -> f.directives(deprecatedIf(deprecated)));
  }

  /** The {@code @deprecated} directive, without a reason because a proto option has none. */
  private static List<Directive> deprecatedIf(boolean deprecated) {
    return deprecated ? List.of(Directive.newDirective().name("deprecated").build()) : List.of();
  }

  private static Type<?> slotType(GraphQlModel.Slot slot) {
    return switch (slot) {
      case GraphQlModel.PlainSlot p -> plainType(p);
      case GraphQlModel.MapSlot m ->
          nullableIf(m.throughNullableView(), list(nonNull(named(m.entry().name()))));
      case GraphQlModel.EdgeSlot e ->
          e.many()
              ? nullableIf(e.throughNullableView(), list(named(e.targetType())))
              : named(e.targetType());
      case GraphQlModel.UnionSlot u -> named(u.union().name());
      case GraphQlModel.PlaceholderSlot p -> named("Boolean");
    };
  }

  private static Type<?> plainType(GraphQlModel.PlainSlot p) {
    Type<?> leaf = leafType(p.leaf());
    if (p.field().isRepeated()) {
      return nullableIf(p.throughNullableView(), list(nonNull(leaf)));
    }
    boolean mayBeNull = p.field().isNullable() && !isNotNull(p.field());
    return nullableIf(mayBeNull || p.throughNullableView(), leaf);
  }

  /** Whether {@code f} is {@code not_null}: its record cannot be made without a value for it. */
  private static boolean isNotNull(Field f) {
    Constraints constraints = f.constraints();
    return constraints != null && constraints.notNull();
  }

  /** {@code type} as is when {@code nullable}, else non-null. */
  private static Type<?> nullableIf(boolean nullable, Type<?> type) {
    return nullable ? type : nonNull(type);
  }

  /** The GraphQL type of one element: its named type, or the path list a field mask maps to. */
  private static Type<?> leafType(GraphQlModel.Leaf leaf) {
    Type<?> named = named(leaf.type());
    return leaf.fieldMask() ? list(nonNull(named)) : named;
  }

  private static UnionTypeDefinition unionType(GraphQlModel.UnionDecl u) {
    UnionTypeDefinition.Builder type = UnionTypeDefinition.newUnionTypeDefinition().name(u.name());
    for (GraphQlModel.UnionCase c : u.cases()) {
      type.memberType(named(c.typeName()));
    }
    return type.build();
  }

  private static ObjectTypeDefinition wrapperType(GraphQlModel.UnionCase c) {
    return ObjectTypeDefinition.newObjectTypeDefinition()
        .name(c.typeName())
        .fieldDefinition(field("value", nonNull(leafType(c.valueLeaf())), null))
        .build();
  }

  private static ObjectTypeDefinition entryType(GraphQlModel.EntryDecl e) {
    Type<?> value = leafType(e.valueLeaf());
    return ObjectTypeDefinition.newObjectTypeDefinition()
        .name(e.name())
        .fieldDefinition(field("key", nonNull(leafType(e.keyLeaf())), null))
        .fieldDefinition(field("value", e.valueNonNull() ? nonNull(value) : value, null))
        .build();
  }

  // --- input types ---

  private static InputObjectTypeDefinition inputType(GraphQlModel.InputDecl i) {
    InputObjectTypeDefinition.Builder type =
        InputObjectTypeDefinition.newInputObjectDefinition()
            .name(i.name())
            .description(description(i.message().comment()));
    for (GraphQlModel.InputSlot slot : i.slots()) {
      boolean deprecated =
          switch (slot) {
            case GraphQlModel.InputPlainSlot p -> p.field().deprecated();
            case GraphQlModel.InputMapSlot m -> m.field().deprecated();
            case GraphQlModel.InputOneofSlot _, GraphQlModel.InputPlaceholderSlot _ -> false;
          };
      type.inputValueDefinition(
          inputField(slot.name(), inputSlotType(slot), slot.comment(), deprecated));
    }
    return type.build();
  }

  /** Every input field is nullable, so it can be omitted, unless it is {@code not_null}. */
  private static Type<?> inputSlotType(GraphQlModel.InputSlot slot) {
    return switch (slot) {
      case GraphQlModel.InputPlainSlot p -> inputPlainType(p);
      case GraphQlModel.InputMapSlot m -> list(nonNull(named(m.entry().name())));
      case GraphQlModel.InputOneofSlot o -> named(o.oneof().name());
      case GraphQlModel.InputPlaceholderSlot p -> named("Boolean");
    };
  }

  private static Type<?> inputPlainType(GraphQlModel.InputPlainSlot p) {
    Type<?> leaf = leafType(p.leaf());
    Type<?> type = p.field().isRepeated() ? list(nonNull(leaf)) : leaf;
    return nullableIf(!isNotNull(p.field()) || p.throughNullableView(), type);
  }

  private static InputObjectTypeDefinition oneofInputType(GraphQlModel.InputOneofDecl o) {
    InputObjectTypeDefinition.Builder type =
        InputObjectTypeDefinition.newInputObjectDefinition()
            .name(o.name())
            .directive(Directive.newDirective().name("oneOf").build());
    for (GraphQlModel.InputOneofMember m : o.members()) {
      type.inputValueDefinition(
          inputField(m.name(), leafType(m.leaf()), m.field().comment(), m.field().deprecated()));
    }
    return type.build();
  }

  private static InputObjectTypeDefinition entryInputType(GraphQlModel.EntryDecl e) {
    Type<?> value = leafType(e.valueLeaf());
    return InputObjectTypeDefinition.newInputObjectDefinition()
        .name(e.name())
        .directive(Directive.newDirective().name("recordbufMapEntry").build())
        .inputValueDefinition(inputField("key", nonNull(leafType(e.keyLeaf())), null, false))
        .inputValueDefinition(
            inputField("value", e.valueNonNull() ? nonNull(value) : value, null, false))
        .build();
  }

  /** A required input field cannot be deprecated: GraphQL rejects the directive on it. */
  private static InputValueDefinition inputField(
      String name, Type<?> type, @Nullable String comment, boolean deprecated) {
    return InputValueDefinition.newInputValueDefinition()
        .name(name)
        .type(type)
        .description(description(comment))
        .directives(deprecatedIf(deprecated && !(type instanceof NonNullType)))
        .build();
  }

  private static FieldDefinition field(String name, Type<?> type, @Nullable String comment) {
    return FieldDefinition.newFieldDefinition()
        .name(name)
        .type(type)
        .description(description(comment))
        .build();
  }

  private static TypeName named(String name) {
    return TypeName.newTypeName(name).build();
  }

  private static ListType list(Type<?> element) {
    return ListType.newListType(element).build();
  }

  private static NonNullType nonNull(Type<?> type) {
    return NonNullType.newNonNullType(type).build();
  }

  /**
   * {@code comment} as a block-string description; {@code null} for a blank comment. Each line
   * loses the one space protoc leaves after {@code //}, and a {@code """} in the text is escaped,
   * because the printer writes the content as given.
   */
  private static @Nullable Description description(@Nullable String comment) {
    if (comment == null || comment.isBlank()) {
      return null;
    }
    String content =
        comment
            .stripTrailing()
            .lines()
            .map(GraphQlSchemaGenerator::commentLine)
            .collect(Collectors.joining("\n"));
    return new Description(content, null, true);
  }

  private static String commentLine(String line) {
    String text = line.startsWith(" ") ? line.substring(1) : line;
    return text.stripTrailing().replace("\"\"\"", "\\\"\"\"");
  }
}
