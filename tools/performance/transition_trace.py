#!/usr/bin/env python3
"""Attribute Merlin's Perfetto scheduling slices to the transition benchmark's FrameMetrics windows."""
import argparse
import gzip
import re
import subprocess
from pathlib import Path


def windows(text):
    # Repeated warm passes have the same name. Preserve gaps between measurements.
    for block in text.split("integrated_stage ")[1:]:
        label = re.search(r"stage=(\w+)", block)[1]
        frames = [tuple(map(int, row.split(",")))
                  for batch in re.findall(r"integrated_frames .*? ns=([\d,;-]+)", block)
                  for row in batch.split(";")]
        if frames:
            yield label, min(f[-1] for f in frames), max(f[-1] + f[0] for f in frames)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("samples", type=Path)
    parser.add_argument("trace", type=Path)
    parser.add_argument("--processor", default="trace_processor")
    args = parser.parse_args()
    with (gzip.open if args.samples.suffix == ".gz" else open)(args.samples, "rt") as stream:
        text = stream.read()
    pids = set(re.findall(r" +(\d+) +\d+ I RexyBaseline: integrated_stage ", text))
    rows = list(windows(text))
    if len(pids) != 1 or not rows:
        parser.error("Expected one threadtime logcat run with FrameMetrics and one instrumented PID.")
    values = ", ".join(f"('{name}',{start},{end})" for name, start, end in rows)
    sql = f"""
    CREATE PERFETTO TABLE stages AS
    WITH samples(stage, start, finish) AS (VALUES {values}),
      clock AS (SELECT ts - clock_value AS delta FROM clock_snapshot WHERE clock_id=3 LIMIT 1)
    SELECT stage, start+delta AS b, finish+delta AS e FROM samples, clock;

    CREATE PERFETTO TABLE app_threads AS
    SELECT utid, CASE WHEN t.tid=p.pid THEN 'main' ELSE t.name END AS label
    FROM thread t JOIN process p USING(upid) WHERE p.pid={pids.pop()};

    WITH running AS (
      SELECT stage, label, min(e, ts+dur)-max(b, ts) AS cost
      FROM stages JOIN sched ON ts<e AND ts+dur>b JOIN app_threads USING(utid)
      WHERE dur>0
    ), shaders AS (
      SELECT stage, count(*) AS compiles, sum(dur) AS elapsed
      FROM stages JOIN slice s ON s.ts BETWEEN b AND e
      JOIN thread_track t ON t.id=s.track_id JOIN app_threads USING(utid)
      WHERE s.name='shader_compile' AND label='RenderThread' GROUP BY stage
    )
    SELECT stage, round(sum(CASE WHEN label='main' THEN cost ELSE 0 END)/1e6,1) AS main_cpu_ms,
      round(sum(CASE WHEN label='RenderThread' THEN cost ELSE 0 END)/1e6,1) AS render_cpu_ms,
      coalesce(compiles,0) AS shader_compiles, round(coalesce(elapsed,0)/1e6,1) AS shader_wall_ms
    FROM running LEFT JOIN shaders USING(stage) GROUP BY stage ORDER BY stage;
    """
    subprocess.run([args.processor, "query", "--format", "csv", args.trace, sql], check=True)


if __name__ == "__main__":
    main()
