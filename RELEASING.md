# Releasing

For maintainers. The tag is the version: `v0.0.2` publishes `0.0.2`.

## Before

On the `main` commit to release:

1. **Benchmarks.** Run `python3 benchmarks/run_benchmarks.py` with nothing else running on the machine. It measures everything
   in three forks, and rewrites `benchmarks/results/2026-workloads.md` and the
   [performance page](https://bijnagte.github.io/recordbuf/reference/performance/). Compare with the previous numbers in the
   diff, look into anything that got clearly slower or allocates more, and merge the result.
2. **Java version.** `release.yml` and `publish.yml` name one exact Temurin version, and the zips contain it. Raise all
   three places to the newest Java 25 update. The workflows download it afresh and fail if its signature is not valid.
3. **Release workflow.** Run `release` by hand from the Actions tab. It builds and tests the zip of every platform and
   releases nothing.
4. **Library versions.** Run the `compat` workflow by hand, which tests the newest protobuf-java, Avro and grpc-java.

## Release

Push the tag:

```bash
git tag v0.0.2
git push origin v0.0.2
```

The `publish` workflow (`.github/workflows/publish.yml`) runs on every `v*` tag. It rejects tags that are not
`v<major>.<minor>.<patch>[-qualifier]`, builds the project, and uploads every artifact to the Central Portal as one
deployment. Then, in the [Central Portal](https://central.sonatype.com/publishing/deployments), open the new deployment,
check it, and click **Publish**. Nothing reaches Central until you do (the deployer runs with `stage = UPLOAD`).
Central never overwrites a version, so a tag that published something wrong needs a new version, not a re-push of the
same tag.

The same tag also triggers `.github/workflows/release.yml`, which creates the GitHub release and attaches the
platform zips described under [the install page](https://bijnagte.github.io/recordbuf/install/). The two workflows are independent: a failure
in one does not stop the other. The release workflow needs no secrets beyond the built-in `GITHUB_TOKEN`.

**A published GitHub release is final.** The repository has immutable releases, so its zips and its tag cannot change, and
the tag name cannot be used again even after deleting the release. JReleaser therefore uploads to a draft and publishes
it last. If the release job fails halfway, delete the draft it left on the releases page and re-run the job.

The zips are built by [JReleaser](https://jreleaser.org/guide/latest/reference/assemble/jlink.html) (its jlink
assembler), configured at the end of `generator/build.gradle.kts`. Each platform's zip is built on a runner of that
platform (a matrix in `release.yml`), so the runtime inside it is that platform's own Temurin build, and each zip is
smoke-tested there. A final job attaches the five zips to the release (Linux and macOS on Intel and ARM, Windows on Intel). Running the `release` workflow by hand (`workflow_dispatch`) builds and smoke-tests every zip without creating a release. To build the zip for your own platform locally,
run `./gradlew :recordbuf-generator:jreleaserAssemble`.

## After

1. Click **Publish** in the Central Portal.
2. Add the breaking changes to the top of the GitHub release's notes. The generated notes list only the commits.
3. Set `api-baseline` in `gradle/libs.versions.toml` to the release, so `apiCheck` compares with it, and remove the lines
   of `config/api/accepted-breaks.txt` that it then rejects.

After a release, the docs site refreshes itself: the `docs` workflow runs when `release` or `publish` finishes, and daily (which catches the manual Publish click in the Central Portal), and reads the new version from Central and the GitHub release. There is no version to bump by hand.

## What is published

The modules a consumer puts on a classpath publish to Maven Central through the Central Portal under `io.github.bijnagte.recordbuf`:
`recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, `recordbuf-grpc`, `recordbuf-options`,
the thin `recordbuf-generator` and its `recordbuf-codegen` dependency, the Gradle plugin (`recordbuf-gradle-plugin` and its plugin marker) and the Maven plugin (`recordbuf-maven-plugin`, which needs no marker),
plus the `recordbuf-bom` platform (a POM that lists the modules and the aligned third-party versions, with no jars of its own).
`fixtures/` is never published. The executable fat jar and the per-platform zips of the CLI and protoc plugin stay on the GitHub release, which keeps their large jars (the fat jar alone is about 20 MB) off Central.
`recordbuf-options` is a jar whose only content is `recordbuf_options.proto` at its root. Consumers who import
`recordbuf_options.proto` get it by adding the jar's contents to their `protoc -I` path (for example, unzip it into
a directory and pass that directory with `-I`). It imports `google/protobuf/descriptor.proto`, which protoc provides itself.
Publishing uses Gradle's built-in `maven-publish` to stage every module into one directory (wiring in the root
`build.gradle.kts`), and [JReleaser](https://jreleaser.org/guide/latest/reference/deploy/maven/maven-central.html) to sign
the staged files and upload them to the Central Portal (wiring at the end of `generator/build.gradle.kts`). The Maven plugin stages
through its own `distributionManagement` repository (the root's `mavenPluginStage` task runs `maven-plugin/mvnw deploy` into the same
directory). There is no other publishing plugin.

## Try it locally

Local builds use `0.0.1-SNAPSHOT` unless you pass `-PreleaseVersion=x.y.z`.

These need no key and no credentials:

- `./gradlew publishToMavenLocal` installs every module into `~/.m2`.
- `./gradlew publishAllPublicationsToStagingRepository` stages them into `build/staging-deploy`, which is what the
  deployment uploads.

## One-time setup

Repository settings that protect a release:

- **Immutable releases** are on (Settings → General → Releases). `immutableRelease` in `generator/build.gradle.kts` depends on it.
- **The tag ruleset `release tags`** blocks moving and deleting `v*` tags, for admins too.
- **Actions** must be pinned to a full commit SHA, and workflows from outside contributors need approval to run.

The wrappers check the download of Gradle and Maven against `distributionSha256Sum`. When you raise a version by hand,
take the new sum from `https://services.gradle.org/distributions/gradle-<version>-bin.zip.sha256`. Maven publishes only a
SHA-512: check the zip against that, then use its `shasum -a 256`.

Repository secrets, used by `.github/workflows/publish.yml`:

| Secret | Value |
|---|---|
| `MAVEN_CENTRAL_USERNAME` / `MAVEN_CENTRAL_PASSWORD` | A user token from the Central Portal (Account → Generate User Token). Not your login password. |
| `GPG_PRIVATE_KEY` | `gpg --armor --export-secret-keys <KEY_ID>` (ASCII-armored secret key). |
| `GPG_PASSPHRASE` | The key's passphrase. Leave empty if the key has none. |

The namespace `io.github.bijnagte` must be verified in the Central Portal before the first upload. Create a key with
`gpg --full-generate-key`, and publish its public part to a keyserver such as `keys.openpgp.org`, or Central cannot
verify the signatures. (JReleaser reads the key ID from the key itself, so there is no key-ID secret.)

The workflow maps those secrets onto the variables JReleaser reads: `JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME` and
`_PASSWORD`, and `JRELEASER_GPG_SECRET_KEY` and `JRELEASER_GPG_PASSPHRASE`. Signing is on only when
`JRELEASER_GPG_SECRET_KEY` is set, so the GitHub release workflow and local runs need no key.
