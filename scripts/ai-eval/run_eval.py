#!/usr/bin/env python3
"""Run an end-to-end AI photo-search evaluation against the local app.

Metrics:
- JSON success: recognized=true and content/answer non-empty
- answer accuracy: normalized answer match
- latency: p50 / p95 of the HTTP call
- failures: case id + reason

This is intentionally small and reproducible; it is not a benchmark.
"""
import argparse
import json
import math
import os
import re
import statistics
import time
import urllib.request
import uuid
from datetime import datetime
from fractions import Fraction
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


def request_json(method, url, payload=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=20) as response:
        return json.loads(response.read().decode("utf-8"))


def humanize(text):
    """Turn common LaTeX into plain text so the image is readable."""
    text = text or ""
    text = text.replace("$", "")
    text = text.replace("\\,", " ").replace("\\left", "").replace("\\right", "")
    text = text.replace("\\to", "->")
    text = text.replace("\\lim", "lim")
    text = text.replace("\\sin", "sin").replace("\\cos", "cos").replace("\\tan", "tan")
    text = text.replace("\\ln", "ln").replace("\\log", "log")
    text = text.replace("\\int", "integral").replace("\\sum", "sum")
    text = re.sub(r"\\frac\{([^{}]+)\}\{([^{}]+)\}", r"(\1)/(\2)", text)
    text = text.replace("\\", "")
    return text


def wrap_text(draw, text, font, max_width):
    lines = []
    for paragraph in text.split("\n"):
        if not paragraph:
            lines.append("")
            continue
        current = ""
        for char in paragraph:
            candidate = current + char
            if draw.textlength(candidate, font=font) <= max_width:
                current = candidate
            else:
                if current:
                    lines.append(current)
                current = char
        if current:
            lines.append(current)
    return lines


def make_image(case, path):
    width = 900
    font_path = r"C:\Windows\Fonts\msyh.ttc"
    font = ImageFont.truetype(font_path, 28)
    small = ImageFont.truetype(font_path, 24)
    title = ImageFont.truetype(font_path, 20)
    text = humanize(case["content"])
    option_lines = [humanize(o) for o in case.get("options", [])]
    body = text
    if option_lines:
        body += "\n\n" + "\n".join(option_lines)
    # First pass to measure height
    probe = Image.new("RGB", (width, 100), "white")
    draw = ImageDraw.Draw(probe)
    lines = wrap_text(draw, body, font, width - 80)
    height = max(420, 80 + len(lines) * 38 + 60)
    image = Image.new("RGB", (width, height), "white")
    draw = ImageDraw.Draw(image)
    draw.text((40, 24), f"Question {case['id']}", fill="#345", font=title)
    y = 70
    for line in lines:
        draw.text((40, y), line, fill="#111", font=font)
        y += 38
    image.save(path, "PNG")


def normalize_number(text):
    if text is None:
        return None
    t = str(text).replace("$", "").replace(" ", "").replace(",", "")
    # pi / \pi -> numeric
    t = t.replace("\\pi", "pi").replace("π", "pi")
    # LaTeX fraction: \frac{1}{2} or \frac12
    m = re.search(r"\\frac\s*\{([^{}]+)\}\s*\{([^{}]+)\}", t)
    if m:
        try:
            return float(Fraction(int(m.group(1)), int(m.group(2))))
        except Exception:
            pass
    m = re.search(r"\\frac\s*(\d+)\s*(\d+)", t)
    if m:
        try:
            return float(Fraction(int(m.group(1)), int(m.group(2))))
        except Exception:
            pass
    if "pi" in t.lower():
        return math.pi
    # Plain fraction: 1/2
    m = re.search(r"(-?\d+(?:\.\d+)?)\s*/\s*(-?\d+(?:\.\d+)?)", t)
    if m:
        try:
            return float(Fraction(int(m.group(1)), int(m.group(2))))
        except Exception:
            return None
    m = re.search(r"-?\d+(?:\.\d+)?", t)
    if not m:
        return None
    try:
        return float(m.group(0))
    except Exception:
        return None


def answer_correct(case, actual):
    expected = str(case.get("expected", "")).strip()
    actual = str(actual or "").strip()
    if case.get("type") == 1:
        m = re.search(r"[A-D]", actual.upper())
        return bool(m and m.group(0) == expected.upper())
    expected_num = normalize_number(expected)
    actual_num = normalize_number(actual)
    if expected_num is not None and actual_num is not None:
        return abs(expected_num - actual_num) < 1e-6
    return expected.lower() in actual.lower()


