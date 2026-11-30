package bijnagte.recordbuf.fixture.graphql;

import bijnagte.recordbuf.graphql.GraphQlFileWiring;
import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.language.Document;
import graphql.language.Node;
import graphql.language.NodeTraverser;
import graphql.language.NodeVisitorStub;
import graphql.language.TypeName;
import graphql.parser.Parser;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.util.TraversalControl;
import graphql.util.TraverserContext;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.dataloader.DataLoaderRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test support for the GraphQL fixtures: finds the generated {@code .graphqls} files on the
 * classpath, loads each file's generated wiring by naming convention, and builds executable schemas
 * out of a file, its cross-file dependencies and the runtime scalars.
 */
final class GraphQlSchemas {

  private static final JsonMapper JSON = new JsonMapper();

  /**
   * Types every schema has without a declaration: the GraphQL built-ins and the runtime scalars.
   */
  private static final Set<String> BUILT_IN_TYPES =
      Set.of(
          "String",
          "Int",
          "Float",
          "Boolean",
          "ID",
          "Long",
          "DateTime",
          "Duration",
          "Bytes",
          "JSON",
          "Date",
          "LocalTime",
          "LocalDateTime",
          "DecimalString",
          "IntegerString");

  private static final Pattern UNDERSCORE = Pattern.compile("_");

  private static final String QUERY_ROOT = "type Query { ping: Boolean }";

  private static final String KEY_DIRECTIVE =
      "directive @key(fields: String!, resolvable: Boolean = true) repeatable on OBJECT | INTERFACE";

  private GraphQlSchemas() {}

  /**
   * One generated schema file: its classpath resource, the SDL, the types it defines and the types
   * it uses without defining them (the ones another file declares).
   */
  record SchemaFile(
      String resource, String sdl, Set<String> definedTypes, Set<String> referencedTypes) {

    static SchemaFile of(String resource, String sdl) {
      Document document = Parser.parse(sdl);
      TypeDefinitionRegistry registry = new SchemaParser().parse(sdl);
      Set<String> defined = new LinkedHashSet<>(registry.types().keySet());
      defined.addAll(registry.scalars().keySet());
      Set<String> referenced = new LinkedHashSet<>();
      new NodeTraverser()
          .preOrder(
              new NodeVisitorStub() {
                @Override
                public TraversalControl visitTypeName(
                    TypeName node, TraverserContext<Node> context) {
                  referenced.add(node.getName());
                  return TraversalControl.CONTINUE;
                }
              },
              document);
      return new SchemaFile(resource, sdl, defined, referenced);
    }

    /** The file's Java package: the directories under {@code graphql/}, dotted. */
    String javaPackage() {
      Path path = Path.of(resource);
      Path directory = Objects.requireNonNull(path.getParent());
      return directory.subpath(1, directory.getNameCount()).toString().replace('/', '.');
    }

    /** The generated wiring's class name: {@code <package>.<Pascal(stem)>GraphQlWiring}. */
    String wiringClassName() {
      String name = Path.of(resource).getFileName().toString();
      String stem = name.substring(0, name.length() - ".graphqls".length());
      String pascal =
          UNDERSCORE
              .splitAsStream(stem)
              .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
              .collect(Collectors.joining());
      return javaPackage() + "." + pascal + "GraphQlWiring";
    }
  }

  private static final Map<String, SchemaFile> GENERATED = scanGeneratedFiles();

  /** Every generated schema file on the test classpath, keyed by resource name. */
  static Map<String, SchemaFile> generatedFiles() {
    return GENERATED;
  }

