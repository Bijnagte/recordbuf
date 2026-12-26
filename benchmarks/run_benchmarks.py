#!/usr/bin/env python3
"""Runs the JMH benchmarks and writes the result file and the tables of the docs page.

Usage, from anywhere in the repo:

    python3 benchmarks/run_benchmarks.py             # run everything, report
    python3 benchmarks/run_benchmarks.py --render-only   # report from the last run's JSON

Run it with nothing else busy on the machine.
"""

import argparse
import datetime
import json
import platform
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODULES = ["benchmarks", "benchmarks-avro-native"]
RESULTS = ROOT / "benchmarks/results/2026-workloads.md"
PAGE = ROOT / "site/docs/reference/performance.md"
WORKLOADS = ROOT / "benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/Workloads.java"
PACKAGE = "bijnagte.recordbuf.benchmarks."
# The commit that was measured, so that a later --render-only still names it.
MEASURED = ROOT / "benchmarks/build/results/jmh/commit.txt"
# Published numbers average several JVMs: one fork can be an outlier by a third.
FORKS = 3
# Bars in the docs theme's teal, the reference line in grey.
CHART_STYLE = '%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%'

# label, benchmark class suffix, size parameter
ROWS = [
    ("Small (3 fields)", "SmallMessage", None),
    ("Conformance (all field types)", "Conformance", None),
    ("Order, small", "Order", "small"),
    ("Order, large", "Order", "large"),
    ("Event, small", "Event", "small"),
    ("Event, large", "Event", "large"),
    ("Config, small", "Config", "small"),
    ("Config, large", "Config", "large"),
]


def load(files):
    """Maps (class, method, size) to (ops/s, error, bytes allocated per op)."""
    scores, runs = {}, []
    for file in files:
        for run in json.loads(Path(file).read_text()):
            name, method = run["benchmark"].removeprefix(PACKAGE).rsplit(".", 1)
            size = run.get("params", {}).get("size")
            alloc = next(
                v["score"] for k, v in run["secondaryMetrics"].items() if k.endswith("gc.alloc.rate.norm")
            )
            metric = run["primaryMetric"]
            scores[(name.removesuffix("Benchmark"), method, size)] = (
                metric["score"],
                float(metric["scoreError"]),
                alloc,
            )
            runs.append(run)
    return scores, runs


def get(scores, name, method, size):
    try:
        return scores[(name, method, size)]
    except KeyError:
        raise SystemExit(f"no result for {name}Benchmark.{method} (size={size})") from None


def proto_verdict(ours, java, interop):
    """Within 5% of protobuf-java or faster, faster than interop, under 20% more allocation."""
    misses = []
    if ours[0] < 0.95 * java[0]:
        misses.append("slower")
    if ours[0] <= interop[0]:
        misses.append("not above interop")
    if ours[2] > 1.2 * java[2]:
        misses.append("allocates more")
    return "Pass" if not misses else "**Miss:** " + ", ".join(misses)


def avro_encode_verdict(wrapper, converter, native):
    bar = converter[0] + 0.8 * max(native[0] - converter[0], 0)
    return "Pass" if wrapper[0] >= bar and wrapper[0] > converter[0] else "**Miss**"


def avro_decode_verdict(wrapper, converter):
    return "Pass" if wrapper[0] >= 1.25 * converter[0] else "**Miss**"


def ops(score):
    value = score[0]
    return f"{value / 1e6:.2f}M" if value >= 1e6 else f"{value / 1e3:.1f}K"


def table(header, rows):
    lines = ["| " + " | ".join(header) + " |"]
    lines.append("| --- |" + " ---: |" * (len(header) - 2) + " --- |")
    lines += ["| " + " | ".join(row) + " |" for row in rows]
    return "\n".join(lines)


def proto_sizes(source):
    return {
        (family.title(), size.lower()): int(n)
        for family, size, n in re.findall(r"(\w+?)_(SMALL|LARGE)_PROTO_BYTES = (\d+);", source)
    }


def summary(scores, sizes):
    """The headline: how many times protobuf-java's throughput recordbuf reaches."""
    rows = []
    for label, name, size in ROWS:
        ratios = [
            get(scores, name, ours, size)[0] / get(scores, name, java, size)[0]
            for ours, java in [("encode", "protoEncodeUncached"), ("decode", "protoDecode")]
        ]
        length = sizes.get((name, size))
        rows.append([label, str(length) if length else "-"] + [f"{r:.2f}x" for r in ratios])
    header = ["Message", "Protobuf bytes", "Encode", "Decode"]
    lines = table(header, rows).split("\n")
    lines[1] = "| --- | ---: | ---: | ---: |"
    return "\n".join(lines)


