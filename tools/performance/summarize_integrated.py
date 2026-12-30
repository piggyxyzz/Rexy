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


def read_samples(path):
    if path.suffix == ".gz":
        with gzip.open(path, "rt") as samples:
            return samples.read()
    return path.read_text()


def summarize(paths, pool_warm=False):
    text = "\n".join(map(read_samples, paths))
    frames = defaultdict(list)
    for count, stage, batch in re.findall(r"integrated_frames count=(\d+) stage=(\w+) ns=([\d,;-]+)", text):
        if pool_warm and not stage.startswith("warm_"):
            continue
        rows = [tuple(map(int, frame.split(","))) for frame in batch.split(";")]
        frames[count, stage].extend(rows)
        if pool_warm:
            frames[count, "all warm"].extend(rows)

    print("\n" + ", ".join(map(str, paths)))
    timeouts = re.findall(r"integrated_(?:tab_retry|first_tap_timeout) count=\d+ control=([^\n]+)", text)
    print(f"First taps without a destination within 1500 ms: {len(timeouts)} ({', '.join(timeouts) or 'none'})")
    print("| Tracks | Stage | Frames | p50 ms | p90 ms | p95 ms | p99 ms | Missed / with deadline | GPU p95 ms | Layout p95 ms | Draw p95 ms | >1/60 s | >50 ms |")
    print("| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
    for (count, stage), samples in frames.items():
        total = [sample[0] for sample in samples]
        deadlines = [sample for sample in samples if sample[1] > 0]
        missed = sum(sample[0] >= sample[1] for sample in deadlines)
        gpu = [sample[2] for sample in samples if sample[2] > 0]
        quantiles = " | ".join(f"{percentile(total, q):.2f}" for q in (.50, .90, .95, .99))
        gpu_p95 = f"{percentile(gpu, .95):.2f}" if gpu else "—"
        layout = percentile([sample[3] for sample in samples], .95)
        draw = percentile([sample[4] for sample in samples], .95)
        over_budget = sum(duration * 60 > 1_000_000_000 for duration in total)
        severe = sum(duration > 50_000_000 for duration in total)
        print(f"| {count} | {stage} | {len(samples)} | {quantiles} | {missed}/{len(deadlines)} | {gpu_p95} | {layout:.2f} | {draw:.2f} | {over_budget} | {severe} |")
    for line in text.splitlines():
        match = re.search(r"(integrated_(?:latency|stage|memory|playback) .+)", line)
        if match:
            print(match.group(1))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("samples", nargs="+", type=Path)
    parser.add_argument("--pool-warm", action="store_true",
                        help="Pool warm frames across comparable runs by stage and track count")
    args = parser.parse_args()
    if args.pool_warm:
        summarize(args.samples, pool_warm=True)
    else:
        for path in args.samples:
            summarize([path])


if __name__ == "__main__":
    main()
