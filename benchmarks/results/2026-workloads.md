# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-22 at commit `39eb5ec3`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

## recordbuf against protobuf-java

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.09x | 0.94x |
| Conformance (all field types) | - | 4.41x | 1.70x |
| Order, small | 228 | 0.87x | 1.13x |
| Order, large | 5152 | 0.91x | 0.75x |
| Event, small | 101 | 1.04x | 1.23x |
| Event, large | 3754 | 0.92x | 0.82x |
| Config, small | 132 | 0.62x | 0.96x |
| Config, large | 19702 | 0.40x | 0.84x |

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 14.44M | 13.28M | 39.33M | 7.48M | 136 / 136 | Pass |
| Conformance (all field types) | 9.47M | 2.15M | 4.21M | 909.5K | 104 / 3840 | Pass |
| Order, small | 2.32M | 2.68M | 3.35M | 2.88M | 848 / 736 | **Miss:** slower, not above interop |
| Order, large | 171.0K | 188.4K | 309.6K | 157.9K | 15696 / 14984 | **Miss:** slower |
| Event, small | 5.51M | 5.28M | 7.56M | 5.52M | 424 / 408 | **Miss:** not above interop |
| Event, large | 183.8K | 199.4K | 440.3K | 176.5K | 12536 / 11568 | **Miss:** slower |
| Config, small | 2.15M | 3.46M | 3.62M | 2.23M | 800 / 944 | **Miss:** slower, not above interop |
| Config, large | 8.4K | 20.8K | 33.5K | 16.9K | 75977 / 85432 | **Miss:** slower, not above interop |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.19M | 13.97M | 12.94M | 560 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.71M | 2.78M | 1.12M | 1624 / 1656 | Pass |
| Order, small | 2.83M | 2.50M | 2.00M | 3160 / 2280 | **Miss:** allocates more |
| Order, large | 129.7K | 172.5K | 136.9K | 56336 / 27760 | **Miss:** slower, not above interop, allocates more |
| Event, small | 6.57M | 5.36M | 3.87M | 1336 / 1080 | **Miss:** allocates more |
| Event, large | 199.0K | 243.3K | 191.7K | 43664 / 21648 | **Miss:** slower, allocates more |
| Config, small | 2.29M | 2.37M | 1.75M | 3576 / 2888 | **Miss:** slower, allocates more |
| Config, large | 18.8K | 22.3K | 14.8K | 525960 / 275880 | **Miss:** slower, allocates more |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.18M | 15.73M | 16.08M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.79M | 392.8K | 753.7K | 352 / 12336 / 2928 | Pass |
| Order, small | 3.39M | 1.86M | 2.27M | 432 / 1720 / 784 | Pass |
| Order, large | 269.7K | 140.5K | 172.9K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.05M | 3.79M | 4.69M | 344 / 960 / 392 | Pass |
| Event, large | 318.3K | 217.7K | 269.8K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.59M | 2.42M | 3.81M | 408 / 1920 / 352 | Pass |
| Config, large | 23.6K | 20.6K | 28.2K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.26M | 6.29M | 10.05M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.27M | 325.1K | 721.9K | 4600 / 17544 / 3984 | Pass |
| Order, small | 1.95M | 1.27M | 2.42M | 2336 / 5408 / 2392 | Pass |
| Order, large | 156.6K | 112.1K | 192.1K | 32176 / 63512 / 31944 | Pass |
| Event, small | 4.32M | 2.62M | 6.23M | 1176 / 2424 / 1072 | Pass |
| Event, large | 178.7K | 161.0K | 311.9K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.58M | 1.27M | 3.24M | 2432 / 5856 / 1984 | Pass |
| Config, large | 21.0K | 8.1K | 27.1K | 302928 / 832905 / 224744 | Pass |

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2575215 +- 2631 ops/s
AvroConfigBenchmark.wrapperDecode large 20966 +- 25 ops/s
AvroConfigBenchmark.wrapperEncode small 3586171 +- 6931 ops/s
AvroConfigBenchmark.wrapperEncode large 23610 +- 147 ops/s
AvroConformanceBenchmark.wrapperDecode  1267877 +- 5217 ops/s
AvroConformanceBenchmark.wrapperEncode  6791367 +- 64862 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  697878 +- 6351 ops/s
AvroEventBenchmark.wrapperDecode small 4315621 +- 22139 ops/s
AvroEventBenchmark.wrapperDecode large 178652 +- 1366 ops/s
AvroEventBenchmark.wrapperEncode small 10047263 +- 642894 ops/s
AvroEventBenchmark.wrapperEncode large 318253 +- 3381 ops/s
AvroOrderBenchmark.wrapperDecode small 1952562 +- 569628 ops/s
AvroOrderBenchmark.wrapperDecode large 156599 +- 8720 ops/s
AvroOrderBenchmark.wrapperEncode small 3388255 +- 711797 ops/s
AvroOrderBenchmark.wrapperEncode large 269663 +- 36369 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8264708 +- 84134 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25176376 +- 231065 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13109413 +- 160387 ops/s
ConfigBenchmark.decode small 2286036 +- 5650 ops/s
ConfigBenchmark.decode large 18823 +- 115 ops/s
ConfigBenchmark.encode small 2148494 +- 13833 ops/s
ConfigBenchmark.encode large 8437 +- 55 ops/s
ConfigBenchmark.fromProto small 8652887 +- 42443 ops/s
ConfigBenchmark.fromProto large 76977 +- 1020 ops/s
ConfigBenchmark.interopDecode small 1748054 +- 10593 ops/s
ConfigBenchmark.interopDecode large 14850 +- 103 ops/s
ConfigBenchmark.interopEncode small 2230799 +- 18908 ops/s
ConfigBenchmark.interopEncode large 16889 +- 133 ops/s
ConfigBenchmark.protoDecode small 2370086 +- 11341 ops/s
ConfigBenchmark.protoDecode large 22333 +- 139 ops/s
ConfigBenchmark.protoEncode small 3618497 +- 18208 ops/s
ConfigBenchmark.protoEncode large 33453 +- 173 ops/s
ConfigBenchmark.protoEncodeUncached small 3462944 +- 19202 ops/s
ConfigBenchmark.protoEncodeUncached large 20848 +- 123 ops/s
ConfigBenchmark.toProto small 6057228 +- 28960 ops/s
ConfigBenchmark.toProto large 62551 +- 401 ops/s
ConformanceBenchmark.decode  4713046 +- 32986 ops/s
ConformanceBenchmark.encode  9474337 +- 61895 ops/s
ConformanceBenchmark.fromProto  1862718 +- 9472 ops/s
ConformanceBenchmark.interopDecode  1117331 +- 7294 ops/s
ConformanceBenchmark.interopEncode  909544 +- 4026 ops/s
ConformanceBenchmark.protoDecode  2776581 +- 72770 ops/s
ConformanceBenchmark.protoEncode  4213664 +- 17464 ops/s
ConformanceBenchmark.protoEncodeUncached  2147020 +- 15034 ops/s
ConformanceBenchmark.toProto  1658592 +- 11771 ops/s
EventBenchmark.decode small 6572584 +- 26881 ops/s
EventBenchmark.decode large 198980 +- 791 ops/s
EventBenchmark.encode small 5513594 +- 24031 ops/s
EventBenchmark.encode large 183827 +- 1436 ops/s
EventBenchmark.fromProto small 22325304 +- 139570 ops/s
EventBenchmark.fromProto large 889992 +- 4325 ops/s
EventBenchmark.interopDecode small 3874586 +- 15100 ops/s
EventBenchmark.interopDecode large 191654 +- 1328 ops/s
EventBenchmark.interopEncode small 5517328 +- 509280 ops/s
EventBenchmark.interopEncode large 176523 +- 1140 ops/s
EventBenchmark.protoDecode small 5356672 +- 27563 ops/s
EventBenchmark.protoDecode large 243349 +- 1808 ops/s
EventBenchmark.protoEncode small 7561892 +- 252550 ops/s
EventBenchmark.protoEncode large 440320 +- 4162 ops/s
EventBenchmark.protoEncodeUncached small 5283941 +- 28289 ops/s
EventBenchmark.protoEncodeUncached large 199441 +- 1176 ops/s
EventBenchmark.toProto small 21946621 +- 81598 ops/s
EventBenchmark.toProto large 1361237 +- 5640 ops/s
OrderBenchmark.decode small 2827806 +- 17621 ops/s
OrderBenchmark.decode large 129732 +- 904 ops/s
OrderBenchmark.encode small 2319834 +- 43988 ops/s
OrderBenchmark.encode large 171017 +- 1076 ops/s
OrderBenchmark.fromProto small 14247666 +- 52110 ops/s
OrderBenchmark.fromProto large 560685 +- 2332 ops/s
OrderBenchmark.interopDecode small 1998011 +- 11373 ops/s
OrderBenchmark.interopDecode large 136855 +- 847 ops/s
OrderBenchmark.interopEncode small 2877926 +- 14124 ops/s
OrderBenchmark.interopEncode large 157873 +- 974 ops/s
OrderBenchmark.protoDecode small 2502540 +- 11023 ops/s
OrderBenchmark.protoDecode large 172544 +- 1122 ops/s
OrderBenchmark.protoEncode small 3353046 +- 16283 ops/s
OrderBenchmark.protoEncode large 309645 +- 1807 ops/s
OrderBenchmark.protoEncodeUncached small 2676316 +- 21225 ops/s
OrderBenchmark.protoEncodeUncached large 188350 +- 1201 ops/s
OrderBenchmark.toProto small 12539420 +- 60921 ops/s
OrderBenchmark.toProto large 1011924 +- 5259 ops/s
SmallMessageBenchmark.decode  13193641 +- 155157 ops/s
SmallMessageBenchmark.encode  14444355 +- 72974 ops/s
SmallMessageBenchmark.fromProto  123805945 +- 374116 ops/s
SmallMessageBenchmark.interopDecode  12937999 +- 43112 ops/s
SmallMessageBenchmark.interopEncode  7479730 +- 40544 ops/s
SmallMessageBenchmark.protoDecode  13973800 +- 276477 ops/s
SmallMessageBenchmark.protoEncode  39333285 +- 3440269 ops/s
SmallMessageBenchmark.protoEncodeUncached  13280199 +- 82967 ops/s
SmallMessageBenchmark.toProto  43682472 +- 202754 ops/s
ViolationBenchmark.decode  1413953 +- 9527 ops/s
ViolationBenchmark.decode  698095 +- 3620 ops/s
ViolationBenchmark.decode  125913 +- 696 ops/s
ViolationBenchmark.decode  1503 +- 7 ops/s
AvroConfigBenchmark.converterDecode small 1266553 +- 3286 ops/s
AvroConfigBenchmark.converterDecode large 8091 +- 47 ops/s
AvroConfigBenchmark.converterEncode small 2420919 +- 30606 ops/s
AvroConfigBenchmark.converterEncode large 20627 +- 125 ops/s
AvroConfigBenchmark.nativeDecode small 3241115 +- 21470 ops/s
AvroConfigBenchmark.nativeDecode large 27106 +- 133 ops/s
AvroConfigBenchmark.nativeEncode small 3806422 +- 30314 ops/s
AvroConfigBenchmark.nativeEncode large 28167 +- 224 ops/s
AvroConformanceBenchmark.converterDecode  325126 +- 1505 ops/s
AvroConformanceBenchmark.converterEncode  392840 +- 1758 ops/s
AvroConformanceBenchmark.nativeDecode  721898 +- 2892 ops/s
AvroConformanceBenchmark.nativeEncode  753714 +- 3667 ops/s
AvroEventBenchmark.converterDecode small 2617235 +- 19318 ops/s
AvroEventBenchmark.converterDecode large 161002 +- 1050 ops/s
AvroEventBenchmark.converterEncode small 3794749 +- 168478 ops/s
AvroEventBenchmark.converterEncode large 217689 +- 1443 ops/s
AvroEventBenchmark.nativeDecode small 6231507 +- 34077 ops/s
AvroEventBenchmark.nativeDecode large 311895 +- 2133 ops/s
AvroEventBenchmark.nativeEncode small 4694876 +- 25521 ops/s
AvroEventBenchmark.nativeEncode large 269805 +- 1653 ops/s
AvroOrderBenchmark.converterDecode small 1266630 +- 3649 ops/s
AvroOrderBenchmark.converterDecode large 112071 +- 573 ops/s
AvroOrderBenchmark.converterEncode small 1860990 +- 11879 ops/s
AvroOrderBenchmark.converterEncode large 140530 +- 589 ops/s
AvroOrderBenchmark.nativeDecode small 2416469 +- 17067 ops/s
AvroOrderBenchmark.nativeDecode large 192066 +- 1097 ops/s
AvroOrderBenchmark.nativeEncode small 2265764 +- 11120 ops/s
AvroOrderBenchmark.nativeEncode large 172947 +- 1264 ops/s
AvroSmallMessageBenchmark.converterDecode  6294587 +- 51825 ops/s
AvroSmallMessageBenchmark.converterEncode  15731315 +- 140129 ops/s
AvroSmallMessageBenchmark.nativeDecode  10053142 +- 60256 ops/s
AvroSmallMessageBenchmark.nativeEncode  16079607 +- 326674 ops/s
```
