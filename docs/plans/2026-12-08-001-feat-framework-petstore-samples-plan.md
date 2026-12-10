---
title: Framework Pet Store Samples - Plan
type: feat
date: 2026-12-08
topic: framework-petstore-samples
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Framework Pet Store Samples - Plan

## Goal Capsule

- **Objective:** Prove that recordbuf's generated records and runtime work unchanged outside Spring Boot by adding Netflix DGS, Micronaut and Quarkus pet store samples, verified by one shared scenario suite on the JVM and, for Quarkus and Micronaut, as native executables.
- **Product authority:** The Product Contract below, then the Planning Contract; the existing Spring sample (`samples/petstore`) is the behavioural reference. Project rules in `AGENTS.md` override both.
- **Stop conditions:** Stop and surface, do not work around: a change to an existing fixture golden, lowering any JaCoCo minimum, a generator change that alters the generated output of an existing fixture (beyond additive native metadata), or a framework that cannot run on the Java 25 toolchain.
- **Execution profile:** Incremental, one change per stage: U1-U3 (groundwork), U4 (DGS), U5 (Micronaut), U6 (Quarkus), U7-U8 (native), U9 (docs). Each stage leaves `./gradlew build` green.
- **Open blockers:** None.
- **Product Contract preservation:** changed: added R16 (an `AdvanceOrder` rpc in the shared proto), confirmed with the user, because a black-box suite needs a transport-level way to move an order through its statuses; resolved the planning questions in place.

---

## Product Contract

### Summary

Three new pet store samples generate from the same `petstore.proto` as the Spring sample, each with its own app code. DGS serves GraphQL only; Micronaut and Quarkus reach full transport parity, with Quarkus using SmallRye's code-first GraphQL. A shared black-box scenario suite runs against every sample, JVM builds gate `check`, and a CI workflow verifies Quarkus and Micronaut as native executables.

### Problem Frame

Today the only sample is Spring Boot. An adopter on another framework cannot tell whether the records, the Jackson module, the generated gRPC stubs, the GraphQL bridge or the Avro support depend on Spring, and recordbuf's CI would not notice a change that breaks them elsewhere. Quarkus and Micronaut users also care about GraalVM native images, which nothing in the repo exercises. The samples serve three jobs at once: a portability proof (primary), copy-paste templates for adopters, and a CI test bed for framework-specific breakage.

### Key Decisions

- **Portability proof drives scope.** Where the template job and the proof conflict, the proof wins: parity is checked by the build, not by convention.
- **One shared proto, separate app code.** All samples, the Spring one included, generate from a single `petstore.proto`, so the schema cannot drift. Domain services, repositories and adapters are written per sample in that framework's idiom, so each still reads as a standalone template.
- **Shared black-box scenario suite.** One framework-free suite drives a running sample over HTTP, gRPC and GraphQL and runs the same scenarios against each. Each sample keeps a few tests of its own in its framework's style. The native workflow runs the same suite against the native executables.
- **DGS is GraphQL only.** REST, gRPC, validation and Avro on Spring Boot are already shown by the Spring sample; the DGS sample shows only the GraphQL layer.
- **Quarkus uses SmallRye GraphQL (code-first).** It is what Quarkus users write. The Quarkus sample therefore shows the records as plain GraphQL types and does not use recordbuf's generated schema or wiring.
- **Gaps are handled case by case.** A gap every adopter of that framework would hit (for example native reflection metadata for the runtime, Jackson module, Avro or gRPC marshallers) is fixed in recordbuf. Glue specific to one framework stays in the sample. Gaps worked around rather than fixed are logged in `docs/known-findings.md`.
- **Incremental delivery.** Shared groundwork first, then DGS, Micronaut, Quarkus, one sample per change, easiest first.

```mermaid
flowchart TB
  proto["shared petstore.proto"] --> spring["Spring sample (existing)"]
  proto --> dgs["DGS sample (GraphQL only)"]
  proto --> mn["Micronaut sample (full parity)"]
  proto --> qk["Quarkus sample (full parity, SmallRye GraphQL)"]
  suite["shared scenario suite"] -->|JVM, in check| spring
  suite -->|JVM, in check| dgs
  suite -->|JVM, in check| mn
  suite -->|JVM, in check| qk
  suite -->|native, CI workflow| mn
  suite -->|native, CI workflow| qk
```

### Requirements

**Shared groundwork**

