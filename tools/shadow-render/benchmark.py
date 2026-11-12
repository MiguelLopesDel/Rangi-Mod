#!/usr/bin/env python3
"""Compile and run the actual shadow mesh benchmark without launching the game."""
import argparse
import os
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--classpath-file", type=Path, required=True)
parser.add_argument("--extra-classpath", default="")
parser.add_argument("--java", default="java")
parser.add_argument("--javac", default="javac")
parser.add_argument("--warmup", type=int, default=30)
parser.add_argument("--samples", type=int, default=80)
parser.add_argument("--output", type=Path, default=Path("build/shadow-render/benchmark"))
parser.add_argument("--mode", choices=("legacy", "scale", "server", "visibility"), default="legacy")
parser.add_argument("--full-detail", action="store_true")
args = parser.parse_args()
root = Path(__file__).resolve().parents[2]
output = args.output.resolve()
output.mkdir(parents=True, exist_ok=True)
classpath = os.pathsep.join(filter(None, [args.classpath_file.read_text().strip(), args.extra_classpath]))
sources = list((root / "src/main/java").rglob("*.java"))
sources += list(Path(__file__).resolve().parent.glob("*.java"))
entrypoints = {"legacy": "client.Benchmark", "scale": "client.ScaleBenchmark",
               "server": "arms.ServerScaleBenchmark", "visibility": "client.VisibilityBenchmark"}
parameters = [str(args.warmup), str(args.samples)] if args.mode == "legacy" else ["full"] if args.full_detail and args.mode == "scale" else []
subprocess.run([args.java, "-Xms128m", "-Xmx512m", "-cp", str(output) + os.pathsep + classpath,
                "io.github.miguellopesdel.rangi." + entrypoints[args.mode], *parameters], check=True)
