#!/usr/bin/env python3
"""Summarize each integrated run independently from its raw FrameMetrics records."""
import argparse
import gzip
import math
import re
from collections import defaultdict
from pathlib import Path


def percentile(values, fraction):
    return sorted(values)[math.ceil(len(values) * fraction) - 1] / 1e6


def summarize(path):
    if path.suffix == ".gz":
        with gzip.open(path, "rt") as samples:
            text = samples.read()
    else:
        text = path.read_text()
    frames = defaultdict(list)
    for count, stage, batch in re.findall(r"integrated_frames count=(\d+) stage=(\w+) ns=([\d,;-]+)", text):
        frames[count, stage].extend(tuple(map(int, frame.split(","))) for frame in batch.split(";"))

    print(f"\n{path}")
    print("| Tracks | Stage | Frames | p50 ms | p90 ms | p95 ms | p99 ms | Missed / with deadline | GPU p95 ms |")
    print("| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
    for (count, stage), samples in frames.items():
        total = [sample[0] for sample in samples]
        deadlines = [sample for sample in samples if sample[1] > 0]
        missed = sum(sample[0] >= sample[1] for sample in deadlines)
        gpu = [sample[2] for sample in samples if sample[2] > 0]
        quantiles = " | ".join(f"{percentile(total, q):.2f}" for q in (.50, .90, .95, .99))
        gpu_p95 = f"{percentile(gpu, .95):.2f}" if gpu else "—"
        print(f"| {count} | {stage} | {len(samples)} | {quantiles} | {missed}/{len(deadlines)} | {gpu_p95} |")
    for line in text.splitlines():
        match = re.search(r"(integrated_(?:latency|stage|memory|playback) .+)", line)
        if match:
            print(match.group(1))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("samples", nargs="+", type=Path)
    for path in parser.parse_args().samples:
        summarize(path)


if __name__ == "__main__":
    main()
