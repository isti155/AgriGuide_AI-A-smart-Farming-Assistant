"""
Generate preprocessing artifacts that match the training pipeline used in
crop_prediction_full_model_code.py.

The model was trained on 23 columns (after dropping Farm ID and recommendation
columns). We rebuild label encoders and a StandardScaler with the same column
order so inference uses the exact feature layout.
"""

import json
import os
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.preprocessing import LabelEncoder, StandardScaler

PROJECT_ROOT = Path(__file__).resolve().parent.parent
DATASET_PATH = Path(
    os.getenv(
        "AGRI_CROP_DATASET_PATH",
        PROJECT_ROOT / "crop_prediction_dataset.csv",
    )
)

ENCODERS_OUT = "crop_label_encoders.joblib"
SCALER_OUT = "crop_scaler.joblib"
FEATURE_MAP_OUT = "crop_feature_map.json"
UNKNOWN_TOKEN = "Unknown"

# Columns dropped during training (see crop_prediction_full_model_code.py)
DROP_COLUMNS = [
    "Farm ID",
    "Desired Crop",
    "Recommended Crop 1",
    "Recommended Crop 2",
    "Recommended Crop 3",
    "Crop Rotation History",
]

# Categorical columns encoded with LabelEncoder during training
CATEGORICAL_COLUMNS = [
    "Soil Texture",
    "Irrigation Type",
    "Disease Prediction",
    "Roadmap Step 1",
    "Roadmap Step 2",
    "Roadmap Step 3",
]


def main():
    path = Path(DATASET_PATH)
    if not path.is_file():
        raise FileNotFoundError(f"Dataset not found at: {path}")

    print(f"[INFO] Loading dataset: {path}")
    df = pd.read_csv(path)

    kept_columns = [c for c in df.columns.tolist() if c not in DROP_COLUMNS]
    numeric_columns = [c for c in kept_columns if c not in CATEGORICAL_COLUMNS]

    print(f"[INFO] Kept columns ({len(kept_columns)}): {kept_columns}")
    print(f"[INFO] Numeric columns: {numeric_columns}")
    print(f"[INFO] Categorical columns: {CATEGORICAL_COLUMNS}")

    defaults = {}
    for col in numeric_columns:
        series = pd.to_numeric(df[col], errors="coerce")
        defaults[col] = float(series.mean()) if not series.isna().all() else 0.0

    # Fit label encoders
    encoders = {}
    for col in CATEGORICAL_COLUMNS:
        df[col] = df[col].astype(str).fillna(UNKNOWN_TOKEN)
        le = LabelEncoder()
        le.fit(df[col])
        encoders[col] = le
    print("[INFO] Encoders fitted:", list(encoders.keys()))

    # Build matrix in the exact column order
    matrix = []
    for _, row in df.iterrows():
        vector = []
        for col in kept_columns:
            if col in CATEGORICAL_COLUMNS:
                le = encoders[col]
                try:
                    vector.append(int(le.transform([str(row[col])])[0]))
                except Exception:
                    vector.append(int(le.transform([UNKNOWN_TOKEN])[0]))
            else:
                try:
                    vector.append(float(row[col]))
                except Exception:
                    vector.append(defaults.get(col, 0.0))
        matrix.append(vector)

    X = np.array(matrix, dtype=float)
    print("[INFO] Matrix shape:", X.shape)

    scaler = StandardScaler()
    scaler.fit(X)

    joblib.dump(encoders, ENCODERS_OUT)
    joblib.dump(scaler, SCALER_OUT)

    feature_map = {
        "ordered_columns": kept_columns,
        "categorical": CATEGORICAL_COLUMNS,
        "numeric": numeric_columns,
        "defaults": defaults,
        "unknown_token": UNKNOWN_TOKEN,
    }
    Path(FEATURE_MAP_OUT).write_text(json.dumps(feature_map, indent=2), encoding="utf-8")

    print(f"[INFO] Saved: {ENCODERS_OUT}")
    print(f"[INFO] Saved: {SCALER_OUT}")
    print(f"[INFO] Saved: {FEATURE_MAP_OUT}")
    print("[DONE] Preprocessing artifacts generated successfully.")


if __name__ == "__main__":
    main()