def tables(scores):
    encode, decode, avro_encode, avro_decode = [], [], [], []
    for label, name, size in ROWS:
        ours = get(scores, name, "encode", size)
        java = get(scores, name, "protoEncodeUncached", size)
        reused = get(scores, name, "protoEncode", size)
        interop = get(scores, name, "interopEncode", size)
        encode.append(
            [label, ops(ours), ops(java), ops(reused), ops(interop),
             f"{ours[2]:.0f} / {java[2]:.0f}", proto_verdict(ours, java, interop)]
        )
        ours = get(scores, name, "decode", size)
        java = get(scores, name, "protoDecode", size)
        interop = get(scores, name, "interopDecode", size)
        decode.append(
            [label, ops(ours), ops(java), ops(interop),
             f"{ours[2]:.0f} / {java[2]:.0f}", proto_verdict(ours, java, interop)]
        )
        avro = "Avro" + name
        for direction, out in [("Encode", avro_encode), ("Decode", avro_decode)]:
            wrapper = get(scores, avro, "wrapper" + direction, size)
            converter = get(scores, avro, "converter" + direction, size)
            native = get(scores, avro, "native" + direction, size)
            verdict = (
                avro_encode_verdict(wrapper, converter, native)
                if direction == "Encode"
                else avro_decode_verdict(wrapper, converter)
            )
            out.append(
                [label, ops(wrapper), ops(converter), ops(native),
                 f"{wrapper[2]:.0f} / {converter[2]:.0f} / {native[2]:.0f}", verdict]
            )
    avro_header = ["Message", "Wrapper", "Converter", "Native", "B/op (W / C / N)", "Bar"]
    return "\n\n".join(
        [
            "### Protobuf encode",
            table(["Message", "recordbuf", "protobuf-java", "protobuf-java, reused instance",
                   "via interop", "B/op (ours / Java)", "Bar"], encode),
            "### Protobuf decode",
            table(["Message", "recordbuf", "protobuf-java", "via interop",
                   "B/op (ours / Java)", "Bar"], decode),
            "### Direct or mapped",
            mapped_table(scores),
            "### Avro encode",
            table(avro_header, avro_encode),
            "### Avro decode",
            table(avro_header, avro_decode),
        ]
    )


def chart(title, unit, values, reference):
    """A horizontal Mermaid bar chart, with a line at the reference value."""
    labels = ", ".join(f'"{label}"' for label, _ in values)
    bars = ", ".join(f"{value:.2f}" for _, value in values)
    line = ", ".join(f"{reference:.2f}" for _ in values)
    top = max([reference] + [value for _, value in values]) * 1.1
    return "\n".join(
        [
            "```mermaid",
            CHART_STYLE,
            "xychart-beta horizontal",
            f'    title "{title}"',
            f"    x-axis [{labels}]",
            f'    y-axis "{unit}" 0 --> {top:.1f}',
            f"    bar [{bars}]",
            f"    line [{line}]",
            "```",
        ]
    )


def short(label):
    return label.replace(" (3 fields)", "").replace(" (all field types)", "")


def ratios(scores, prefix, ours, theirs, metric):
    """ours / theirs per message; metric 0 is throughput, 2 is bytes allocated."""
    return [
        (
            short(label),
            get(scores, prefix + name, ours, size)[metric]
            / get(scores, prefix + name, theirs, size)[metric],
        )
        for label, name, size in ROWS
    ]


SPEED = (0, "longer is faster")
MEMORY = (2, "shorter allocates less")

# heading, explanation, baseline name, class prefix, [(direction, ours, theirs)]
SECTIONS = [
    (
        "recordbuf against protobuf-java",
        "The generated codec compared with protobuf-java encoding and decoding its own classes.",
        "protobuf-java",
        "",
        [("encode", "encode", "protoEncodeUncached"), ("decode", "decode", "protoDecode")],
    ),
    (
        "Direct or mapped",
        "The generated codec compared with going through protobuf-java classes and converting to "
        "or from the record, as you would to use your own model with protobuf-java. The generated "
        "converter stands in for your mapping code.",
        "the mapped path",
        "",
        [("encode", "encode", "interopEncode"), ("decode", "decode", "interopDecode")],
    ),
    (
        "Avro: wrapper against converter",
        "The wrapper compared with copying the record into Avro's generated class first.",
        "the converter",
        "Avro",
        [
            ("encode", "wrapperEncode", "converterEncode"),
            ("decode", "wrapperDecode", "converterDecode"),
        ],
    ),
]


def headline(scores):
    """The first section's speed charts, which the docs page opens with."""
    return charts(scores, SECTIONS[:1], [SPEED]).split("\n\n", 2)[2]


def charts(scores, sections=SECTIONS, metrics=(SPEED, MEMORY)):
    """Speed and allocation as multiples of the alternative a user would otherwise pick."""
    out = []
    for heading, explanation, baseline, prefix, directions in sections:
        out += [f"### {heading}", explanation]
        for metric, reading in metrics:
            what = "speed" if metric == 0 else "memory allocated"
            for direction, ours, theirs in directions:
                values = ratios(scores, prefix, ours, theirs, metric)
                title = f"{direction.title()} {what}"
                out.append(chart(title, f"times {baseline} ({reading})", values, 1.0))
    return "\n\n".join(out)


