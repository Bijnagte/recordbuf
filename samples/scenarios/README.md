# Pet store scenarios

A black-box test suite for the pet store, shared by every sample under `samples/`. Each scenario
talks to a running pet store over the network (HTTP, gRPC, and GraphQL subscriptions) and knows
nothing about the framework that serves it, so one set of assertions checks that Spring, DGS,
Micronaut and Quarkus all serve the same contract from the same `.proto` (Quarkus from a copy with
the same shapes, see the [matrix](#coverage-matrix)).

It is **test source, not a build project**: there is no build file and no jar. Each sample adds the
directories it needs to its own test source set (Gradle `srcDir`, or build-helper's `add-test-source` in
the Maven Quarkus sample) and compiles them there. That way the scenarios use
that sample's own generated records (`Pet.builder()`, `Order`, ...) as the client model, with no
second copy of the generated classes on the classpath.

## Source directories

| Directory | Contents | A sample adds it when it serves |
|---|---|---|
| `src/common/java` | `PetStoreTarget`, `PetStoreFixtures`, `ExternalTarget`, the subscription clients, and the HTTP, JSON and GraphQL helpers | always |
| `src/rest/java` | `RestScenarios`, `EventScenarios`, `OpenApiScenarios`, `RestFixtures` | REST |
| `src/grpc/java` | `GrpcScenarios` | gRPC |
| `src/graphql/java` | `GraphQlQueryScenarios`, `GraphQlMutationScenarios`, `GraphQlFederationScenarios`, `GraphQlSubscriptionScenarios`, `GraphQlFixtures` | GraphQL |

`GrpcScenarios.petCreatedOverRestIsReturnedByGrpc` and `EventScenarios.orderRejectedOverGraphQlIsNotLogged` also
call the other transports (REST, and GraphQL), because they check that the transports share one store.

A sample that adds only `common` and `graphql` compiles and runs only GraphQL scenarios. The GraphQL
scenarios are split into four classes so a framework can bind only what it supports: queries,
mutations over the generated input types, federation, and subscriptions.

The suite needs `recordbuf-json` (the Jackson module) and the sample's generated records on the test
classpath, plus JUnit 5. `GrpcScenarios` also needs a network gRPC transport (`grpc-netty` or
`grpc-netty-shaded`) next to the generated stubs, and `OpenApiScenarios` needs networknt's
`json-schema-validator` and the generated `petstore.schema.json` (`jsonSchema = true`). The `common` directory uses the JDK's `HttpClient`
and `WebSocket` only.

## Binding a sample

Every scenario class is abstract and asks for the app through one method:

```java
protected abstract PetStoreTarget target();
```

A `PetStoreTarget` holds the HTTP base URI, the gRPC host and port, the `SubscriptionTransport`
the app serves GraphQL subscriptions on, and the `PetStoreFixtures` (see below). A sample binds each
scenario class twice.

**In its framework test harness**, for the JVM run in `check`. The binding extends the scenario
class, starts the app on random ports and builds the target from them. The Spring sample's
`SpringRestScenariosTest` is the model. It is annotated with the composed `@PetStoreSpringTest`, which
carries the one `@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "spring.grpc.server.port=0")`
configuration, not with its own `@SpringBootTest(...)`: Spring caches a test context by its
configuration, so every binding that shares the annotation shares one running app instead of starting a
new one per class.

```java
@PetStoreSpringTest
class SpringRestScenariosTest extends RestScenarios {
  @LocalServerPort int port;
  @Autowired GrpcServerLifecycle grpc;

  @Override
  protected PetStoreTarget target() {
    return SpringTarget.of(port, grpc);
  }
}
```

**Through `ExternalTarget`**, for an app that is already running, such as a native executable. The
binding returns `ExternalTarget.fromSystemProperties(RestFixtures::new)` (or `GraphQlFixtures::new`; the
fixtures are not an address, so the binding picks them), and the test run is given the address:

| System property | Meaning |
|---|---|
| `petstore.http.url` | HTTP base URI, for example `http://localhost:8080` |
| `petstore.grpc.host` | gRPC host |
| `petstore.grpc.port` | gRPC port |
| `petstore.subscriptions` | `sse` or `graphql-ws` |

A missing property fails with a message that names it.

`OpenApiScenarios` has two more methods to implement, `openApiPath()` and `swaggerUiPath()`: every
framework serves the document somewhere else. It checks that the component schemas are exactly the
ones recordbuf generated, with the input definitions for request bodies and the output ones for
responses, so all the REST samples publish the same model.

## Subscriptions

Spring and DGS (which runs on Spring for GraphQL) serve a GraphQL subscription as server-sent events and Micronaut and SmallRye serve it over
WebSocket, so the target names the transport and the suite ships both clients:

- `SseSubscriptions`: `POST /graphql` with `Accept: text/event-stream`, on the JDK `HttpClient`.
- `GraphQlWsSubscriptions`: the `graphql-transport-ws` protocol (`connection_init`/`connection_ack`,
  `subscribe`, `next`, `complete`) on the JDK `WebSocket`, at `/graphql`.

## Fixtures

A scenario needs data before its subject runs: pets to order, an order to watch. `PetStoreFixtures`
creates it (`createPet`, `deletePet`, `placeOrder`, `advanceOrder`, and `newOrder`, which is a pet and
an order for it), separately from the behaviour under test, and the target says how:

- `GraphQlFixtures` sends the GraphQL mutations. Spring, DGS and Micronaut use it, so the mutations are
  exercised by every scenario that needs data, not only by `GraphQlMutationScenarios`.
- `RestFixtures` posts to the REST endpoints. Quarkus uses it: SmallRye's `createPet` reads the `kind`
  oneof input flat, not as the `@oneOf` `kind` that `GraphQlFixtures` sends, so without it every
  scenario whose subject is a query, federation or a subscription would be disabled for want of data.

The GraphQL scenarios take their setup from `target().fixtures()` and send the subject themselves. A
scenario whose subject *is* a mutation (`GraphQlMutationScenarios`) sends that mutation directly and uses
the fixtures only for the rest of its data. A fixture call that fails fails the scenario.

## Writing a scenario

- Create your own data, through `target().fixtures()` unless creating it is the subject. Never assume an empty store, or counts beyond "the seeded pets exist".
- Never reach into the app. An order changes status only through `AdvanceOrder`, over whichever
  transport the scenario tests.
- A watch stream sends the order's current status first, once its watcher is registered. A scenario
  that watches an order opens the stream, waits for that first update, and only then advances the
  order; it never sleeps.
- Error contracts are part of the shared surface: REST's 400 `application/problem+json` `Invalid request`
  body (its `status` is 400) with a `violations` list, and the exact success statuses (201 for a created
  pet or order, 200 for an update or an advance, 204 for a delete), and GraphQL's `extensions.classification` (`NOT_FOUND`, `BAD_REQUEST`).

What needs the app's internals (watcher counts after a cancel, gRPC reflection, the generated schema
resource, `SchemaShapeTest`, `UnknownFieldsTest`) stays in each sample as a framework test.

## Coverage matrix

| Scenario class | Spring | DGS | Micronaut | Quarkus |
|---|---|---|---|---|
| `RestScenarios` | yes | n/a (no REST) | yes | yes |
| `EventScenarios` | yes | n/a (no REST) | yes | yes |
| `OpenApiScenarios` | yes (springdoc) | n/a (no REST) | yes (Micronaut OpenAPI) | yes (SmallRye OpenAPI) |
| `GrpcScenarios` | yes | n/a (no gRPC) | yes | partial: 12 of 14 (INTERNAL, not UNKNOWN, for an undecodable request) |
| `GraphQlQueryScenarios` | yes | yes | yes | yes (`kind` is the `PetDataKind` union through `@Union` and `@Name` on the sealed interface) |
| `GraphQlMutationScenarios` | yes | yes | yes | partial: 4 of 8 (`deletePet`, `advanceOrder` and both `placeOrder` scenarios; SmallRye reads the `kind` oneof input of `createPet` and `updatePet` flat) |
| `GraphQlFederationScenarios` | yes | yes | yes | yes (`@Key` on `Pet` and `Order`, from the proto's `java_annotation`) |
| `GraphQlSubscriptionScenarios` | yes | yes | yes | yes (its data is created over REST) |

Quarkus runs the scenario classes it can and disables the rest method by method, each with a reason that
names its entry in [`docs/known-findings.md`](../../docs/known-findings.md); see
[its README](../petstore-quarkus/README.md#gaps-smallrye-graphql-and-the-generated-records). It generates
from its own copy of the pet store proto, with recordbuf annotation options for SmallRye. Every sample
serves the same wire and JSON shapes, so a copy must keep the shared proto's message shapes (a Quarkus
test compares the two with options stripped); only options may differ.