def post_image(base, token, image_path):
    boundary = "----eval" + uuid.uuid4().hex
    data = Path(image_path).read_bytes()
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="question.png"\r\n'
        f"Content-Type: image/png\r\n\r\n"
    ).encode("utf-8") + data + f"\r\n--{boundary}--\r\n".encode("utf-8")
    req = urllib.request.Request(
        base + "/api/ai/photo-search",
        data=body,
        method="POST",
        headers={
            "Authorization": "Bearer " + token,
            "Content-Type": f"multipart/form-data; boundary={boundary}",
        },
    )
    started = time.perf_counter()
    with urllib.request.urlopen(req, timeout=150) as response:
        payload = json.loads(response.read().decode("utf-8"))
    elapsed = time.perf_counter() - started
    return payload, elapsed


def percentile(values, p):
    if not values:
        return 0
    values = sorted(values)
    index = min(len(values) - 1, int(math.ceil(len(values) * p)) - 1)
    return values[max(0, index)]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default=os.getenv("APP_BASE_URL", "http://127.0.0.1:5173"))
    parser.add_argument("--username", default=os.getenv("EVAL_USERNAME", "learner"))
    parser.add_argument("--password", default=os.getenv("EVAL_PASSWORD", "LearnerDemo2026"))
    parser.add_argument("--cases", default=str(Path(__file__).with_name("cases.json")))
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--report", default="")
    args = parser.parse_args()

    base = args.base.rstrip("/")
    cases = json.loads(Path(args.cases).read_text(encoding="utf-8"))
    if args.limit:
        cases = cases[:args.limit]

    login = request_json("POST", base + "/api/auth/login", {
        "username": args.username,
        "password": args.password,
    })
    token = login["data"]["token"]

    work = Path(__file__).with_name("_tmp_images")
    work.mkdir(exist_ok=True)
    results = []
    for case in cases:
        image_path = work / f"q{case['id']}.png"
        make_image(case, image_path)
        try:
            payload, elapsed = post_image(base, token, image_path)
            data = payload.get("data") or {}
            recognized = bool(data.get("recognized"))
            content = (data.get("content") or "").strip()
            answer = (data.get("answer") or "").strip()
            json_ok = recognized and bool(content) and bool(answer)
            correct = answer_correct(case, answer) if json_ok else False
            results.append({
                "id": case["id"],
                "type": case["type"],
                "expected": case["expected"],
                "recognized": recognized,
                "json_ok": json_ok,
                "correct": correct,
                "answer": answer,
                "content": content,
                "latency_ms": round(elapsed * 1000),
                "model": data.get("model", ""),
                "warnings": data.get("warnings") or [],
                "error": "" if payload.get("code") == 0 else payload.get("message", ""),
            })
        except Exception as exc:
            results.append({
                "id": case["id"],
                "type": case["type"],
                "expected": case["expected"],
                "recognized": False,
                "json_ok": False,
                "correct": False,
                "answer": "",
                "content": "",
                "latency_ms": 0,
                "model": "",
                "warnings": [],
                "error": str(exc),
            })

    total = len(results)
    json_ok = sum(1 for r in results if r["json_ok"])
    correct = sum(1 for r in results if r["correct"])
    latencies = [r["latency_ms"] for r in results if r["latency_ms"] > 0]
    report = {
        "date": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "total": total,
        "jsonSuccess": json_ok,
        "jsonSuccessRate": round(json_ok / total * 100, 1) if total else 0,
        "answerCorrect": correct,
        "answerAccuracy": round(correct / total * 100, 1) if total else 0,
        "latencyP50Ms": int(statistics.median(latencies)) if latencies else 0,
        "latencyP95Ms": int(percentile(latencies, 0.95)) if latencies else 0,
        "results": results,
    }
    report_path = Path(args.report) if args.report else Path(__file__).with_name("report.json")
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    print(json.dumps({k: v for k, v in report.items() if k != "results"}, ensure_ascii=False, indent=2))
    print("failures:")
    for r in results:
        if not r["correct"]:
            print(f"  id={r['id']} expected={r['expected']} answer={r['answer']!r} error={r['error']!r}")


if __name__ == "__main__":
    main()
