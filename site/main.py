"""Macros for the recordbuf docs: resolve the latest release data at build time.

Two independent sources, because the two release channels publish independently:

* ``maven_version``: the latest version on Maven Central (``maven-metadata.xml`` of
  ``recordbuf-runtime``), so a coordinate never points at an unpublished version.
* ``release_*``: the latest GitHub release and its assets, so a download link never 404s.
* ``protobuf_version``: the protobuf-java version recordbuf is built with, from ``gradle/libs.versions.toml``.
* ``has_gradle_plugin`` and ``has_maven_plugin``: whether each build plugin is on Central at that version.

The build fails when a source cannot be read: a site with a stale or placeholder version is worse
than no deploy. ``RECORDBUF_VERSION`` and ``RECORDBUF_RELEASE_TAG`` override the lookups for local
and offline builds.
"""

import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

GROUP = "io.github.bijnagte.recordbuf"
REPO = "Bijnagte/recordbuf"
CENTRAL = "https://repo1.maven.org/maven2/" + GROUP.replace(".", "/")

# Release-asset platform suffix -> label. Order is the table order.
PLATFORMS = [
    ("osx-aarch_64", "macOS, Apple Silicon"),
    ("osx-x86_64", "macOS, Intel"),
    ("linux-x86_64", "Linux, Intel/AMD"),
    ("linux-aarch_64", "Linux, ARM"),
    ("windows-x86_64", "Windows, Intel/AMD"),
]

MODULES = [
    "recordbuf-runtime",
    "recordbuf-json",
    "recordbuf-avro",
    "recordbuf-graphql",
    "recordbuf-grpc",
    "recordbuf-options",
    "recordbuf-bom",
]


# Central and the GitHub API throttle shared CI runners (HTTP 429) and sometimes answer 5xx; both clear
# up within seconds, so they are retried. Anything else (a 404, a DNS failure) fails the build at once.
ATTEMPTS = 5
RETRYABLE = {429, 500, 502, 503, 504}


# Zensical re-executes this module for every rendered page (MkDocs loaded it once per
# build), so module-level state does not survive between pages. Stashing the cache in
# sys.modules keeps one cache alive for the whole build process: the release lookups
# run once per build, not once per page.
_MEMO = sys.modules.setdefault("_recordbuf_docs_memo", {})


def _memoized(fn):
    def wrapper(*args):
        key = (fn.__name__, args)
        if key not in _MEMO:
            _MEMO[key] = fn(*args)
        return _MEMO[key]

    return wrapper


def _get(url, headers=None):
    request = urllib.request.Request(url, headers=headers or {})
    for attempt in range(1, ATTEMPTS + 1):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code not in RETRYABLE or attempt == ATTEMPTS:
                raise RuntimeError(f"docs build cannot read {url}: {error}") from error
            status = error.code
            retry_after = error.headers.get("Retry-After", "") if error.headers else ""
            delay = min(int(retry_after), 60) if retry_after.isdigit() else 2**attempt
        except OSError as error:
            raise RuntimeError(f"docs build cannot read {url}: {error}") from error
        print(f"docs build: {url} answered HTTP {status}; retrying in {delay}s ({attempt}/{ATTEMPTS})")
        time.sleep(delay)
    raise AssertionError("unreachable")


@_memoized
def _central_version():
    override = os.environ.get("RECORDBUF_VERSION")
    if override:
        return override
    xml = _get(f"{CENTRAL}/recordbuf-runtime/maven-metadata.xml")
    release = ET.fromstring(xml).findtext("./versioning/release")
    if not release:
        raise RuntimeError("Central metadata for recordbuf-runtime has no <release> version")
    return release


@_memoized
def _has_plugin(artifact, override_variable, maven_version):
    """Whether a build plugin (``artifact``) is on Central at ``maven_version``.

    The plugins first ship after 0.x releases of the libraries did, so a page about one says so until it does.
    ``override_variable`` (``true`` or ``false``) forces the answer for local and offline builds.
    """
    override = os.environ.get(override_variable)
    if override:
        return override.lower() == "true"
    if os.environ.get("RECORDBUF_VERSION"):
        return True
    try:
        xml = _get(f"{CENTRAL}/{artifact}/maven-metadata.xml")
    except RuntimeError as error:
        if "HTTP Error 404" in str(error):
            return False
        raise
    versions = [v.text for v in ET.fromstring(xml).findall("./versioning/versions/version")]
    return maven_version in versions


def _has_gradle_plugin(maven_version):
    """Whether the Gradle plugin is on Central at ``maven_version``."""
    return _has_plugin("recordbuf-gradle-plugin", "RECORDBUF_GRADLE_PLUGIN", maven_version)


