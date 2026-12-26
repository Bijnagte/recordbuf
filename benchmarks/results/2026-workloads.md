# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-26 at commit `68d68755`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

## Charts

### recordbuf against protobuf-java

The generated codec compared with protobuf-java encoding and decoding its own classes.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 2.9
    bar [2.67, 0.99, 1.28, 0.99, 0.90, 1.31, 1.00, 1.50]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [1.30, 1.73, 1.12, 1.15, 0.98, 1.18, 1.49, 1.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.00, 1.23, 1.29, 1.12, 1.10, 1.10, 1.34, 0.94]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.39, 0.97, 1.15, 1.13, 1.05, 1.18, 0.71, 0.69]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 7.1
    bar [3.93, 6.42, 1.19, 1.28, 0.83, 1.54, 1.26, 1.87]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.7
    bar [1.34, 4.26, 1.28, 1.45, 1.32, 1.41, 2.07, 1.75]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.03, 0.56, 0.67, 0.46, 0.71, 0.25, 0.35]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.4
    bar [1.24, 0.27, 0.84, 0.75, 0.76, 0.79, 0.46, 0.47]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Avro: wrapper against converter

The wrapper compared with copying the record into Avro's generated class first.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 18.2
    bar [1.61, 16.53, 2.41, 2.13, 2.53, 1.61, 1.48, 1.19]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.31, 4.01, 1.84, 1.49, 1.70, 1.15, 2.44, 2.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.66, 0.03, 0.26, 0.26, 0.36, 0.31, 0.21, 0.23]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.64, 0.36, 0.39]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