def mapped_table(scores):
    """The absolute numbers behind the direct-or-mapped charts."""
    rows = []
    for label, name, size in ROWS:
        row = [label]
        for direct, mapped in [("encode", "interopEncode"), ("decode", "interopDecode")]:
            ours = get(scores, name, direct, size)
            theirs = get(scores, name, mapped, size)
            row += [ops(ours), ops(theirs), f"{ours[2]:.0f} / {theirs[2]:.0f}"]
        rows.append(row)
    header = [
        "Message",
        "Encode direct",
        "Encode mapped",
        "Encode B/op (direct / mapped)",
        "Decode direct",
        "Decode mapped",
        "Decode B/op (direct / mapped)",
    ]
    lines = table(header, rows).split("\n")
    lines[1] = "| --- |" + " ---: |" * (len(header) - 1)
    return "\n".join(lines)


def replace_region(text, name, body):
    start, end = f"<!-- {name}:start -->", f"<!-- {name}:end -->"
    if start not in text or end not in text:
        raise SystemExit(f"markers for region '{name}' are missing")
    head, rest = text.split(start, 1)
    tail = rest.split(end, 1)[1]
    return f"{head}{start}\n\n{body}\n\n{end}{tail}"


def output(*command):
    done = subprocess.run(command, capture_output=True, text=True, cwd=ROOT, check=False)
    return (done.stdout or done.stderr).strip()


def protobuf_version(catalog):
    """The protobuf-java version in a Gradle version catalog; the results depend on it."""
    found = re.search(r'^protobuf\s*=\s*"([^"]+)"', catalog, re.MULTILINE)
    if not found:
        raise SystemExit("no protobuf version in gradle/libs.versions.toml")
    return found.group(1)


def environment(runs):
    commit = MEASURED.read_text().strip()
    # The catalog of the measured commit, which a later --render-only may no longer have checked out.
    protobuf = protobuf_version(output("git", "show", f"{commit}:gradle/libs.versions.toml"))
    machine = output("sysctl", "-n", "machdep.cpu.brand_string") or platform.processor()
    memory = output("sysctl", "-n", "hw.memsize")
    memory = f", {int(memory) // 2**30} GiB" if memory.isdigit() else ""
    run = runs[0]
    return "\n".join(
        [
            f"- Measured {datetime.date.today()} at commit `{commit}`.",
            f"- Machine: {machine}{memory}, {platform.system()} {platform.release()} ({platform.machine()}).",
            f"- JDK {run['jdkVersion']} ({run['vmName']}), JMH {run['jmhVersion']}.",
            f"- protobuf-java {protobuf}.",
            f"- Throughput mode, {run['warmupIterations']} x {run['warmupTime']} warmup, "
            f"{run['measurementIterations']} x {run['measurementTime']} measurement, "
            f"{run['forks']} fork, `gc` profiler.",
        ]
    )


def report():
    files = [ROOT / module / "build/results/jmh/results.json" for module in MODULES]
    scores, runs = load(files)
    head = summary(scores, proto_sizes(WORKLOADS.read_text()))
    body, env, graphs = tables(scores), environment(runs), charts(scores)
    raw = "\n".join(
        f"{run['benchmark'].removeprefix(PACKAGE)} {run.get('params', {}).get('size', '')} "
        f"{run['primaryMetric']['score']:.0f} +- {float(run['primaryMetric']['scoreError']):.0f} ops/s"
        for run in runs
    )
    page = replace_region(PAGE.read_text(), "benchmarks-summary", headline(scores) + "\n\n" + head)
    memory = charts(scores, SECTIONS[:1], [MEMORY])
    page = replace_region(page, "benchmarks-charts", memory + "\n\n" + charts(scores, SECTIONS[1:]))
    page = replace_region(page, "benchmarks-tables", env + "\n\n" + body)
    RESULTS.write_text(
        "# Workload benchmarks\n\nWritten by `python3 benchmarks/run_benchmarks.py`.\n\n"
        f"{env}\n\n## Charts\n\n{graphs}\n\n## recordbuf against protobuf-java\n\n{head}\n\n{body}\n\n"
        f"## All scores\n\n```\n{raw}\n```\n"
    )
    PAGE.write_text(page)
    print(f"wrote {RESULTS.relative_to(ROOT)} and {PAGE.relative_to(ROOT)}")


def run_benchmarks():
    command = ["./gradlew", "--no-parallel", f"-PjmhForks={FORKS}"]
    for module in MODULES:
        command += [f":recordbuf-{module}:jmh", "--rerun"]
    commit = output("git", "rev-parse", "--short", "HEAD")
    subprocess.run(command, cwd=ROOT, check=True)
    MEASURED.write_text(commit + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--render-only", action="store_true", help="report from existing JSON")
    if not parser.parse_args().render_only:
        run_benchmarks()
    report()


if __name__ == "__main__":
    main()
