"""Summarize [AEWindowJob] lines from latest.log or archived .log.gz files. Standard library only."""
from __future__ import annotations

import argparse
import csv
import gzip
from collections import defaultdict
from pathlib import Path
import re
import statistics
import sys

FIELDS = ("id mode state restored paused tick ticks wall_ms max_budget updates checks pushes refused early "
          "partial retries pending longest_gap dispatch_us peak_us mean_tick_us tps_milli reason").split()
NUMERIC = set(FIELDS[5:-1])
LINE = re.compile(r"\[AEWindowJob\]\s+(id=[^\r\n]+)")
VALID = re.compile(r"[A-Za-z0-9][A-Za-z0-9_-]*\Z")


def parse(line):
    match = LINE.search(line)
    if not match:
        return None
    row = dict(part.split("=", 1) for part in match[1].split() if "=" in part)
    if not row.keys() >= set(FIELDS):
        return None
    if row["mode"] not in ("on", "off") or not VALID.fullmatch(row["id"]):
        return None
    if not re.fullmatch("[A-Z_]+", row["state"]) or not re.fullmatch("[-A-Z_]*", row["reason"]):
        return None
    if any(row[k] not in ("true", "false") for k in ("restored", "paused")):
        return None
    try:
        return {key: (int(row[key]) if key in NUMERIC else row[key]) for key in FIELDS}
    except ValueError:
        return None


def read(paths):
    jobs = {}
    for path in paths:
        open_log = gzip.open if path.suffix.lower() == ".gz" else open
        with open_log(path, "rt", encoding="utf-8", errors="replace") as stream:
            for line in stream:
                row = parse(line)
                if row and (row["id"] not in jobs or jobs[row["id"]]["updates"] <= row["updates"]):
                    jobs[row["id"]] = row
    return list(jobs.values())


def complete(row):
    return row["state"] == "COMPLETED" and row["paused"] == row["restored"] == "false"


def show(rows):
    groups = defaultdict(list)
    print("模式   观测最大额度    完整订单    中位 tick    实耗秒中位数    提前接单中位数    平均 tick 耗时中位数(ms)")
    for row in rows:
        if complete(row):
            groups[row["mode"], row["max_budget"]].append(row)
    for (mode, quota), values in sorted(groups.items()):
        def median(field):
            return statistics.median(x[field] for x in values)
        durations = [x["mean_tick_us"] / 1000 for x in values if x["mean_tick_us"] >= 0]
        mspt = f"{statistics.median(durations):.2f}" if durations else "无采样"
        print(f"{mode:<5} {quota:>8} {len(values):>12} {median('ticks'):>12g} {median('wall_ms')/1000:>14.3f}"
              f" {median('early'):>14g} {mspt:>18}")
    print(f"共 {len(rows)} 个运行片段，{sum(not complete(r) for r in rows)} 个暂停、读档或未完整结束的片段不计入对照。")
    print("请仅合并同一生产条件、同一目标和数量的测试日志。额度为运行时观测值，无法还原面板设置。")


def main():
    p = argparse.ArgumentParser(description="比较 AE Window Fix 本地测试日志，不联网。")
    p.add_argument("logs", nargs="+", type=Path)
    p.add_argument("--csv", type=Path, help="导出全部片段，每段一行")
    args = p.parse_args()
    rows = read(args.logs)
    if not rows:
        sys.exit("没有找到 [AEWindowJob] 记录。检查 trace=true、游戏版本及所选日志。")
    show(rows)
    if args.csv:
        if args.csv.resolve() in {p.resolve() for p in args.logs}:
            sys.exit("导出文件不能覆盖输入日志。")
        with args.csv.open("w", encoding="utf-8-sig", newline="") as stream:
            out = csv.DictWriter(stream, fieldnames=FIELDS)
            out.writeheader()
            out.writerows(rows)


if __name__ == "__main__":
    main()
