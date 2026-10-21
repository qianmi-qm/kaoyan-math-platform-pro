#!/usr/bin/env python3
"""Recompute answer correctness after the normalization rules change.

This deliberately does not call the AI model again; it reuses the saved answers.
"""
import json
import statistics
from pathlib import Path

import run_eval


def main():
    root = Path(__file__).parent
    cases = json.loads((root / "cases.json").read_text(encoding="utf-8"))
    report_path = root / "report.json"
    report = json.loads(report_path.read_text(encoding="utf-8"))
    by_id = {c["id"]: c for c in cases}
    for result in report["results"]:
        case = by_id.get(result["id"])
        result["correct"] = bool(case and result["json_ok"]
                                 and run_eval.answer_correct(case, result["answer"]))
    total = len(report["results"])
    json_ok = sum(1 for r in report["results"] if r["json_ok"])
    correct = sum(1 for r in report["results"] if r["correct"])
    latencies = [r["latency_ms"] for r in report["results"] if r["latency_ms"] > 0]
    report.update({
        "total": total,
        "jsonSuccess": json_ok,
        "jsonSuccessRate": round(json_ok / total * 100, 1) if total else 0,
        "answerCorrect": correct,
        "answerAccuracy": round(correct / total * 100, 1) if total else 0,
        "latencyP50Ms": int(statistics.median(latencies)) if latencies else 0,
        "latencyP95Ms": int(run_eval.percentile(latencies, 0.95)) if latencies else 0,
    })
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "results"}, ensure_ascii=False, indent=2))
    for r in report["results"]:
        print(r["id"], r["expected"], "->", r["answer"], "correct=", r["correct"])


if __name__ == "__main__":
    main()
