# Docs site source

The adopter docs for recordbuf, built with [Zensical](https://zensical.org/), published to GitHub Pages by `.github/workflows/docs.yml`. `docs/` at the repo root is something else: it is the internal plans and notes store and is not published.

```text
site/
  mkdocs.yml        nav, theme, plugins
  main.py           macros that resolve the latest release data
  requirements.txt  pinned Python dependencies
  docs/             the pages (Markdown)
```

## Preview locally

```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
zensical serve        # http://127.0.0.1:8000
zensical build --strict
```

The build writes to `build/site` (inside `site/`), which is gitignored.

## Release data

Pages never hard-code a version. `main.py` provides these Jinja macros and variables:

| | Source | Use |
|---|---|---|
| `maven_version` | latest `<release>` in `maven-metadata.xml` of `recordbuf-runtime` on Maven Central | coordinates, Javadoc links, and the version of the plugin zip the recipes download (every Central version also has a release) |
| `protobuf_version` | `gradle/libs.versions.toml` | the protobuf-java version the codec is compared with, and the `protoc` the recipes pin |
| `release_version`, `release_tag`, `downloads`, `checksums_url` | latest GitHub release and its asset list | platform zip links (only assets that exist) |
| `gradle(module)`, `gradle_groovy(module)`, `maven(module)`, `javadoc(module)` | built from `maven_version` | dependency snippets and Javadoc URLs |

The build fails if either source cannot be read. To build offline or against a specific version, set `RECORDBUF_VERSION` and `RECORDBUF_RELEASE_TAG` (for example `RECORDBUF_VERSION=0.3.0 RECORDBUF_RELEASE_TAG=v0.3.0 zensical build --strict --clean`). Setting `RECORDBUF_RELEASE_TAG` skips the asset check and lists all four platform zips. Zensical caches build state, so a rebuild that changes only these variables (not the files) needs `--clean` to pick the new version up.

Code samples in the pages contain real values at build time, so any literal `{{` or `{%` in a page must be escaped for Jinja.

## Diagrams

Every flowchart starts with `{{ flow_style }}`, ends with `{{ flow_classes }}` and gives its nodes one of the classes
defined in `main.py` (`hub` for the `.proto`, `java`, one per format, `plain`, `fail`), so a format has the same color on
every page. Sequence diagrams get the same colors from `docs/assets/diagrams.css`.

## Keeping recipes true

The Gradle, Maven and `protoc` recipes under `docs/setup/` and the tutorial were each run against a released version in a scratch project before they were written down. When you change one, run it again.

## Code snippets

The landing page and the feature pages under `docs/features/` embed code from the pet store sample
(its generated output, and the app sources that use it) through `docs/snippets/<page>/`: one
directory per page, holding that page's own annotated copies, each registered in
`docs/snippets/inventory.json`. `SnippetDriftTest` in `samples/petstore` fails the build when a copy
no longer matches its source. Never fix
a drifted copy by hand: regenerate, re-copy and re-annotate. The workflow is in
[`docs/solutions/workflow-issues/adding-code-snippets-with-annotations.md`](../docs/solutions/workflow-issues/adding-code-snippets-with-annotations.md).

## Publishing

Pushes to `main` that touch `site/`, every finished `release` or `publish` workflow, and a daily schedule rebuild and deploy the site. Pull requests only build it. One-time setup: Settings, Pages, Source: GitHub Actions.
