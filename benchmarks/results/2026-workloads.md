# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-22 at commit `2668de17`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

## Charts

### recordbuf against protobuf-java

The generated codec compared with protobuf-java encoding and decoding its own classes.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 5.1
    bar [1.12, 4.62, 1.47, 1.15, 1.00, 1.45, 0.65, 1.53]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [0.99, 1.71, 1.39, 1.31, 1.30, 1.25, 1.57, 1.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.4
    bar [1.00, 0.03, 1.29, 1.10, 1.04, 1.07, 0.72, 0.92]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.3
    bar [1.21, 0.97, 0.98, 1.15, 0.98, 1.11, 0.66, 0.68]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 12.2
    bar [1.65, 11.12, 1.11, 1.35, 0.73, 1.59, 1.03, 1.81]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.7
    bar [1.03, 4.25, 1.67, 1.65, 1.70, 1.57, 2.07, 1.88]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.01, 0.56, 0.67, 0.43, 0.70, 0.22, 0.36]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.2
    bar [1.08, 0.25, 0.72, 0.75, 0.71, 0.79, 0.44, 0.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Avro: wrapper against converter

The wrapper compared with copying the record into Avro's generated class first.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 19.0
    bar [1.60, 17.29, 2.46, 2.05, 2.58, 1.46, 1.50, 1.18]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.27, 3.97, 1.85, 1.51, 1.64, 1.18, 2.27, 2.53]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.66, 0.03, 0.24, 0.26, 0.36, 0.31, 0.21, 0.23]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.56, 0.38, 0.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

