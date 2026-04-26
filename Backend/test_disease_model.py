"""
Quick harness to validate disease inference end-to-end.

Usage:
    python test_disease_model.py --image sample.jpg --url http://127.0.0.1:5002/api/predict_disease
"""

import argparse
import json
import os
import sys
import time

import requests


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--image", required=True, help="Path to test image (jpg/png)")
    parser.add_argument(
        "--url",
        default="http://127.0.0.1:5002/api/predict_disease",
        help="Predict endpoint",
    )
    args = parser.parse_args()

    if not os.path.isfile(args.image):
        sys.exit(f"Image not found: {args.image}")

    with open(args.image, "rb") as f:
        files = {"image": (os.path.basename(args.image), f, "image/jpeg")}
        start = time.time()
        resp = requests.post(args.url, files=files, timeout=10)
        elapsed = time.time() - start

    print(f"Status: {resp.status_code} ({elapsed:.2f}s)")
    try:
        data = resp.json()
        print(json.dumps(data, indent=2))
    except Exception:
        print(resp.text)
        sys.exit(1)


if __name__ == "__main__":
    main()