- R1. One `petstore.proto` is the single schema source for every pet store sample, the existing Spring sample included.
- R2. A shared black-box scenario suite exercises a running sample over its transports and is scoped per sample to the transports that sample serves.
- R3. The existing Spring sample moves onto the shared proto and runs the shared suite, with no loss of its current behaviour or tests.
- R4. Every sample builds against the in-repo generator and runtime, as the Spring sample does today.
- R16. The shared proto's `OrderService` gains an `AdvanceOrder` rpc that moves an order to a given status, and every sample exposes it on each transport it serves, so the suite can drive order-status scenarios without reaching into the app.

**DGS sample**

- R5. A Netflix DGS app serves the pet store over GraphQL only, using recordbuf's generated schema and wiring.
- R6. It reproduces the Spring sample's GraphQL features: queries, mutations with generated input types (including the `@oneOf` kind input), the `Order.pets` edge through a DataLoader, Apollo Federation (`_entities`, `@key`), subscriptions and validation errors.

**Micronaut sample**

- R7. A Micronaut app serves REST (Jackson JSON), gRPC (recordbuf-generated stubs, with reflection), GraphQL (generated schema and wiring) and the Avro event log, with validation on every transport.
- R8. Its GraphQL reproduces the same feature list as R6.

**Quarkus sample**

- R9. A Quarkus app serves REST (Jackson JSON), gRPC (recordbuf-generated stubs), GraphQL through SmallRye GraphQL, and the Avro event log, with validation on every transport.
- R10. Its GraphQL covers the same scenarios as R6 where SmallRye can express them; a scenario it cannot express is a logged gap, not a silent omission.

**Verification**

- R11. The JVM build and test of every sample runs as part of the root `./gradlew check`; a recordbuf change that breaks any sample fails `check`.
- R12. A dedicated CI workflow builds the Quarkus and Micronaut samples as GraalVM native executables and runs the shared scenario suite against them.
- R13. `check` does not require GraalVM locally.

**Documentation**

- R14. Each sample has a README in the style of the Spring sample's: what it demonstrates, how to run it, and how its framework wires recordbuf.
- R15. The docs site's sample guide covers all four samples, noting what differs per framework (DGS GraphQL-only, Quarkus code-first GraphQL, native support).

### Acceptance Examples

- AE1. **Covers R2, R5.** Given the DGS sample, when the shared suite runs, then only the GraphQL scenarios run and all pass; REST, gRPC and Avro scenarios are reported as not applicable, not as failures.
- AE2. **Covers R10.** Given a GraphQL scenario that SmallRye cannot express (for example federation `_entities` on a type it names differently), when the suite runs against Quarkus, then the scenario is skipped with a reference to its gap entry, and the gap is listed in `docs/known-findings.md`.
- AE3. **Covers R11, R13.** Given a machine with a plain Temurin 25 and no GraalVM, when `./gradlew check` runs, then all four samples build and pass on the JVM and no native build is attempted.
- AE4. **Covers R12.** Given a recordbuf change that breaks native reflection for the runtime, when the native workflow runs, then the Quarkus or Micronaut native suite fails.

### Scope Boundaries