## recordbuf against protobuf-java

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 2.67x | 1.30x |
| Conformance (all field types) | - | 0.99x | 1.73x |
| Order, small | 228 | 1.28x | 1.12x |
| Order, large | 5152 | 0.99x | 1.15x |
| Event, small | 101 | 0.90x | 0.98x |
| Event, large | 3754 | 1.31x | 1.18x |
| Config, small | 132 | 1.00x | 1.49x |
| Config, large | 19702 | 1.50x | 1.37x |

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 37.60M | 14.11M | 49.50M | 9.56M | 136 / 136 | Pass |
| Conformance (all field types) | 10.08M | 10.14M | 17.56M | 1.57M | 128 / 104 | **Miss:** slower, allocates more |
| Order, small | 3.81M | 2.98M | 4.93M | 3.20M | 952 / 736 | **Miss:** allocates more |
| Order, large | 230.2K | 232.5K | 441.1K | 180.4K | 16744 / 14984 | **Miss:** slower |
| Event, small | 5.10M | 5.66M | 7.97M | 6.17M | 424 / 384 | **Miss:** slower, not above interop |
| Event, large | 292.2K | 223.0K | 542.3K | 189.3K | 12720 / 11568 | Pass |
| Config, small | 3.02M | 3.03M | 4.30M | 2.39M | 653 / 488 | **Miss:** slower, allocates more |
| Config, large | 32.7K | 21.9K | 33.8K | 17.5K | 78912 / 83944 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 15.67M | 12.04M | 11.66M | 544 / 392 | **Miss:** allocates more |
| Conformance (all field types) | 4.79M | 2.76M | 1.13M | 1616 / 1672 | Pass |
| Order, small | 3.34M | 2.99M | 2.61M | 2304 / 2000 | Pass |
| Order, large | 227.8K | 198.7K | 157.4K | 31944 / 28232 | Pass |
| Event, small | 6.93M | 7.05M | 5.27M | 1064 / 1016 | **Miss:** slower |
| Event, large | 304.5K | 259.0K | 215.3K | 24037 / 20376 | Pass |
| Config, small | 3.73M | 2.50M | 1.80M | 2056 / 2899 | Pass |
| Config, large | 27.9K | 20.4K | 15.9K | 200120 / 291504 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 37.60M | 9.56M | 136 / 216 | 15.67M | 11.66M | 544 / 440 |
| Conformance (all field types) | 10.08M | 1.57M | 128 / 4512 | 4.79M | 1.13M | 1616 / 6000 |
| Order, small | 3.81M | 3.20M | 952 / 1704 | 3.34M | 2.61M | 2304 / 2747 |
| Order, large | 230.2K | 180.4K | 16744 / 25168 | 227.8K | 157.4K | 31944 / 42760 |
| Event, small | 5.10M | 6.17M | 424 / 920 | 6.93M | 5.27M | 1064 / 1392 |
| Event, large | 292.2K | 189.3K | 12720 / 17941 | 304.5K | 215.3K | 24037 / 30619 |
| Config, small | 3.02M | 2.39M | 653 / 2605 | 3.73M | 1.80M | 2056 / 4480 |
| Config, large | 32.7K | 17.5K | 78912 / 222312 | 27.9K | 15.9K | 200120 / 424480 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.05M | 15.55M | 16.17M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.54M | 395.8K | 739.7K | 352 / 11872 / 2928 | Pass |
| Order, small | 4.55M | 1.89M | 2.26M | 464 / 1784 / 784 | Pass |
| Order, large | 298.3K | 140.3K | 171.4K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.24M | 4.05M | 4.84M | 344 / 949 / 411 | Pass |
| Event, large | 352.8K | 219.3K | 271.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.56M | 2.40M | 3.83M | 408 / 1920 / 352 | Pass |
| Config, large | 24.6K | 20.7K | 28.2K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.22M | 6.29M | 10.08M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.29M | 320.4K | 728.1K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.37M | 1.28M | 2.44M | 2360 / 5307 / 2392 | Pass |
| Order, large | 167.2K | 112.1K | 187.9K | 32232 / 63512 / 31944 | Pass |
| Event, small | 4.26M | 2.51M | 6.21M | 1176 / 2424 / 1072 | Pass |
| Event, large | 182.4K | 159.1K | 291.5K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.51M | 1.03M | 3.32M | 2432 / 6816 / 1984 | Pass |
| Config, large | 19.8K | 8.0K | 28.2K | 319312 / 818398 / 224744 | Pass |

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2511164 +- 10318 ops/s
AvroConfigBenchmark.wrapperDecode large 19809 +- 28 ops/s
AvroConfigBenchmark.wrapperEncode small 3562602 +- 182071 ops/s
AvroConfigBenchmark.wrapperEncode large 24633 +- 110 ops/s
AvroConformanceBenchmark.wrapperDecode  1286180 +- 1454 ops/s
AvroConformanceBenchmark.wrapperEncode  6543261 +- 167048 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  707342 +- 2727 ops/s
AvroEventBenchmark.wrapperDecode small 4263461 +- 9343 ops/s
AvroEventBenchmark.wrapperDecode large 182430 +- 425 ops/s
AvroEventBenchmark.wrapperEncode small 10239743 +- 98040 ops/s
AvroEventBenchmark.wrapperEncode large 352842 +- 1588 ops/s
AvroOrderBenchmark.wrapperDecode small 2367861 +- 27060 ops/s
AvroOrderBenchmark.wrapperDecode large 167229 +- 929 ops/s
AvroOrderBenchmark.wrapperEncode small 4550320 +- 10545 ops/s
AvroOrderBenchmark.wrapperEncode large 298267 +- 1034 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8222642 +- 42843 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25045537 +- 69448 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13018178 +- 240363 ops/s
ConfigBenchmark.decode small 3730508 +- 78312 ops/s
ConfigBenchmark.decode large 27912 +- 654 ops/s
ConfigBenchmark.encode small 3015755 +- 157260 ops/s
ConfigBenchmark.encode large 32701 +- 132 ops/s
ConfigBenchmark.fromProto small 7584275 +- 24875 ops/s
ConfigBenchmark.fromProto large 75610 +- 188 ops/s
ConfigBenchmark.interopDecode small 1804420 +- 9887 ops/s
ConfigBenchmark.interopDecode large 15910 +- 11 ops/s
ConfigBenchmark.interopEncode small 2394787 +- 10914 ops/s
ConfigBenchmark.interopEncode large 17464 +- 271 ops/s
ConfigBenchmark.protoDecode small 2499219 +- 8408 ops/s
ConfigBenchmark.protoDecode large 20433 +- 190 ops/s
ConfigBenchmark.protoEncode small 4296132 +- 17778 ops/s
ConfigBenchmark.protoEncode large 33804 +- 37 ops/s
ConfigBenchmark.protoEncodeUncached small 3025049 +- 5913 ops/s
ConfigBenchmark.protoEncodeUncached large 21871 +- 65 ops/s
ConfigBenchmark.toProto small 6036009 +- 4572 ops/s
ConfigBenchmark.toProto large 62141 +- 134 ops/s
ConformanceBenchmark.decode  4791712 +- 21018 ops/s
ConformanceBenchmark.encode  10083428 +- 82537 ops/s
ConformanceBenchmark.fromProto  1965532 +- 2205 ops/s
ConformanceBenchmark.interopDecode  1125063 +- 7702 ops/s
ConformanceBenchmark.interopEncode  1571730 +- 30532 ops/s
ConformanceBenchmark.protoDecode  2763278 +- 13308 ops/s
ConformanceBenchmark.protoEncode  17557926 +- 44483 ops/s
ConformanceBenchmark.protoEncodeUncached  10136936 +- 51268 ops/s
ConformanceBenchmark.toProto  1873938 +- 26551 ops/s
EventBenchmark.decode small 6928307 +- 65066 ops/s
EventBenchmark.decode large 304451 +- 633 ops/s
EventBenchmark.encode small 5101929 +- 12709 ops/s
EventBenchmark.encode large 292242 +- 22749 ops/s
EventBenchmark.fromProto small 22287173 +- 55247 ops/s
EventBenchmark.fromProto large 1192424 +- 3673 ops/s
EventBenchmark.interopDecode small 5265021 +- 38616 ops/s
EventBenchmark.interopDecode large 215333 +- 440 ops/s
EventBenchmark.interopEncode small 6169552 +- 221301 ops/s
EventBenchmark.interopEncode large 189289 +- 710 ops/s
EventBenchmark.protoDecode small 7048721 +- 30490 ops/s
EventBenchmark.protoDecode large 258991 +- 1052 ops/s
EventBenchmark.protoEncode small 7974571 +- 105005 ops/s
EventBenchmark.protoEncode large 542349 +- 3510 ops/s
EventBenchmark.protoEncodeUncached small 5655429 +- 76974 ops/s
EventBenchmark.protoEncodeUncached large 223019 +- 446 ops/s
EventBenchmark.toProto small 21771101 +- 27641 ops/s
EventBenchmark.toProto large 1310038 +- 5148 ops/s
OrderBenchmark.decode small 3340380 +- 12419 ops/s
OrderBenchmark.decode large 227768 +- 231 ops/s
OrderBenchmark.encode small 3812451 +- 24404 ops/s
OrderBenchmark.encode large 230225 +- 1605 ops/s
OrderBenchmark.fromProto small 15127780 +- 9744 ops/s
OrderBenchmark.fromProto large 823190 +- 6332 ops/s
OrderBenchmark.interopDecode small 2612949 +- 26247 ops/s
OrderBenchmark.interopDecode large 157351 +- 270 ops/s
OrderBenchmark.interopEncode small 3204091 +- 9349 ops/s
OrderBenchmark.interopEncode large 180445 +- 396 ops/s
OrderBenchmark.protoDecode small 2986878 +- 40299 ops/s
OrderBenchmark.protoDecode large 198653 +- 1725 ops/s
OrderBenchmark.protoEncode small 4934623 +- 41517 ops/s
OrderBenchmark.protoEncode large 441093 +- 1729 ops/s
OrderBenchmark.protoEncodeUncached small 2978902 +- 16700 ops/s
OrderBenchmark.protoEncodeUncached large 232527 +- 547 ops/s
OrderBenchmark.toProto small 12720156 +- 21463 ops/s
OrderBenchmark.toProto large 872668 +- 929 ops/s
SmallMessageBenchmark.decode  15667005 +- 33848 ops/s
SmallMessageBenchmark.encode  37604860 +- 1266084 ops/s
SmallMessageBenchmark.fromProto  129272819 +- 79545 ops/s
SmallMessageBenchmark.interopDecode  11664557 +- 78771 ops/s
SmallMessageBenchmark.interopEncode  9557129 +- 27100 ops/s
SmallMessageBenchmark.protoDecode  12039673 +- 66020 ops/s
SmallMessageBenchmark.protoEncode  49498634 +- 575323 ops/s
SmallMessageBenchmark.protoEncodeUncached  14107704 +- 88259 ops/s
SmallMessageBenchmark.toProto  42813440 +- 59129 ops/s
ViolationBenchmark.decode  4278808 +- 10632 ops/s
ViolationBenchmark.decode  691482 +- 1180 ops/s
ViolationBenchmark.decode  124147 +- 209 ops/s
ViolationBenchmark.decode  1504 +- 9 ops/s
AvroConfigBenchmark.converterDecode small 1028097 +- 9952 ops/s
AvroConfigBenchmark.converterDecode large 7991 +- 88 ops/s
AvroConfigBenchmark.converterEncode small 2402463 +- 10856 ops/s
AvroConfigBenchmark.converterEncode large 20656 +- 21 ops/s
AvroConfigBenchmark.nativeDecode small 3320476 +- 35056 ops/s
AvroConfigBenchmark.nativeDecode large 28198 +- 1007 ops/s
AvroConfigBenchmark.nativeEncode small 3828212 +- 11652 ops/s
AvroConfigBenchmark.nativeEncode large 28203 +- 37 ops/s
AvroConformanceBenchmark.converterDecode  320430 +- 1114 ops/s
AvroConformanceBenchmark.converterEncode  395832 +- 1214 ops/s
AvroConformanceBenchmark.nativeDecode  728112 +- 4364 ops/s
AvroConformanceBenchmark.nativeEncode  739731 +- 4395 ops/s
AvroEventBenchmark.converterDecode small 2505451 +- 48432 ops/s
AvroEventBenchmark.converterDecode large 159092 +- 765 ops/s
AvroEventBenchmark.converterEncode small 4045615 +- 69936 ops/s
AvroEventBenchmark.converterEncode large 219307 +- 361 ops/s
AvroEventBenchmark.nativeDecode small 6213482 +- 24726 ops/s
AvroEventBenchmark.nativeDecode large 291486 +- 1890 ops/s
AvroEventBenchmark.nativeEncode small 4838490 +- 68193 ops/s
AvroEventBenchmark.nativeEncode large 271067 +- 1104 ops/s
AvroOrderBenchmark.converterDecode small 1284451 +- 8360 ops/s
AvroOrderBenchmark.converterDecode large 112070 +- 309 ops/s
AvroOrderBenchmark.converterEncode small 1891647 +- 7818 ops/s
AvroOrderBenchmark.converterEncode large 140304 +- 754 ops/s
AvroOrderBenchmark.nativeDecode small 2437464 +- 8194 ops/s
AvroOrderBenchmark.nativeDecode large 187860 +- 4498 ops/s
AvroOrderBenchmark.nativeEncode small 2262815 +- 9635 ops/s
AvroOrderBenchmark.nativeEncode large 171432 +- 309 ops/s
AvroSmallMessageBenchmark.converterDecode  6291355 +- 135034 ops/s
AvroSmallMessageBenchmark.converterEncode  15549554 +- 56069 ops/s
AvroSmallMessageBenchmark.nativeDecode  10083511 +- 43432 ops/s
AvroSmallMessageBenchmark.nativeEncode  16170001 +- 182990 ops/s
```
