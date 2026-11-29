package bijnagte.recordbuf.fixture.graphql;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.fixture.graphqledges.parts.rec.Badge;
import bijnagte.recordbuf.fixture.graphqledges.rec.Bird;
import bijnagte.recordbuf.fixture.graphqledges.rec.Cat;
import bijnagte.recordbuf.fixture.graphqledges.rec.Dog;
import bijnagte.recordbuf.fixture.graphqledges.rec.Duo;
import bijnagte.recordbuf.fixture.graphqledges.rec.Nothing;
import bijnagte.recordbuf.fixture.graphqledges.rec.Order;
import bijnagte.recordbuf.fixture.graphqledges.rec.Pet;
import bijnagte.recordbuf.fixture.graphqledges.rec.Status;
import bijnagte.recordbuf.graphql.DataLoaders;
import graphql.schema.GraphQLSchema;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;

/**
 * The records and schemas of {@code graphql_edges.proto} the query and federation tests share: a
 * {@code Query} root over pets, orders and duos, and a counting {@code Pet} batch loader.
 */
final class EdgesFixture {

  static final UUID REX = UUID.fromString("00000000-0000-0000-0000-000000000001");
  static final UUID TOM = UUID.fromString("00000000-0000-0000-0000-000000000002");
  static final UUID POLLY = UUID.fromString("00000000-0000-0000-0000-000000000003");
  static final UUID GONE = UUID.fromString("00000000-0000-0000-0000-00000000000f");

  private static final String EDGES_SCHEMA =
      "graphql/bijnagte/recordbuf/fixture/graphqledges/rec/graphql_edges.graphqls";

  private static final String QUERY_ROOT =
      "type Query { pets: [Pet!]! orders: [Order!]! duos: [Duo!]! }";

  private EdgesFixture() {}

  /** Rex the dog, Tom the cat and Polly the bird; the ones the loader can find. */
  static List<Pet> storedPets() {
    return List.of(
        Pet.builder()
            .id(REX)
            .name("Rex")
            .internalNote("good boy")
            .status(Status.STATUS_AVAILABLE)
            .addedAt(Instant.EPOCH)
            .tags(List.of("a", "b"))
            .priceCents(Long.MIN_VALUE)
            .nickname("rexy")
            .kind(Dog.builder().breed("lab").build())
            .build(),
        Pet.builder().id(TOM).name("Tom").kind(Cat.builder().indoor(true).build()).build(),
        Pet.builder()
            .id(POLLY)
            .name("Polly")
            .kind(Bird.builder().species("parrot").build())
            .build());
  }

  /** Pets covering every kind of the {@code kind} union, and none. */
  static List<Pet> kindPets() {
    List<Pet> pets = new ArrayList<>(storedPets());
    pets.add(
        Pet.builder()
            .id(UUID.randomUUID())
            .name("Sku")
            .kind(new Pet.Kind.SkuValue("SKU-1"))
            .build());
    pets.add(Pet.builder().id(UUID.randomUUID()).name("Cond").kind(Status.STATUS_SOLD).build());
    pets.add(Pet.builder().id(UUID.randomUUID()).name("Plain").build());
    return pets;
  }

  /**
   * Orders: {@code first} references Rex, a deleted pet and Tom (and has Rex as lead); {@code
   * second} references Tom, and its lead is the deleted pet; {@code third} has neither.
   */
  static List<Order> orders() {
    Map<String, String> attributes = new LinkedHashMap<>();
    attributes.put("zeta", "last-declared-first");
    attributes.put("alpha", "second");
    Map<String, Cat> cats = new LinkedHashMap<>();
    cats.put("tabby", Cat.builder().indoor(true).build());
    cats.put("stray", Cat.builder().indoor(false).build());
    Map<UUID, String> byUid = new LinkedHashMap<>();
    byUid.put(REX, "rex-owner");
    return List.of(
        Order.builder()
            .id(UUID.fromString("00000000-0000-0000-0000-0000000000a1"))
            .petIds(List.of(REX, GONE, TOM))
            .leadPetId(REX)
            .customerId("c-1")
            .attributes(attributes)
            .cats(cats)
            .byUid(byUid)
            .marker(Nothing.builder().build())
            .build(),
        Order.builder()
            .id(UUID.fromString("00000000-0000-0000-0000-0000000000a2"))
            .petIds(List.of(TOM))
            .leadPetId(GONE)
            .customerId("c-2")
            .build(),
        Order.builder()
            .id(UUID.fromString("00000000-0000-0000-0000-0000000000a3"))
            .customerId("c-3")
            .build());
  }

  static List<Duo> duos() {
    return List.of(
        Duo.builder().pair(new Duo.Pair.LeftValue(Badge.builder().label("gold").build())).build(),
        Duo.builder().pair(new Duo.Pair.RightValue(Badge.builder().label("tin").build())).build(),
        Duo.builder().build());
  }

  /** A {@code Pet} batch loader over {@link #storedPets()} that records each batch it is given. */
  static final class CountingPetLoader implements MappedBatchLoader<UUID, Pet> {
    final List<Set<UUID>> batches = new ArrayList<>();

    @Override
    public CompletableFuture<Map<UUID, Pet>> load(Set<UUID> ids) {
      batches.add(Set.copyOf(ids));
      Map<UUID, Pet> found = new LinkedHashMap<>();
      for (Pet pet : storedPets()) {
        if (ids.contains(pet.id())) {
          found.put(pet.id(), pet);
        }
      }
      return CompletableFuture.completedFuture(found);
    }
  }

  /** A {@code Pet} loader registered under the name edges and entity lookups read through. */
  static DataLoaderRegistry loadersWith(CountingPetLoader petLoader) {
    return DataLoaders.register(new DataLoaderRegistry(), Pet.class, petLoader);
  }

  /** The edges schema (with the badge file it depends on), served plain. */
  static GraphQLSchema plainSchema() {
    return schema(false);
  }

  /** The edges schema, federated: {@code _entities} and {@code _service} are served. */
  static GraphQLSchema federatedSchema() {
    return schema(true);
  }

  private static GraphQLSchema schema(boolean federated) {
    Map<String, SchemaFile> all = GraphQlSchemas.generatedFiles();
    return GraphQlSchemas.build(
        GraphQlSchemas.withDependencies(all.get(EDGES_SCHEMA), all),
        QUERY_ROOT,
        wiring ->
            wiring.type(
                "Query",
                type ->
                    type.dataFetcher("pets", env -> kindPets())
                        .dataFetcher("orders", env -> orders())
                        .dataFetcher("duos", env -> duos())),
        federated);
  }
}