- REST, gRPC, validation and Avro in the DGS sample.
- Schema-first Vert.x GraphQL on Quarkus (the path that would use recordbuf's generated schema).
- Native images for the Spring and DGS samples.
- Maven builds and Kotlin variants of any sample.
- A framework-free shared domain module: each sample writes its own services and repositories.

### Dependencies / Assumptions

- The shared proto's `Pet` implements `io.github.bijnagte.petstore.domain.Priced` through `java_interface`, so every sample must provide that type in that package.
- The GraphQL surface is turned on by the `graphql=on` plugin parameter in the Spring, DGS and Micronaut builds, not by a file option in the shared proto, so the Quarkus sample generates no GraphQL artifacts.
- The SmallRye GraphQL schema for Quarkus differs from the generated one in type names and union shape, so shared GraphQL scenarios assert behaviour (values returned, errors raised), not schema identity.
- Native CI runs on GitHub Actions with a GraalVM distribution for Java 25 available.
- DGS 12.2.x is built on Spring Boot 4.2, the same Spring Boot line as the Spring sample, so both share one dependency baseline.

### Outstanding Questions

**Deferred to implementation**

- Which GraphQL scenarios SmallRye can express against the generated records (sealed `Pet.Kind` as an output interface, `@oneOf` input, federation without `@Key` on the record) and which become logged gaps.
- Whether DGS's automatic federation transform and DataLoader scanning coexist with `RecordbufGraphQl.federated` and the class-name DataLoader convention, or need sample glue.
- The exact native-image metadata the runtime modules and the generated output need, found by running the native suite.

### Sources / Research

- `samples/petstore/README.md`: the feature list the new samples mirror.
- Root `build.gradle.kts` (`petstoreSample` task): how `check` runs the Spring sample as a nested Gradle build today.
- `docs/plans/2026-11-27-002-feat-petstore-sample-plan.md`: the original sample plan.
- `site/docs/guides/petstore.md`: the docs-site guide to extend.
- Quarkus `quarkus-vertx-graphql` (graphql-java, schema-first) exists as the rejected alternative to SmallRye: https://quarkus.io/extensions/io.quarkus/quarkus-vertx-graphql/
- DGS releases (12.2.0 is built on Spring Boot 4.2, graphql-java 26, spring-graphql 2.1): https://github.com/Netflix/dgs-framework/releases
- SmallRye GraphQL federation (needs `@Key` on the Java type; batch resolvers are opt-in): https://github.com/smallrye/smallrye-graphql/blob/main/docs/federation.md
- Micronaut GraphQL serves subscriptions over graphql-ws WebSocket: https://docs.micronaut.io/4.10.x/graphql/

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The shared proto lives at `samples/proto/`, outside every sample's `src/main/proto`.** Each sample adds it as a proto source directory. That keeps one schema (R1) and keeps Quarkus's own gRPC codegen, which scans `src/main/proto`, from ever seeing it. `recordbuf_options.proto` stays an include directory, as today.
- KTD2. **The GraphQL surface moves from the file option to the plugin parameter.** The shared proto drops `option (recordbuf.graphql) = true`; Spring, DGS and Micronaut pass `graphql=on`, and Quarkus does not. A file option wins over the parameter, so leaving it in would force GraphQL output (and a `recordbuf-graphql` dependency) on Quarkus. DGS also passes `grpc=off`, since it serves no gRPC.
- KTD3. **The scenario suite is shared test source, compiled per sample.** It lives in `samples/scenarios/`, split by transport into `common`, `rest`, `grpc` and `graphql` source directories. Each sample adds only the directories for the transports it serves to its test source set, so DGS never compiles the gRPC scenarios (AE1). Compiling per sample means the suite uses that sample's own generated records as the client model (`Pet.builder()` on the client side, as the Spring tests do today), which is itself part of the portability proof. A separate jar was rejected: it would carry a second copy of the generated `io.github.bijnagte.petstore.model` classes on each sample's classpath.
- KTD4. **Scenarios are abstract JUnit classes over a `PetStoreTarget`.** The target gives the HTTP base URL, the gRPC address and the subscription transport. Each sample binds it two ways. In its framework harness (`@SpringBootTest` with random ports, `@QuarkusTest`, `@MicronautTest`) for the JVM run in `check`. And through an `ExternalTarget` that reads addresses from system properties, for the native run against a launched executable. One scenario set, two bindings.
- KTD5. **Subscriptions are pluggable: SSE or graphql-ws.** Spring's sample serves subscriptions as server-sent events; Micronaut and SmallRye serve graphql-ws over WebSocket. The suite ships both clients (on the JDK `HttpClient` and its `WebSocket`) and the target names which one the sample uses. DGS uses whichever transport its Spring for GraphQL integration serves.
- KTD6. **The REST surface is a shared contract, error bodies included.** Same paths, status codes, JSON (through `RecordbufJsonModule`) and the `Invalid request` problem shape with a `violations` list. Micronaut and Quarkus write exception mappers to match Spring's `RestExceptionHandler` exactly. Without this the suite could not run one REST scenario set.
- KTD7. **`AdvanceOrder` takes an order id and a target status** and maps to the existing `OrderService.advance(id, status)`. REST exposes it as `POST /orders/{id}/status`; GraphQL as an `advanceOrder` mutation in each sample's hand-written root schema.
- KTD8. **Tests that need app internals stay with the sample.** Watcher counts after a cancel, gRPC reflection listing, the generated-schema shape, `SchemaShapeTest`, `UnknownFieldsTest` and `ServiceTest` are not black-box and remain per-sample framework tests. The Spring sample's `RestApiTest`, most of `GrpcApiTest` and most of `GraphQlApiTest` move into the suite.
- KTD9. **Each framework uses its idiomatic integration, with the generated pieces where the framework is graphql-java.** DGS: generated SDL plus `RecordbufGraphQl.configure` from a `@DgsRuntimeWiring` hook, one `@DgsDataLoader` per entity named after the record class. Micronaut: a `GraphQL` bean built from the generated SDL and wiring, a per-request `DataLoaderRegistry`, `micronaut-grpc` binding the generated `ImplBase` beans, Jackson databind (not Micronaut Serde) so `RecordbufJsonModule` applies. Quarkus: `quarkus-rest-jackson` with an `ObjectMapperCustomizer`, `@GrpcService` on classes extending the generated `ImplBase` (blocking calls marked `@Blocking`), SmallRye `@GraphQLApi` over the records.
- KTD10. **Validation runs through a plain Jakarta `Validator` where the framework's own validation needs bean introspection.** The generated records carry Jakarta annotations but no `@Introspected`. Micronaut's validation needs introspection metadata, so the Micronaut sample validates with Hibernate Validator directly, as the Spring sample's gRPC services already do. Quarkus uses `quarkus-hibernate-validator`.
- KTD11. **Native metadata follows the gap rule.** Metadata for recordbuf's own runtime classes ships in the runtime jars (`META-INF/native-image/io.github.bijnagte.recordbuf/<module>/`). Metadata for generated classes that every adopter would need is emitted by the generator as a resource file next to the output, the way the GraphQL schema file is emitted today. Sample-specific registrations stay in the sample. The native suite decides what is needed: nothing is added speculatively.
- KTD12. **Nested sample builds run in sequence.** Each sample's nested build substitutes the same recordbuf projects, so parallel runs would race on the same jars and launcher. The root build gets one `Exec` task per sample, chained with `mustRunAfter`, and `check` depends on all of them.

### High-Level Technical Design

How the pieces fit:

```mermaid
flowchart TB
  proto["samples/proto/petstore.proto"]
  subgraph scen["samples/scenarios (shared test source)"]
    common["common: PetStoreTarget, ExternalTarget, SSE + graphql-ws clients"]
    rest["rest: REST + Avro event scenarios"]
    grpc["grpc: gRPC scenarios"]
    gql["graphql: GraphQL scenarios"]
  end
  proto --> spring["petstore (Spring)"]
  proto --> dgs["petstore-dgs"]
  proto --> mn["petstore-micronaut"]
  proto --> qk["petstore-quarkus"]
  common --> spring & dgs & mn & qk
  rest --> spring & mn & qk
  grpc --> spring & mn & qk
  gql --> spring & dgs & mn & qk
  root["root ./gradlew check"] -->|nested Exec, sequential| spring & dgs & mn & qk
  wf["native workflow"] -->|native binary + ExternalTarget| mn & qk
```

The two bindings of one scenario class (directional guidance, not a specification):

```text
abstract class RestScenarios { abstract PetStoreTarget target(); @Test ... }

// JVM, in check
@SpringBootTest(RANDOM_PORT)   class SpringRestScenariosTest   extends RestScenarios { target() = ports from the harness }
@QuarkusTest                    class QuarkusRestScenariosTest  extends RestScenarios { ... }

// native, in the workflow
class ExternalRestScenariosIT extends RestScenarios { target() = ExternalTarget.fromSystemProperties() }
```

### Output Structure

```text
samples/
  proto/petstore/v1/petstore.proto      (moved from samples/petstore/src/main/proto)
  scenarios/
    README.md
    src/common/java/...                 PetStoreTarget, ExternalTarget, subscription clients
    src/rest/java/...                   RestScenarios, EventScenarios
    src/grpc/java/...                   GrpcScenarios
    src/graphql/java/...                GraphQlScenarios, SubscriptionScenarios
  petstore/                             (existing Spring sample)
  petstore-dgs/
  petstore-micronaut/
  petstore-quarkus/
.github/workflows/samples-native.yml
```

### Sequencing

U1 → U2 → U3 form the groundwork change. U4, U5 and U6 each depend on U3 and land in that order. U7 depends on U5 and U6; U8 on U7. U9 can land with each sample (its sample's README) and finish after U8 (the site guide).

### Risks & Dependencies

| Risk | Mitigation |
|---|---|
| The Quarkus or Micronaut Gradle plugin does not support the Gradle 9.9 wrapper or the Java 25 toolchain | Each sample has its own wrapper; pin the newest Gradle the plugin supports. A framework that cannot run on Java 25 is a stop condition. |
| The protobuf Gradle plugin and the Quarkus plugin both register code-generation tasks | KTD1 keeps the proto outside `src/main/proto`; generated sources are added explicitly to the source set Quarkus compiles. |
| DGS federation auto-configuration conflicts with `RecordbufGraphQl.federated` | Prefer DGS's hook to replace the schema factory; if both transforms apply, disable DGS's and record the glue in the DGS README. |
| SmallRye cannot map the sealed oneof as an input, or federation without `@Key` | Logged gaps with skipped scenarios (R10, AE2), not sample-side wrapper types. |
| Four nested builds slow `check` | Sequential by necessity (KTD12); measure once and record it in `AGENTS.md`. Native stays out of `check` (R13). |
| Avro's reflective `SpecificData` and the class-trust validator under native image | Part of U7's native discovery; the trust setting already lives in app code. |

---

## Implementation Units

### U1. Shared proto and the AdvanceOrder rpc

- **Goal:** Move `petstore.proto` to `samples/proto/`, add `AdvanceOrder`, and switch GraphQL generation to the plugin parameter, with the Spring sample still green.
- **Requirements:** R1, R3, R4, R16.
- **Dependencies:** None.
- **Files:** `samples/proto/petstore/v1/petstore.proto` (moved), `samples/petstore/build.gradle`, `samples/petstore/src/main/java/io/github/bijnagte/petstore/grpc/OrderGrpcService.java`, `samples/petstore/src/main/java/io/github/bijnagte/petstore/rest/OrderController.java`, `samples/petstore/src/main/java/io/github/bijnagte/petstore/graphql/OrderGraphQlController.java`, `samples/petstore/src/main/resources/graphql/schema.graphqls`, `samples/petstore/README.md`, `samples/petstore/src/test/java/io/github/bijnagte/petstore/grpc/GrpcApiTest.java`, `samples/petstore/src/test/java/io/github/bijnagte/petstore/rest/RestApiTest.java`.
- **Approach:** Add `AdvanceOrderRequest {order_id (UUID java_type), status}` returning `Order`, and the rpc on `OrderService`. Remove the file-level GraphQL option and pass `graphql=on` from the sample's protoc task (KTD2). The legacy evolution proto stays in the sample's `src/test/proto`. Update the README's "Nothing moves an order past PLACED over a transport" paragraph and the GraphQL opt-in description.
- **Patterns to follow:** `OrderGrpcService.watchOrder` and `GrpcCalls` for error mapping; `PetController` for REST shape.
- **Test scenarios:**
  - Happy path: `AdvanceOrder` over gRPC moves a placed order to `PACKED` and returns it; a later `GetOrder` sees `PACKED`.
  - Happy path: `POST /orders/{id}/status` with `{"status":"ORDER_STATUS_SHIPPED"}` returns the order with that status.
  - Error: advancing an unknown order is `NOT_FOUND` over gRPC and 404 over REST.
  - Integration: a `WatchOrder` stream opened before an `AdvanceOrder` call receives the update.
  - Generated schema still contains `PetInput` and the `Order.pets` edge with the parameter instead of the file option (existing `generatedSchemaHasInputTypes...` test stays green).
- **Verification:** the Spring sample's `./gradlew build` passes; the generated sources are unchanged apart from the new message and rpc.

### U2. The shared scenario suite, adopted by the Spring sample

- **Goal:** Create the black-box suite and make the Spring sample run it, replacing the scenarios that move.
- **Requirements:** R2, R3, AE1.
- **Dependencies:** U1.
- **Files:** `samples/scenarios/README.md`, `samples/scenarios/src/common/java/io/github/bijnagte/petstore/scenarios/{PetStoreTarget,ExternalTarget,SseSubscriptions,GraphQlWsSubscriptions}.java`, `samples/scenarios/src/rest/java/io/github/bijnagte/petstore/scenarios/{RestScenarios,EventScenarios}.java`, `samples/scenarios/src/grpc/java/io/github/bijnagte/petstore/scenarios/GrpcScenarios.java`, `samples/scenarios/src/graphql/java/io/github/bijnagte/petstore/scenarios/{GraphQlScenarios,SubscriptionScenarios}.java`, `samples/petstore/build.gradle`, `samples/petstore/src/test/java/io/github/bijnagte/petstore/scenarios/Spring*ScenariosTest.java`, trimmed `RestApiTest`, `GrpcApiTest`, `GraphQlApiTest`.
- **Approach:** Port each moved test into the matching abstract class almost verbatim, replacing Spring clients with the JDK `HttpClient`, a Jackson `JsonMapper` with `RecordbufJsonModule`, and the generated gRPC blocking stubs (KTD3, KTD4). Order-status scenarios drive `AdvanceOrder` instead of `OrderService.advance`. Scenarios create their own data and never assume an empty store, so they can share one running app. The sample adds the four suite directories to its test source set and its Spotless target. Group GraphQL scenarios that a framework may not support (federation, `@oneOf` input, subscriptions) into their own nested classes or tags so a sample can skip them with a gap reference (R10).
- **Execution note:** Move one transport at a time and keep the Spring sample's test count for that transport equal before and after.
- **Patterns to follow:** `samples/petstore/src/test/java/io/github/bijnagte/petstore/rest/RestApiTest.java`, `GraphQlApiTest` (the `HttpGraphQlTester` queries become raw JSON over HTTP).
- **Test scenarios:**
  - Every REST, Avro-event, gRPC and GraphQL scenario listed in the current Spring tests that does not need internals runs in the suite and passes against Spring (KTD8 lists the ones that stay).
  - Subscription: `watchOrder` over SSE emits `PACKED`, `SHIPPED`, `DELIVERED` after three `AdvanceOrder` calls and then completes.
  - gRPC `WatchOrder` streams the same three updates and completes.
  - `ExternalTarget` with missing system properties fails with a message naming the property.
  - Covers AE1. A sample that adds only `common` and `graphql` compiles and runs only GraphQL scenarios.
- **Verification:** the Spring sample's build is green, and the scenario classes are the only home of the moved assertions (no duplicates left in the sample tests).

### U3. Root build runs every sample

- **Goal:** Generalise the `petstoreSample` task so `check` builds every sample directory in sequence.
- **Requirements:** R11, R13, AE3.
- **Dependencies:** U2.
- **Files:** `build.gradle.kts`, `AGENTS.md`, `README.md` (samples mention).
- **Approach:** One registered `Exec` per sample from a list of sample directories (just `petstore` at this point), each depending on the same recordbuf jars and launcher, chained with `mustRunAfter` (KTD12). Later units add their directory to the list. `AGENTS.md` gets a short note on the samples, the shared proto and suite, and the check cost.
- **Test expectation:** none, build wiring; proved by `./gradlew check` running the Spring sample through the new task.
- **Verification:** `./gradlew build` at the root runs the Spring sample once, through the new task, and fails if a scenario fails.

### U4. DGS sample (GraphQL only)

- **Goal:** A Netflix DGS app serving the pet store over GraphQL with the generated schema and wiring.
- **Requirements:** R5, R6, R14, AE1.
- **Dependencies:** U3.
- **Files:** `samples/petstore-dgs/{settings.gradle.kts,build.gradle,gradle/libs.versions.toml,gradlew*,README.md}`, `samples/petstore-dgs/src/main/java/io/github/bijnagte/petstore/{PetStoreDgsApplication,domain/*,graphql/*}.java`, `samples/petstore-dgs/src/main/resources/{application.properties,schema/schema.graphqls}`, `samples/petstore-dgs/src/test/java/io/github/bijnagte/petstore/scenarios/Dgs*ScenariosTest.java`, `samples/petstore-dgs/src/test/java/io/github/bijnagte/petstore/graphql/DgsWiringTest.java`, `build.gradle.kts` (add to the sample list).
- **Approach:** DGS 12.2 on Spring Boot 4.2 (KTD9). Its own domain package (services, repositories, seed data, `Priced`), no REST, gRPC or Avro. Point DGS's schema locations at the generated `graphql/**` resources plus the runtime's scalar and federation files; apply the wiring in a `@DgsRuntimeWiring` method; build the federated schema through recordbuf, resolving any conflict with DGS's own federation per the Risks table. Data fetchers are `@DgsQuery`/`@DgsMutation`/`@DgsSubscription` methods reading inputs through `Inputs.argument`.
- **Patterns to follow:** `samples/petstore/src/main/java/io/github/bijnagte/petstore/graphql/GraphQlConfig.java` and the two GraphQL controllers; `samples/petstore/build.gradle` for the protoc wiring.
- **Test scenarios:**
  - Covers AE1. The GraphQL and subscription scenario classes pass against DGS; no REST or gRPC scenario is compiled.
  - `_service { sdl }` contains `@key(fields: "id")` on `Pet` and `Order` (sample test).
  - `Order.pets` for two orders resolves through one batch loader call (sample test counting loader invocations).
  - Error: a deleted pet in `Order.pets` yields `null` plus one error naming the id (suite scenario).
- **Verification:** `samples/petstore-dgs` builds green on its own and through root `check`.

### U5. Micronaut sample (full parity)

- **Goal:** A Micronaut app serving REST, gRPC, GraphQL and the Avro event log from the shared proto.
- **Requirements:** R7, R8, R14, R16.
- **Dependencies:** U3 (lands after U4).
- **Files:** `samples/petstore-micronaut/{settings.gradle.kts,build.gradle,gradle/libs.versions.toml,gradlew*,README.md}`, `samples/petstore-micronaut/src/main/java/io/github/bijnagte/petstore/{Application,domain/*,rest/*,grpc/*,graphql/*}.java`, `samples/petstore-micronaut/src/main/resources/{application.properties,graphql/schema.graphqls}`, `samples/petstore-micronaut/src/test/java/io/github/bijnagte/petstore/scenarios/Micronaut*ScenariosTest.java`, `samples/petstore-micronaut/src/test/java/io/github/bijnagte/petstore/grpc/GrpcReflectionTest.java`, `build.gradle.kts`.
- **Approach:** Latest Micronaut 4 with the `io.micronaut.application` Gradle plugin on Java 25 (KTD9, KTD10). Jackson databind with a `RecordbufJsonModule` bean; exception handlers producing the shared problem shape (KTD6); `micronaut-grpc-server-runtime` binding the services, plus `ProtoReflectionService`; a `GraphQL` bean built with `RecordbufGraphQl` from the generated and hand-written SDL, graphql-ws for subscriptions; the same Avro event log and class-trust setting as the Spring sample.
- **Patterns to follow:** the Spring sample's `domain/`, `rest/RestExceptionHandler`, `grpc/GrpcCalls`, `graphql/GraphQlConfig`.
- **Test scenarios:**
  - All four scenario directories pass against Micronaut, with graphql-ws subscriptions.
  - REST: an unparseable `priceCents` yields the same 400 problem body as Spring (suite scenario, shared contract).
  - gRPC: a blank name is `INVALID_ARGUMENT` naming the field (suite).
  - Sample test: gRPC reflection lists `petstore.v1.PetService` and `petstore.v1.OrderService`.
  - Sample test: cancelling a subscription unregisters the watcher.
- **Verification:** `samples/petstore-micronaut` builds green on its own and through root `check`.

### U6. Quarkus sample (full parity, SmallRye GraphQL)

- **Goal:** A Quarkus app serving REST, gRPC, code-first GraphQL and the Avro event log, with SmallRye gaps logged.
- **Requirements:** R9, R10, R14, R16, AE2.
- **Dependencies:** U3 (lands after U5).
- **Files:** `samples/petstore-quarkus/{settings.gradle.kts,build.gradle,gradle/libs.versions.toml,gradlew*,README.md}`, `samples/petstore-quarkus/src/main/java/io/github/bijnagte/petstore/{domain/*,rest/*,grpc/*,graphql/*}.java`, `samples/petstore-quarkus/src/main/resources/application.properties`, `samples/petstore-quarkus/src/test/java/io/github/bijnagte/petstore/scenarios/Quarkus*ScenariosTest.java`, `docs/known-findings.md`, `build.gradle.kts`.
- **Approach:** Latest Quarkus 3 on Java 25, protobuf Gradle plugin for recordbuf generation without `graphql=on` (KTD1, KTD2, KTD9). `@GraphQLApi` classes return the records; the `Order.pets` edge is a batched `@Source List<Order>` field. Subscriptions over graphql-ws. Federation is attempted with SmallRye's annotations only where they can apply to the generated records; each GraphQL scenario SmallRye cannot express is disabled in the Quarkus binding with a pointer to a new `docs/known-findings.md` entry (AE2). gRPC reflection enabled by config.
- **Execution note:** Run the GraphQL scenario classes first and classify each failure as glue (fix in sample) or gap (log) before writing more code.
- **Patterns to follow:** U5's REST error mapping and domain layer.
- **Test scenarios:**
  - REST, event and gRPC scenario classes pass in full.
  - GraphQL queries over `pets`, `pet(id)`, `order(id)` with `... on Dog { breed }` fragments pass.
  - Covers AE2. Each skipped GraphQL scenario names its `known-findings` entry, and that entry exists.
  - Subscription over graphql-ws completes on `DELIVERED`.
- **Verification:** `samples/petstore-quarkus` builds green on its own and through root `check`; `docs/known-findings.md` lists every Quarkus GraphQL gap.

### U7. Native images for Micronaut and Quarkus

- **Goal:** Both samples build as native executables and pass the full suite through `ExternalTarget`, with the needed metadata placed per KTD11.
- **Requirements:** R12, AE4.
- **Dependencies:** U5, U6.
- **Files:** `runtime/src/main/resources/META-INF/native-image/...`, `json/...`, `avro/...`, `graphql/...`, `grpc/...` (as discovered), generator sources for generated-output metadata if needed (with tests under `generator/src/test/java/...`), `samples/petstore-micronaut/build.gradle`, `samples/petstore-quarkus/build.gradle`, `samples/*/src/test/java/io/github/bijnagte/petstore/scenarios/External*ScenariosIT.java`.
- **Approach:** Each of the two samples gets a `nativeScenarioTest` task: build the native executable, launch it on free ports, wait for readiness, run the `External*` scenario classes with the ports as system properties, stop it. Fix failures by KTD11 placement. Generator-emitted metadata, if needed, is a resource file per generated package and does not change any existing `.java` output.
- **Execution note:** Discovery-first: run the native suite, add the narrowest metadata that fixes each failure, and keep a short list of what each entry is for in the module that ships it.
- **Test scenarios:**
  - The full suite passes against both native executables.
  - Covers AE4. Removing one runtime metadata entry makes a native scenario fail (checked once by hand; noted in the solution doc, not a permanent test).
  - Generator unit test: when native metadata is emitted, it lists the generated records and Avro twins of the file and nothing else.
- **Verification:** `./gradlew nativeScenarioTest` passes locally with GraalVM for Java 25 in both samples; the generator and fixtures coverage gates still pass.

### U8. Native CI workflow

- **Goal:** GitHub Actions builds and tests both native samples.
- **Requirements:** R12, R13.
- **Dependencies:** U7.
- **Files:** `.github/workflows/samples-native.yml`.
- **Approach:** A matrix over the two samples on `ubuntu-latest`, GraalVM for Java 25 via `graalvm/setup-graalvm`, running each sample's `nativeScenarioTest`. Triggers: pushes to `main`, pull requests touching `samples/**` or the runtime modules or the generator, and `workflow_dispatch`. Separate from `build.yml` so `check` never needs GraalVM.
- **Test expectation:** none, CI config; proved by a `workflow_dispatch` run going green.
- **Verification:** one green run of the workflow on the branch.

### U9. Documentation

- **Goal:** Adopters can find and run each sample and see what differs.
- **Requirements:** R14, R15.
- **Dependencies:** U4, U5, U6 for their READMEs (each lands with its sample); U8 for the site guide.
- **Files:** `samples/petstore-dgs/README.md`, `samples/petstore-micronaut/README.md`, `samples/petstore-quarkus/README.md`, `samples/scenarios/README.md`, `samples/petstore/README.md`, `site/docs/guides/petstore.md`, `site/mkdocs.yml` (only if the guide splits into pages), `README.md`.
- **Approach:** Each README follows the Spring one: a Mermaid overview, a "what it demonstrates" table, run commands, and a section on how the framework wires recordbuf; Quarkus and Micronaut add a native section. The scenarios README carries the coverage matrix: which scenario classes each sample runs, and which transports are not applicable (AE1). The site guide gains a per-framework comparison table (transports, GraphQL path, subscriptions transport, native) with no hard-coded versions.
- **Test expectation:** none, documentation; the docs workflow build is the check.
- **Verification:** the site builds (`docs.yml` locally or in CI) and every run command in the READMEs was executed once.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Full build, all JVM samples | `./gradlew build` at the repo root | every unit |
| One sample alone | `./gradlew build` in `samples/<sample>` | U1, U2, U4, U5, U6 |
| Formatting | `./gradlew spotlessCheck` (root and each sample; the suite is in every sample's Spotless target) | every code unit |
| Native suite | `./gradlew nativeScenarioTest` in `samples/petstore-micronaut` and `samples/petstore-quarkus` (GraalVM for Java 25) | U7, U8 |
| Native CI | `samples-native` workflow via `workflow_dispatch` | U8 |
| Generator changes | `./gradlew :recordbuf-generator:build :recordbuf-fixtures:build`, then `:recordbuf-generator:installDist` and regenerate a sample | U7, if the generator changes |
| Docs | the docs site build | U9 |

Goldens and the coverage minimums are untouched (Goal Capsule stop conditions).

---

## Definition of Done

- All four samples build and pass the shared suite on the JVM through root `./gradlew build`, with no GraalVM installed.
- Micronaut and Quarkus pass the full suite as native executables, locally and in the `samples-native` workflow.
- Every Quarkus GraphQL scenario that is skipped names an entry in `docs/known-findings.md`.
- Each sample has a README; the site guide covers all four; `AGENTS.md` describes the samples, the shared proto and suite, and the new check tasks.
- No fixture golden changed and no coverage minimum was lowered.
- Code from abandoned approaches (unused glue, experimental metadata entries, dead scenario helpers) is removed from the diff.