## recordbuf against protobuf-java

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.12x | 0.99x |
| Conformance (all field types) | - | 4.62x | 1.71x |
| Order, small | 228 | 1.47x | 1.39x |
| Order, large | 5152 | 1.15x | 1.31x |
| Event, small | 101 | 1.00x | 1.30x |
| Event, large | 3754 | 1.45x | 1.25x |
| Config, small | 132 | 0.65x | 1.57x |
| Config, large | 19702 | 1.53x | 1.48x |

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 10.04M | 8.95M | 39.08M | 6.10M | 136 / 136 | Pass |
| Conformance (all field types) | 9.95M | 2.15M | 4.24M | 894.1K | 128 / 3840 | Pass |
| Order, small | 3.21M | 2.18M | 2.77M | 2.89M | 952 / 736 | **Miss:** allocates more |
| Order, large | 212.3K | 184.7K | 323.7K | 157.3K | 16493 / 14984 | Pass |
| Event, small | 4.03M | 4.02M | 5.76M | 5.50M | 424 / 408 | **Miss:** not above interop |
| Event, large | 278.8K | 192.5K | 435.2K | 175.9K | 12408 / 11568 | Pass |
| Config, small | 2.33M | 3.59M | 2.81M | 2.26M | 653 / 904 | **Miss:** slower |
| Config, large | 30.0K | 19.7K | 31.2K | 16.6K | 78912 / 85336 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.61M | 13.72M | 13.28M | 544 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.76M | 2.78M | 1.12M | 1608 / 1656 | Pass |
| Order, small | 3.48M | 2.50M | 2.08M | 2232 / 2280 | Pass |
| Order, large | 225.7K | 172.2K | 136.4K | 31872 / 27760 | Pass |
| Event, small | 6.75M | 5.20M | 3.97M | 1056 / 1080 | Pass |
| Event, large | 300.9K | 240.6K | 191.3K | 23984 / 21648 | Pass |
| Config, small | 3.65M | 2.33M | 1.76M | 1920 / 2920 | Pass |
| Config, large | 27.2K | 18.3K | 14.5K | 199803 / 294216 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 10.04M | 6.10M | 136 / 216 | 13.61M | 13.28M | 544 / 504 |
| Conformance (all field types) | 9.95M | 894.1K | 128 / 11016 | 4.76M | 1.12M | 1608 / 6416 |
| Order, small | 3.21M | 2.89M | 952 / 1688 | 3.48M | 2.08M | 2232 / 3080 |
| Order, large | 212.3K | 157.3K | 16493 / 24560 | 225.7K | 136.4K | 31872 / 42288 |
| Event, small | 4.03M | 5.50M | 424 / 984 | 6.75M | 3.97M | 1056 / 1496 |
| Event, large | 278.8K | 175.9K | 12408 / 17624 | 300.9K | 191.3K | 23984 / 30280 |
| Config, small | 2.33M | 2.26M | 653 / 3005 | 3.65M | 1.76M | 1920 / 4344 |
| Config, large | 30.0K | 16.6K | 78912 / 218096 | 27.2K | 14.5K | 199803 / 419288 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.17M | 15.76M | 16.07M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.76M | 390.8K | 765.2K | 352 / 12539 / 2928 | Pass |
| Order, small | 4.63M | 1.88M | 2.29M | 432 / 1784 / 784 | Pass |
| Order, large | 289.2K | 140.9K | 171.4K | 5205 / 20320 / 11144 | Pass |
| Event, small | 10.21M | 3.95M | 4.11M | 344 / 960 / 392 | Pass |
| Event, large | 311.4K | 213.3K | 272.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.63M | 2.43M | 3.82M | 408 / 1920 / 352 | Pass |
| Config, large | 24.1K | 20.4K | 27.9K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.21M | 6.49M | 9.92M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.28M | 321.7K | 737.3K | 4563 / 17544 / 3984 | Pass |
| Order, small | 2.43M | 1.31M | 2.42M | 2336 / 5285 / 2392 | Pass |
| Order, large | 166.7K | 110.6K | 190.2K | 32211 / 63512 / 31944 | Pass |
| Event, small | 4.22M | 2.57M | 5.93M | 1176 / 2424 / 1072 | Pass |
| Event, large | 187.4K | 159.0K | 292.7K | 25395 / 45736 / 22832 | **Miss** |
| Config, small | 2.52M | 1.11M | 3.25M | 2432 / 6347 / 1984 | Pass |
| Config, large | 20.5K | 8.1K | 28.3K | 302928 / 812937 / 224744 | Pass |

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2517673 +- 9042 ops/s
AvroConfigBenchmark.wrapperDecode large 20547 +- 162 ops/s
AvroConfigBenchmark.wrapperEncode small 3634787 +- 13082 ops/s
AvroConfigBenchmark.wrapperEncode large 24095 +- 110 ops/s
AvroConformanceBenchmark.wrapperDecode  1277650 +- 9681 ops/s
AvroConformanceBenchmark.wrapperEncode  6756652 +- 16822 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  709221 +- 6493 ops/s
AvroEventBenchmark.wrapperDecode small 4217605 +- 68954 ops/s
AvroEventBenchmark.wrapperDecode large 187421 +- 5261 ops/s
AvroEventBenchmark.wrapperEncode small 10214867 +- 80670 ops/s
AvroEventBenchmark.wrapperEncode large 311441 +- 4506 ops/s
AvroOrderBenchmark.wrapperDecode small 2427362 +- 6897 ops/s
AvroOrderBenchmark.wrapperDecode large 166676 +- 402 ops/s
AvroOrderBenchmark.wrapperEncode small 4626268 +- 14624 ops/s
AvroOrderBenchmark.wrapperEncode large 289232 +- 3922 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8210614 +- 30750 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25170562 +- 75540 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13870593 +- 138526 ops/s
ConfigBenchmark.decode small 3651235 +- 41941 ops/s
ConfigBenchmark.decode large 27199 +- 385 ops/s
ConfigBenchmark.encode small 2325933 +- 160443 ops/s
ConfigBenchmark.encode large 30016 +- 282 ops/s
ConfigBenchmark.fromProto small 8927663 +- 15352 ops/s
ConfigBenchmark.fromProto large 75178 +- 272 ops/s
ConfigBenchmark.interopDecode small 1763379 +- 35464 ops/s
ConfigBenchmark.interopDecode large 14461 +- 65 ops/s
ConfigBenchmark.interopEncode small 2262397 +- 14233 ops/s
ConfigBenchmark.interopEncode large 16552 +- 128 ops/s
ConfigBenchmark.protoDecode small 2331772 +- 15807 ops/s
ConfigBenchmark.protoDecode large 18320 +- 62 ops/s
ConfigBenchmark.protoEncode small 2812016 +- 115876 ops/s
ConfigBenchmark.protoEncode large 31192 +- 549 ops/s
ConfigBenchmark.protoEncodeUncached small 3586656 +- 46778 ops/s
ConfigBenchmark.protoEncodeUncached large 19652 +- 454 ops/s
ConfigBenchmark.toProto small 6079069 +- 15361 ops/s
ConfigBenchmark.toProto large 62348 +- 464 ops/s
ConformanceBenchmark.decode  4755898 +- 15544 ops/s
ConformanceBenchmark.encode  9945891 +- 58822 ops/s
ConformanceBenchmark.fromProto  1875580 +- 3257 ops/s
ConformanceBenchmark.interopDecode  1117871 +- 4693 ops/s
ConformanceBenchmark.interopEncode  894121 +- 11254 ops/s
ConformanceBenchmark.protoDecode  2777913 +- 22842 ops/s
ConformanceBenchmark.protoEncode  4237202 +- 6371 ops/s
ConformanceBenchmark.protoEncodeUncached  2150976 +- 15690 ops/s
ConformanceBenchmark.toProto  1687455 +- 5588 ops/s
EventBenchmark.decode small 6754774 +- 27925 ops/s
EventBenchmark.decode large 300874 +- 2690 ops/s
EventBenchmark.encode small 4029875 +- 181976 ops/s
EventBenchmark.encode large 278790 +- 1412 ops/s
EventBenchmark.fromProto small 22913968 +- 114845 ops/s
EventBenchmark.fromProto large 1177113 +- 2821 ops/s
EventBenchmark.interopDecode small 3967282 +- 68481 ops/s
EventBenchmark.interopDecode large 191278 +- 465 ops/s
EventBenchmark.interopEncode small 5501104 +- 233954 ops/s
EventBenchmark.interopEncode large 175854 +- 1070 ops/s
EventBenchmark.protoDecode small 5196142 +- 82289 ops/s
EventBenchmark.protoDecode large 240619 +- 2109 ops/s
EventBenchmark.protoEncode small 5761687 +- 290106 ops/s
EventBenchmark.protoEncode large 435164 +- 3460 ops/s
EventBenchmark.protoEncodeUncached small 4021586 +- 154460 ops/s
EventBenchmark.protoEncodeUncached large 192472 +- 3600 ops/s
EventBenchmark.toProto small 22015030 +- 38157 ops/s
EventBenchmark.toProto large 1380579 +- 13287 ops/s
OrderBenchmark.decode small 3478265 +- 12338 ops/s
OrderBenchmark.decode large 225701 +- 587 ops/s
OrderBenchmark.encode small 3211555 +- 61811 ops/s
OrderBenchmark.encode large 212256 +- 4224 ops/s
OrderBenchmark.fromProto small 14614918 +- 22076 ops/s
OrderBenchmark.fromProto large 757809 +- 1468 ops/s
OrderBenchmark.interopDecode small 2083201 +- 12525 ops/s
OrderBenchmark.interopDecode large 136440 +- 378 ops/s
OrderBenchmark.interopEncode small 2886499 +- 8902 ops/s
OrderBenchmark.interopEncode large 157343 +- 1036 ops/s
OrderBenchmark.protoDecode small 2504448 +- 13127 ops/s
OrderBenchmark.protoDecode large 172173 +- 554 ops/s
OrderBenchmark.protoEncode small 2772834 +- 93403 ops/s
OrderBenchmark.protoEncode large 323653 +- 10492 ops/s
OrderBenchmark.protoEncodeUncached small 2180245 +- 95685 ops/s
OrderBenchmark.protoEncodeUncached large 184693 +- 2177 ops/s
OrderBenchmark.toProto small 12602571 +- 22708 ops/s
OrderBenchmark.toProto large 1019241 +- 2035 ops/s
SmallMessageBenchmark.decode  13614688 +- 26385 ops/s
SmallMessageBenchmark.encode  10039093 +- 675870 ops/s
SmallMessageBenchmark.fromProto  124345221 +- 171036 ops/s
SmallMessageBenchmark.interopDecode  13279668 +- 185438 ops/s
SmallMessageBenchmark.interopEncode  6098848 +- 312649 ops/s
SmallMessageBenchmark.protoDecode  13721205 +- 275393 ops/s
SmallMessageBenchmark.protoEncode  39082903 +- 728577 ops/s
SmallMessageBenchmark.protoEncodeUncached  8950851 +- 483248 ops/s
SmallMessageBenchmark.toProto  43442022 +- 96747 ops/s
ViolationBenchmark.decode  2669449 +- 34790 ops/s
ViolationBenchmark.decode  683168 +- 5368 ops/s
ViolationBenchmark.decode  124194 +- 455 ops/s
ViolationBenchmark.decode  1519 +- 7 ops/s
AvroConfigBenchmark.converterDecode small 1110936 +- 82317 ops/s
AvroConfigBenchmark.converterDecode large 8126 +- 65 ops/s
AvroConfigBenchmark.converterEncode small 2425849 +- 14253 ops/s
AvroConfigBenchmark.converterEncode large 20357 +- 286 ops/s
AvroConfigBenchmark.nativeDecode small 3247771 +- 13626 ops/s
AvroConfigBenchmark.nativeDecode large 28328 +- 1289 ops/s
AvroConfigBenchmark.nativeEncode small 3815289 +- 33596 ops/s
AvroConfigBenchmark.nativeEncode large 27946 +- 78 ops/s
AvroConformanceBenchmark.converterDecode  321740 +- 4767 ops/s
AvroConformanceBenchmark.converterEncode  390795 +- 5152 ops/s
AvroConformanceBenchmark.nativeDecode  737303 +- 3460 ops/s
AvroConformanceBenchmark.nativeEncode  765247 +- 2343 ops/s
AvroEventBenchmark.converterDecode small 2567939 +- 25084 ops/s
AvroEventBenchmark.converterDecode large 159024 +- 591 ops/s
AvroEventBenchmark.converterEncode small 3951615 +- 35591 ops/s
AvroEventBenchmark.converterEncode large 213254 +- 5781 ops/s
AvroEventBenchmark.nativeDecode small 5932687 +- 245535 ops/s
AvroEventBenchmark.nativeDecode large 292694 +- 954 ops/s
AvroEventBenchmark.nativeEncode small 4114572 +- 175439 ops/s
AvroEventBenchmark.nativeEncode large 272119 +- 1223 ops/s
AvroOrderBenchmark.converterDecode small 1310846 +- 4699 ops/s
AvroOrderBenchmark.converterDecode large 110555 +- 712 ops/s
AvroOrderBenchmark.converterEncode small 1881308 +- 12105 ops/s
AvroOrderBenchmark.converterEncode large 140941 +- 555 ops/s
AvroOrderBenchmark.nativeDecode small 2415714 +- 6644 ops/s
AvroOrderBenchmark.nativeDecode large 190203 +- 541 ops/s
AvroOrderBenchmark.nativeEncode small 2291701 +- 12341 ops/s
AvroOrderBenchmark.nativeEncode large 171354 +- 1236 ops/s
AvroSmallMessageBenchmark.converterDecode  6488989 +- 23169 ops/s
AvroSmallMessageBenchmark.converterEncode  15762177 +- 152605 ops/s
AvroSmallMessageBenchmark.nativeDecode  9924483 +- 35636 ops/s
AvroSmallMessageBenchmark.nativeEncode  16069711 +- 245882 ops/s
```
