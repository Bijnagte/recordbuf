# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-21 at commit `1bc502f0`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

## recordbuf against protobuf-java

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.09x | 0.95x |
| Conformance (all field types) | - | 4.47x | 1.82x |
| Order, small | 228 | 0.89x | 1.15x |
| Order, large | 5152 | 0.90x | 0.73x |
| Event, small | 101 | 1.07x | 1.06x |
| Event, large | 3754 | 0.89x | 0.82x |
| Config, small | 132 | 0.42x | 0.91x |
| Config, large | 19702 | 0.10x | 0.90x |

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 14.31M | 13.15M | 40.56M | 8.52M | 136 / 136 | Pass |
| Conformance (all field types) | 9.65M | 2.16M | 4.23M | 905.5K | 104 / 3840 | Pass |
| Order, small | 2.34M | 2.64M | 3.42M | 2.87M | 848 / 736 | **Miss:** slower, not above interop |
| Order, large | 171.1K | 189.1K | 340.5K | 156.3K | 15696 / 14984 | **Miss:** slower |
| Event, small | 5.55M | 5.21M | 7.52M | 5.45M | 424 / 408 | Pass |
| Event, large | 182.1K | 205.2K | 438.7K | 176.4K | 11576 / 11568 | **Miss:** slower |
| Config, small | 1.47M | 3.51M | 3.59M | 2.29M | 800 / 944 | **Miss:** slower, not above interop |
| Config, large | 2.1K | 20.9K | 33.6K | 16.5K | 136811 / 85432 | **Miss:** slower, not above interop, allocates more |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.37M | 14.10M | 12.97M | 560 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.94M | 2.72M | 1.12M | 1624 / 1656 | Pass |
| Order, small | 2.87M | 2.50M | 2.01M | 3160 / 2280 | **Miss:** allocates more |
| Order, large | 127.1K | 173.4K | 137.8K | 56336 / 27760 | **Miss:** slower, not above interop, allocates more |
| Event, small | 5.54M | 5.24M | 3.79M | 1336 / 1128 | Pass |
| Event, large | 199.0K | 243.6K | 192.3K | 43664 / 21648 | **Miss:** slower, allocates more |
| Config, small | 2.16M | 2.39M | 1.84M | 3784 / 2888 | **Miss:** slower, allocates more |
| Config, large | 17.1K | 19.0K | 14.9K | 525224 / 294216 | **Miss:** slower, allocates more |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.25M | 15.52M | 16.18M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.73M | 395.1K | 754.3K | 352 / 12336 / 2928 | Pass |
| Order, small | 4.58M | 1.88M | 2.29M | 432 / 1784 / 784 | Pass |
| Order, large | 293.6K | 141.2K | 171.2K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.32M | 3.86M | 5.02M | 344 / 928 / 392 | Pass |
| Event, large | 295.9K | 200.4K | 272.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.59M | 2.42M | 3.86M | 408 / 1920 / 352 | Pass |
| Config, large | 23.9K | 20.6K | 28.3K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.25M | 6.08M | 9.87M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.29M | 325.2K | 736.7K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.41M | 1.29M | 2.41M | 2336 / 5264 / 2392 | Pass |
| Order, large | 166.6K | 111.9K | 190.4K | 32176 / 63384 / 31944 | Pass |
| Event, small | 4.31M | 2.65M | 6.23M | 1176 / 2424 / 1072 | Pass |
| Event, large | 178.8K | 160.7K | 303.9K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.53M | 1.06M | 3.23M | 2432 / 6688 / 1984 | Pass |
| Config, large | 20.9K | 8.3K | 27.2K | 302928 / 832905 / 224744 | Pass |

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2530878 +- 19784 ops/s
AvroConfigBenchmark.wrapperDecode large 20870 +- 156 ops/s
AvroConfigBenchmark.wrapperEncode small 3585406 +- 26920 ops/s
AvroConfigBenchmark.wrapperEncode large 23921 +- 132 ops/s
AvroConformanceBenchmark.wrapperDecode  1288520 +- 2863 ops/s
AvroConformanceBenchmark.wrapperEncode  6725877 +- 42242 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  700141 +- 3116 ops/s
AvroEventBenchmark.wrapperDecode small 4306727 +- 21425 ops/s
AvroEventBenchmark.wrapperDecode large 178754 +- 1211 ops/s
AvroEventBenchmark.wrapperEncode small 10318513 +- 66198 ops/s
AvroEventBenchmark.wrapperEncode large 295864 +- 4619 ops/s
AvroOrderBenchmark.wrapperDecode small 2409707 +- 22513 ops/s
AvroOrderBenchmark.wrapperDecode large 166614 +- 1052 ops/s
AvroOrderBenchmark.wrapperEncode small 4577432 +- 19136 ops/s
AvroOrderBenchmark.wrapperEncode large 293551 +- 526 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8245895 +- 19049 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25251166 +- 166808 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13939894 +- 120850 ops/s
ConfigBenchmark.decode small 2162737 +- 7537 ops/s
ConfigBenchmark.decode large 17067 +- 24 ops/s
ConfigBenchmark.encode small 1471203 +- 3553 ops/s
ConfigBenchmark.encode large 2122 +- 8 ops/s
ConfigBenchmark.fromProto small 8703090 +- 12112 ops/s
ConfigBenchmark.fromProto large 77219 +- 76 ops/s
ConfigBenchmark.interopDecode small 1839649 +- 2029 ops/s
ConfigBenchmark.interopDecode large 14864 +- 49 ops/s
ConfigBenchmark.interopEncode small 2291194 +- 3470 ops/s
ConfigBenchmark.interopEncode large 16461 +- 39 ops/s
ConfigBenchmark.protoDecode small 2388164 +- 1195 ops/s
ConfigBenchmark.protoDecode large 18999 +- 17 ops/s
ConfigBenchmark.protoEncode small 3593658 +- 4400 ops/s
ConfigBenchmark.protoEncode large 33600 +- 56 ops/s
ConfigBenchmark.protoEncodeUncached small 3508483 +- 12756 ops/s
ConfigBenchmark.protoEncodeUncached large 20904 +- 101 ops/s
ConfigBenchmark.toProto small 6073809 +- 10922 ops/s
ConfigBenchmark.toProto large 61635 +- 64 ops/s
ConformanceBenchmark.decode  4941696 +- 27692 ops/s
ConformanceBenchmark.encode  9654114 +- 56212 ops/s
ConformanceBenchmark.fromProto  1877845 +- 5064 ops/s
ConformanceBenchmark.interopDecode  1115215 +- 4773 ops/s
ConformanceBenchmark.interopEncode  905474 +- 1359 ops/s
ConformanceBenchmark.protoDecode  2717179 +- 77385 ops/s
ConformanceBenchmark.protoEncode  4233753 +- 12648 ops/s
ConformanceBenchmark.protoEncodeUncached  2160104 +- 11022 ops/s
ConformanceBenchmark.toProto  1680150 +- 4115 ops/s
EventBenchmark.decode small 5544450 +- 14243 ops/s
EventBenchmark.decode large 199027 +- 440 ops/s
EventBenchmark.encode small 5552734 +- 6468 ops/s
EventBenchmark.encode large 182114 +- 572 ops/s
EventBenchmark.fromProto small 22773043 +- 17157 ops/s
EventBenchmark.fromProto large 838512 +- 1158 ops/s
EventBenchmark.interopDecode small 3794593 +- 16041 ops/s
EventBenchmark.interopDecode large 192262 +- 133 ops/s
EventBenchmark.interopEncode small 5445545 +- 396729 ops/s
EventBenchmark.interopEncode large 176388 +- 299 ops/s
EventBenchmark.protoDecode small 5237892 +- 10144 ops/s
EventBenchmark.protoDecode large 243577 +- 413 ops/s
EventBenchmark.protoEncode small 7521871 +- 229344 ops/s
EventBenchmark.protoEncode large 438746 +- 1056 ops/s
EventBenchmark.protoEncodeUncached small 5211259 +- 17019 ops/s
EventBenchmark.protoEncodeUncached large 205242 +- 651 ops/s
EventBenchmark.toProto small 22029041 +- 21694 ops/s
EventBenchmark.toProto large 1393043 +- 1479 ops/s
OrderBenchmark.decode small 2865099 +- 12056 ops/s
OrderBenchmark.decode large 127149 +- 136 ops/s
OrderBenchmark.encode small 2339854 +- 17271 ops/s
OrderBenchmark.encode large 171123 +- 240 ops/s
OrderBenchmark.fromProto small 14278157 +- 17932 ops/s
OrderBenchmark.fromProto large 526818 +- 802 ops/s
OrderBenchmark.interopDecode small 2006091 +- 1367 ops/s
OrderBenchmark.interopDecode large 137814 +- 153 ops/s
OrderBenchmark.interopEncode small 2869085 +- 4627 ops/s
OrderBenchmark.interopEncode large 156279 +- 766 ops/s
OrderBenchmark.protoDecode small 2497478 +- 8063 ops/s
OrderBenchmark.protoDecode large 173434 +- 393 ops/s
OrderBenchmark.protoEncode small 3420582 +- 7189 ops/s
OrderBenchmark.protoEncode large 340518 +- 955 ops/s
OrderBenchmark.protoEncodeUncached small 2643675 +- 3830 ops/s
OrderBenchmark.protoEncodeUncached large 189104 +- 474 ops/s
OrderBenchmark.toProto small 12561182 +- 14787 ops/s
OrderBenchmark.toProto large 1015931 +- 1141 ops/s
SmallMessageBenchmark.decode  13373282 +- 159604 ops/s
SmallMessageBenchmark.encode  14307526 +- 30726 ops/s
SmallMessageBenchmark.fromProto  124087835 +- 304842 ops/s
SmallMessageBenchmark.interopDecode  12967214 +- 34019 ops/s
SmallMessageBenchmark.interopEncode  8519439 +- 30062 ops/s
SmallMessageBenchmark.protoDecode  14103347 +- 163198 ops/s
SmallMessageBenchmark.protoEncode  40555103 +- 379615 ops/s
SmallMessageBenchmark.protoEncodeUncached  13147185 +- 22340 ops/s
SmallMessageBenchmark.toProto  43521549 +- 127918 ops/s
ViolationBenchmark.decode  1433234 +- 3327 ops/s
ViolationBenchmark.decode  700566 +- 1752 ops/s
ViolationBenchmark.decode  127376 +- 528 ops/s
ViolationBenchmark.decode  1523 +- 3 ops/s
AvroConfigBenchmark.converterDecode small 1058883 +- 6666 ops/s
AvroConfigBenchmark.converterDecode large 8344 +- 23 ops/s
AvroConfigBenchmark.converterEncode small 2421603 +- 22250 ops/s
AvroConfigBenchmark.converterEncode large 20633 +- 36 ops/s
AvroConfigBenchmark.nativeDecode small 3228637 +- 3497 ops/s
AvroConfigBenchmark.nativeDecode large 27183 +- 41 ops/s
AvroConfigBenchmark.nativeEncode small 3863882 +- 8837 ops/s
AvroConfigBenchmark.nativeEncode large 28349 +- 152 ops/s
AvroConformanceBenchmark.converterDecode  325246 +- 391 ops/s
AvroConformanceBenchmark.converterEncode  395147 +- 785 ops/s
AvroConformanceBenchmark.nativeDecode  736663 +- 3280 ops/s
AvroConformanceBenchmark.nativeEncode  754297 +- 4265 ops/s
AvroEventBenchmark.converterDecode small 2648938 +- 19439 ops/s
AvroEventBenchmark.converterDecode large 160702 +- 313 ops/s
AvroEventBenchmark.converterEncode small 3863008 +- 7779 ops/s
AvroEventBenchmark.converterEncode large 200369 +- 316 ops/s
AvroEventBenchmark.nativeDecode small 6234227 +- 12828 ops/s
AvroEventBenchmark.nativeDecode large 303939 +- 543 ops/s
AvroEventBenchmark.nativeEncode small 5019920 +- 26280 ops/s
AvroEventBenchmark.nativeEncode large 272088 +- 635 ops/s
AvroOrderBenchmark.converterDecode small 1285593 +- 4385 ops/s
AvroOrderBenchmark.converterDecode large 111860 +- 379 ops/s
AvroOrderBenchmark.converterEncode small 1877568 +- 4423 ops/s
AvroOrderBenchmark.converterEncode large 141162 +- 286 ops/s
AvroOrderBenchmark.nativeDecode small 2414144 +- 9130 ops/s
AvroOrderBenchmark.nativeDecode large 190362 +- 518 ops/s
AvroOrderBenchmark.nativeEncode small 2293756 +- 9132 ops/s
AvroOrderBenchmark.nativeEncode large 171188 +- 559 ops/s
AvroSmallMessageBenchmark.converterDecode  6081067 +- 34232 ops/s
AvroSmallMessageBenchmark.converterEncode  15518173 +- 33835 ops/s
AvroSmallMessageBenchmark.nativeDecode  9871848 +- 59650 ops/s
AvroSmallMessageBenchmark.nativeEncode  16175641 +- 375647 ops/s
```
