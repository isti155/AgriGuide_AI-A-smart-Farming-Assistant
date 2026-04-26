import argparse
import json
import sys
import traceback
from pathlib import Path


def main(sample_path: Path):
    if not sample_path.exists():
        raise FileNotFoundError(f"Sample file not found: {sample_path}")

    payload = json.loads(sample_path.read_text(encoding="utf-8"))
    # Import inside the function so the heavy models only load when running the script.
    from ai_endpoints import app

    print(f"[INFO] Loaded sample payload from {sample_path}")
    try:
        with app.test_client() as client:
            resp = client.post("/api/predict_crop", json=payload)
            print(f"[INFO] HTTP {resp.status_code}")
            try:
                print(json.dumps(resp.get_json(), indent=2))
            except Exception:
                print(resp.data.decode("utf-8"))
    except Exception:
        traceback.print_exc()
        sys.exit(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Send a sample crop prediction request to the local Flask app.")
    parser.add_argument(
        "--sample",
        type=Path,
        default=Path("Backend") / "sample_crop_request.json",
        help="Path to a JSON file containing the request payload.",
    )
    args = parser.parse_args()
    main(args.sample)
