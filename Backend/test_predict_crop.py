import argparse
import json
from pathlib import Path

import requests


def load_payload(path: Path) -> dict:
    if not path.is_file():
        raise FileNotFoundError(f"Sample payload not found: {path}")
    return json.loads(path.read_text(encoding="utf-8"))


def main():
    parser = argparse.ArgumentParser(description="Smoke test for crop prediction endpoints.")
    parser.add_argument(
        "--file",
        type=Path,
        default=Path("Backend") / "sample_crop_request.json",
        help="Path to JSON payload to send.",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=5000,
        help="Target port (5000 for crop service, 5002 for AI microservice).",
    )
    args = parser.parse_args()

    payload = load_payload(args.file)
    url = f"http://127.0.0.1:{args.port}/predict" if args.port == 5000 else f"http://127.0.0.1:{args.port}/api/predict_crop"

    print(f"[INFO] Sending payload to {url}")
    resp = requests.post(url, json=payload, timeout=15)
    print(f"[INFO] HTTP {resp.status_code}")
    try:
        print(json.dumps(resp.json(), indent=2))
    except Exception:
        print(resp.text)


if __name__ == "__main__":
    main()