  private static Map<String, SchemaFile> scanGeneratedFiles() {
    Map<String, SchemaFile> files = new LinkedHashMap<>();
    try {
      Enumeration<URL> roots = GraphQlSchemas.class.getClassLoader().getResources("graphql");
      while (roots.hasMoreElements()) {
        URL root = roots.nextElement();
        if (!"file".equals(root.getProtocol())) {
          continue; // a jar's graphql/ holds the runtime's shared resources, not generated files
        }
        Path directory = Path.of(root.toURI());
        Path classpathRoot = Objects.requireNonNull(directory.getParent());
        try (Stream<Path> walk = Files.walk(directory)) {
          for (Path file : walk.filter(p -> p.toString().endsWith(".graphqls")).sorted().toList()) {
            String resource = classpathRoot.relativize(file).toString();
            files.put(resource, SchemaFile.of(resource, Files.readString(file)));
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
    return Collections.unmodifiableMap(files);
  }

  /** The files needed to build {@code file}'s schema: itself plus those declaring types it uses. */
  static List<SchemaFile> withDependencies(SchemaFile file, Map<String, SchemaFile> all) {
    List<SchemaFile> closure = new ArrayList<>(List.of(file));
    Set<String> known = new LinkedHashSet<>(BUILT_IN_TYPES);
    known.addAll(file.definedTypes());
    for (int i = 0; i < closure.size(); i++) {
      for (String type : closure.get(i).referencedTypes()) {
        if (known.contains(type)) {
          continue;
        }
        List<SchemaFile> declaring =
            all.values().stream().filter(f -> f.definedTypes().contains(type)).toList();
        if (declaring.size() != 1) {
          throw new IllegalStateException(
              closure.get(i).resource()
                  + " uses type "
                  + type
                  + ", declared by "
                  + declaring.stream().map(SchemaFile::resource).toList());
        }
        closure.add(declaring.get(0));
        known.addAll(declaring.get(0).definedTypes());
      }
    }
    return closure;
  }

  /**
   * Loads the generated wiring of {@code file} by naming convention.
   *
   * @throws IllegalStateException naming the schema file when the class is missing
   */
  static GraphQlFileWiring wiringOf(SchemaFile file) {
    try {
      Class<?> type = Class.forName(file.wiringClassName());
      return (GraphQlFileWiring) type.getConstructor().newInstance();
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(
          "no generated wiring " + file.wiringClassName() + " for " + file.resource(), e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(
          "cannot instantiate " + file.wiringClassName() + " for " + file.resource(), e);
    }
  }

  /**
   * Builds the executable schema of {@code files} with their wirings and the runtime scalars, over
   * {@code queryRoot}. A federated schema goes through Apollo's federation transform (with {@code
   * _entities} and {@code _service}); a plain one declares the {@code @key} directive itself, as an
   * app that does not serve entities would.
   *
   * @param queryFetchers adds data fetchers for the {@code Query} root's fields
   */
  static GraphQLSchema build(
      List<SchemaFile> files,
      String queryRoot,
      Consumer<RuntimeWiring.Builder> queryFetchers,
      boolean federated) {
    GraphQlFileWiring[] wirings =
        files.stream().map(GraphQlSchemas::wiringOf).toArray(GraphQlFileWiring[]::new);

    TypeDefinitionRegistry registry =
        new SchemaParser().parse(federated ? queryRoot : queryRoot + "\n" + KEY_DIRECTIVE);
    registry.merge(parse(RecordbufGraphQl.scalarsSchemaStream()));
    if (federated) {
      registry.merge(parse(RecordbufGraphQl.federationSchemaStream()));
    }
    for (SchemaFile file : files) {
      registry.merge(new SchemaParser().parse(file.sdl()));
    }

    RuntimeWiring.Builder wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), wirings);
    queryFetchers.accept(wiring);
    if (federated) {
      return RecordbufGraphQl.federated(registry, wiring.build(), wirings);
    }
    return new SchemaGenerator().makeExecutableSchema(registry, wiring.build());
  }

  /**
   * {@link #build} over {@code file} and its dependencies with the placeholder {@code Query}; a set
   * that declares entities is built federated, any other plain.
   */
  static GraphQLSchema build(SchemaFile file, Map<String, SchemaFile> all) {
    List<SchemaFile> files = withDependencies(file, all);
    boolean entities = files.stream().anyMatch(f -> !wiringOf(f).entities().isEmpty());
    return build(files, QUERY_ROOT, wiring -> {}, entities);
  }

  private static TypeDefinitionRegistry parse(InputStream stream) {
    try (stream) {
      return new SchemaParser().parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static ExecutionResult execute(GraphQLSchema schema, DataLoaderRegistry loaders, String query) {
    return GraphQL.newGraphQL(schema)
        .build()
        .execute(
            ExecutionInput.newExecutionInput().query(query).dataLoaderRegistry(loaders).build());
  }

  /** The data of {@code result} as a JSON tree, for JSON-pointer navigation and typed asserts. */
  static JsonNode data(ExecutionResult result) {
    Object data = result.getData();
    return JSON.valueToTree(data);
  }

  /** {@code text} parsed as a JSON tree, the expected side of an assertion over {@link #data}. */
  static JsonNode json(String text) {
    return JSON.readTree(text);
  }
}
