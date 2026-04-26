import argparse
import json
import sys
from pathlib import Path

# Ensure local backend module is importable.
ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from ai_endpoints import evaluate_disease_bytes  # noqa: E402


def pretty_print(response: dict):
    print("\nModel response:")
    print(json.dumps(response, indent=2))
    print("\nSummary:")
    print(f"  Disease: {response.get('disease')}")
    print(f"  Confidence: {response.get('confidence')}")
    print(f"  Used fallback: {response.get('used_fallback')}")
    print(f"  Model: {response.get('model_used')}")
    processing = response.get("processing") or {}
    if processing:
        print(f"  Inference time: {processing.get('inference_time'):.3f}s")
        print(f"  Input size: {processing.get('input_size')}")


def main():
    parser = argparse.ArgumentParser(description="Run local disease inference using the AI microservice code.")
    parser.add_argument("image", type=Path, help="Path to a leaf image (JPEG/PNG).")
    args = parser.parse_args()

    if not args.image.is_file():
        raise FileNotFoundError(f"Image not found: {args.image}")

    print(f"[INFO] Running inference on {args.image}")
    image_bytes = args.image.read_bytes()
    response = evaluate_disease_bytes(image_bytes, req_id="cli")
    pretty_print(response)


if __name__ == "__main__":
    main()
