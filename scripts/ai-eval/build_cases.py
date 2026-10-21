#!/usr/bin/env python3
"""Build a small, reproducible AI photo-search evaluation set from the question bank.

This script only reads question data through the admin API and writes a JSON file.
It does not call the AI model.
"""
import argparse
import json
import os
import urllib.request
from pathlib import Path


def request_json(method, url, payload=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=20) as response:
        return json.loads(response.read().decode("utf-8"))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default=os.getenv("APP_BASE_URL", "http://127.0.0.1:5173"))
    parser.add_argument("--username", default=os.getenv("EVAL_USERNAME", "learner"))
    parser.add_argument("--password", default=os.getenv("EVAL_PASSWORD", "LearnerDemo2026"))
    parser.add_argument("--output", default=str(Path(__file__).with_name("cases.json")))
    parser.add_argument("--ids", default="4,5,6,7,8,9,10,11,12,13")
    args = parser.parse_args()

    base = args.base.rstrip("/")
    login = request_json("POST", base + "/api/auth/login", {
        "username": args.username,
        "password": args.password,
    })
    token = login["data"]["token"]

    cases = []
    for raw_id in args.ids.split(","):
        question_id = int(raw_id.strip())
        body = request_json("GET", f"{base}/api/questions/{question_id}", token=token)
        q = body["data"]
        options = json.loads(q["options"]) if q.get("options") else []
        cases.append({
            "id": q["id"],
            "type": q["type"],
            "difficulty": q["difficulty"],
            "content": q["content"],
            "options": options,
            "expected": q["answer"],
        })

    output = Path(args.output)
    output.write_text(json.dumps(cases, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"wrote {len(cases)} cases to {output}")


if __name__ == "__main__":
    main()