def _has_maven_plugin(maven_version):
    """Whether the Maven plugin is on Central at ``maven_version``."""
    return _has_plugin("recordbuf-maven-plugin", "RECORDBUF_MAVEN_PLUGIN", maven_version)


@_memoized
def _latest_release():
    headers = {"Accept": "application/vnd.github+json"}
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    release = json.loads(_get(f"https://api.github.com/repos/{REPO}/releases/latest", headers))
    return release["tag_name"], [asset["name"] for asset in release["assets"]]


def _protobuf_version():
    """The protobuf-java version in the repository's version catalog."""
    catalog = Path(__file__).resolve().parent.parent / "gradle/libs.versions.toml"
    found = re.search(r'^protobuf\s*=\s*"([^"]+)"', catalog.read_text(), re.MULTILINE)
    if not found:
        raise RuntimeError(f"no protobuf version in {catalog}")
    return found.group(1)


# The look of every flowchart, so that the pages cannot drift apart: ``{{ flow_style }}`` is the first line of
# the diagram and ``{{ flow_classes }}`` its last. A format has the same color everywhere. The text color is
# fixed because the fills are light in dark mode too. Sequence diagrams get theirs from assets/diagrams.css.
FLOW_STYLE = "%%{init: {'flowchart': {'curve': 'linear'}, 'themeVariables': {'fontSize': '15px'}}}%%"
FLOW_CLASSES = "\n".join(
    f"  classDef {name} fill:{fill},stroke:{stroke},stroke-width:{width}px,color:#263238"
    for name, fill, stroke, width in [
        ("hub", "#ffffff", "#00695c", 3),  # the .proto
        ("java", "#fffde7", "#f9a825", 2),  # records and other generated Java
        ("pb", "#f5f5f5", "#9e9e9e", 2),
        ("grpc", "#e8f5f3", "#26a69a", 2),
        ("json", "#e8eaf6", "#7986cb", 2),
        ("avro", "#fbe9e7", "#ff8a65", 2),
        ("gql", "#e0f2f1", "#00897b", 2),
        ("plain", "#ffffff", "#90a4ae", 2),  # your code, libraries, conditions
        ("fail", "#ffebee", "#e57373", 2),
    ]
)


def define_env(env):
    maven_version = _central_version()
    override_tag = os.environ.get("RECORDBUF_RELEASE_TAG")
    if override_tag:
        tag, assets = override_tag, None
    else:
        tag, assets = _latest_release()
    release_version = tag.removeprefix("v")
    download_base = f"https://github.com/{REPO}/releases/download/{tag}"

    def zip_name(platform):
        return f"protoc-gen-recordbuf-{release_version}-{platform}.zip"

    downloads = [
        {
            "platform": platform,
            "label": label,
            "name": zip_name(platform),
            "url": f"{download_base}/{zip_name(platform)}",
        }
        for platform, label in PLATFORMS
        if assets is None or zip_name(platform) in assets
    ]

    env.variables["maven_version"] = maven_version
    env.variables["protobuf_version"] = _protobuf_version()
    env.variables["flow_style"] = FLOW_STYLE
    env.variables["flow_classes"] = FLOW_CLASSES
    env.variables["release_tag"] = tag
    env.variables["release_version"] = release_version
    env.variables["group"] = GROUP
    env.variables["repo_url"] = f"https://github.com/{REPO}"
    env.variables["release_url"] = f"https://github.com/{REPO}/releases/tag/{tag}"
    env.variables["downloads"] = downloads
    # Whether the latest release has a Windows zip: pages that mention Windows say so only when it does.
    env.variables["has_windows"] = any(d["platform"].startswith("windows") for d in downloads)
    env.variables["checksums_url"] = f"{download_base}/checksums_sha256.txt"
    env.variables["modules"] = MODULES
    # Whether the latest Central version includes the Gradle plugin: until it does, the Gradle page says so.
    env.variables["has_gradle_plugin"] = _has_gradle_plugin(maven_version)
    # The same for the Maven plugin.
    env.variables["has_maven_plugin"] = _has_maven_plugin(maven_version)

    @env.macro
    def javadoc(module):
        return f"https://javadoc.io/doc/{GROUP}/{module}/{maven_version}"

    @env.macro
    def gradle(module, config="implementation"):
        return f'{config}("{GROUP}:{module}:{maven_version}")'

    @env.macro
    def gradle_groovy(module, config="implementation"):
        return f"{config} '{GROUP}:{module}:{maven_version}'"

    @env.macro
    def maven(module):
        return (
            "<dependency>\n"
            f"  <groupId>{GROUP}</groupId>\n"
            f"  <artifactId>{module}</artifactId>\n"
            f"  <version>{maven_version}</version>\n"
            "</dependency>"
        )
