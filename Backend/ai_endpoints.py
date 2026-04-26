import os
import io
import json
import base64
import traceback
import time
from datetime import datetime, timedelta
from pathlib import Path
from math import sqrt
from flask import Flask, request, jsonify
from PIL import Image
import numpy as np
import joblib
import tensorflow as tf
import pandas as pd
import logging
import requests
from flask_cors import CORS
from roadmap_generator import ValidationError, generator as roadmap_service

PROJECT_ROOT = Path(
    os.getenv("AGRI_PROJECT_ROOT", Path(__file__).resolve().parent.parent)
).resolve()
BASE_DIR = Path(__file__).resolve().parent
MODELS_DIR = Path(os.getenv("AGRI_MODELS_ROOT", PROJECT_ROOT / "AI Models")).resolve()
DISEASE_OUTPUTS_DIR = (MODELS_DIR / "Disease Detection" / "outputs").resolve()
DEFAULT_DISEASE_TFLITE_PATH = (PROJECT_ROOT / "AI Models" / "Disease Detection" / "outputs" / "model_fp32.tflite").resolve()
DEFAULT_DISEASE_KERAS_PATH = (PROJECT_ROOT / "AI Models" / "Disease Detection" / "outputs" / "model_keras.h5").resolve()
DEFAULT_LABELS_PATH = DEFAULT_DISEASE_TFLITE_PATH.with_name("labels.json")

CROP_JOBLIB_PATH = str(Path(os.getenv(
    "AGRI_CROP_JOBLIB_PATH",
    PROJECT_ROOT / "AI Models" / "Crop Recommendation Model" / "crop_prediction_rf_model.joblib",
)).resolve())

DISEASE_MODEL_PATH = str(Path(os.getenv(
    "AGRI_DISEASE_MODEL_PATH",
    DEFAULT_DISEASE_KERAS_PATH,
)).resolve())
DISEASE_TFLITE_PATH = str(Path(os.getenv(
    "AGRI_DISEASE_TFLITE_PATH",
    DEFAULT_DISEASE_TFLITE_PATH,
)).resolve())
SKIP_DISEASE = os.getenv("AGRI_SKIP_DISEASE", "0").lower() in ("1", "true", "yes", "on")

DISEASE_DATASET_DIR = os.getenv(
    "AGRI_DISEASE_DATASET_DIR",
    str(BASE_DIR.parent / "Datasets" / "Diseases_Datasets"),
)

LOGIC_CROP_DATASET = os.getenv(
    "AGRI_LOGIC_CROP_DATASET",
    str(PROJECT_ROOT / "crop_prediction_dataset.csv"),
)
LOGIC_ROADMAP_DATASET = os.getenv(
    "AGRI_LOGIC_ROADMAP_DATASET",
    str(PROJECT_ROOT / "ai_roadmap.csv"),
)

LABELS_JSON_PATH = os.getenv(
    "AGRI_LABELS_JSON",
    str(DEFAULT_LABELS_PATH),
)

ENCODERS_PATH = str(Path(os.getenv(
    "AGRI_CROP_ENCODERS_PATH",
    BASE_DIR / "crop_label_encoders.joblib",
)).resolve())
SCALER_PATH = str(Path(os.getenv(
    "AGRI_CROP_SCALER_PATH",
    BASE_DIR / "crop_scaler.joblib",
)).resolve())
FEATURE_MAP_PATH = str(Path(os.getenv(
    "AGRI_CROP_FEATURE_MAP",
    BASE_DIR / "crop_feature_map.json",
)).resolve())

DISEASE_IMAGE_SIZE = (224, 224)
DISEASE_TFLITE_CANDIDATES = [
    ("default_fp32", DEFAULT_DISEASE_TFLITE_PATH),
    ("fp32", DISEASE_OUTPUTS_DIR / "model_fp32.tflite"),
    ("fp16", DISEASE_OUTPUTS_DIR / "model_fp16.tflite"),
    ("int8", DISEASE_OUTPUTS_DIR / "model_int8.tflite"),
]
DISEASE_KERAS_CANDIDATES = [
    ("keras", DEFAULT_DISEASE_KERAS_PATH),
    ("keras_best", DISEASE_OUTPUTS_DIR / "best_model.h5"),
]

OPENWEATHERMAP_API_KEY = os.getenv("OPENWEATHERMAP_API_KEY", "")
REQUEST_TIMEOUT = float(os.getenv("AGRI_REQUEST_TIMEOUT", "3.0"))

app = Flask(__name__)
# Enable CORS for Android emulator/physical devices
CORS(app)
app.config["JSON_SORT_KEYS"] = False
app.config["MAX_CONTENT_LENGTH"] = 6 * 1024 * 1024  # cap uploads to 6MB to avoid huge payloads

logging.basicConfig(
    filename="server.log",
    level=logging.INFO,
    format="%(asctime)s - %(levelname)s - %(message)s"
)

# Toggle verbose traces in JSON responses (debug only)
DEBUG_MODE = os.getenv("AGRI_DEBUG", "1").lower() not in ("0", "false", "off")

weather_cache = {}
CACHE_DURATION = int(os.getenv("AGRI_WEATHER_CACHE_SECONDS", "3600"))

def error_response(reason, suggestion="Please try again.", code=400, trace=None):
    logging.error(f"error_response: {reason} | suggestion: {suggestion}")
    body = {
        "status": "error",
        "error": str(reason),
        "reason": str(reason),
        "suggestion": str(suggestion),
        "code": code
    }
    if DEBUG_MODE and trace:
        body["trace"] = trace
    return jsonify(body), code


def disease_error_response(reason, details, code=500, trace=None):
    logging.error(f"disease_error_response: {reason} | details: {details}")
    body = {"error": str(reason), "details": str(details)}
    if DEBUG_MODE and trace:
        body["trace"] = trace
    return jsonify(body), code


@app.after_request
def add_security_headers(resp):
    resp.headers.setdefault("X-Content-Type-Options", "nosniff")
    resp.headers.setdefault("Cache-Control", "no-store")
    return resp

def cached_weather_fetch(key, fetch_fn):
    now = time.time()
    if key in weather_cache:
        entry = weather_cache[key]
        if now - entry["time"] < CACHE_DURATION:
            logging.info(f"cache hit for {key}")
            return entry["data"]
    logging.info(f"cache miss for {key} - fetching fresh")
    data = fetch_fn()
    weather_cache[key] = {"time": now, "data": data}
    return data

_logic_crop_df = None

def _load_logic_crop_df():
    global _logic_crop_df
    if _logic_crop_df is None:
        try:
            _logic_crop_df = pd.read_csv(LOGIC_CROP_DATASET)
            logging.info(f"Loaded logic crop dataset from {LOGIC_CROP_DATASET} rows={len(_logic_crop_df)}")
        except Exception:
            logging.exception("Failed to load logic crop dataset")
            _logic_crop_df = None
    return _logic_crop_df


def _logic_soil_improvements(soil_map: dict) -> list:
    out = []
    ph = soil_map.get("pH")
    n = soil_map.get("N")
    p = soil_map.get("P")
    k = soil_map.get("K")
    om = soil_map.get("organic_matter")
    moisture = soil_map.get("moisture")
    if isinstance(ph, (int, float)):
        if ph < 5.5:
            out.append("Raise pH toward 6.2-6.8 with lime; retest after 2 weeks.")
        elif ph > 7.8:
            out.append("High pH; consider gypsum/sulfur and avoid excess irrigation salts.")
    if isinstance(n, (int, float)) and n < 50:
        out.append("Nitrogen low - split apply urea/DAP based on crop demand.")
    if isinstance(p, (int, float)) and p < 30:
        out.append("Phosphorus low - band SSP/DAP near root zone.")
    if isinstance(k, (int, float)) and k < 50:
        out.append("Potassium low - apply MOP or composted manure.")
    if isinstance(om, (int, float)) and om < 2.0:
        out.append("Organic matter low - add compost/FYM before planting.")
    if isinstance(moisture, (int, float)):
        if moisture < 25:
            out.append("Soil moisture is low; irrigate lightly and use mulch.")
        elif moisture > 70:
            out.append("Soil moisture high; ensure drainage to avoid rot.")
    return out


def logic_crop_fallback(payload: dict, req_id: str = "logic") -> dict:
    df = _load_logic_crop_df()
    soil = payload.get("soil") or payload.get("soil_data") or {}
    data = payload.get("data") or payload
    soil_map = {
        "pH": float(soil.get("pH") or soil.get("ph") or data.get("ph") or 6.5),
        "moisture": float(soil.get("moisture") or data.get("moisture") or 30.0),
        "N": float((soil.get("NPK", {}) or {}).get("N") or soil.get("N") or data.get("N") or 80.0),
        "P": float((soil.get("NPK", {}) or {}).get("P") or soil.get("P") or data.get("P") or 35.0),
        "K": float((soil.get("NPK", {}) or {}).get("K") or soil.get("K") or data.get("K") or 60.0),
        "organic_matter": float(soil.get("organic_matter") or data.get("organic_matter") or 2.5),
        "rainfall": float(data.get("rainfall") or data.get("rainfall_mm") or 90.0),
        "temperature": float(data.get("temperature") or data.get("temperature_c") or 27.0),
        "humidity": float(data.get("humidity") or 70.0)
    }

    if df is None:
        logging.warning(f"[{req_id}] Logic crop fallback without dataset; using defaults.")
        improvements = _logic_soil_improvements(soil_map)
        return {
            "status": "success",
            "recommended_crop": "Rice",
            "top_k": [{"crop": "Rice", "confidence": 0.55}, {"crop": "Wheat", "confidence": 0.35}, {"crop": "Maize", "confidence": 0.25}],
            "scsi": 68,
            "scsi_text": "Logic fallback (no dataset) with conservative recommendation.",
            "recommended_improvements": improvements,
            "engine_used": "logic"
        }

    cols = {c.lower(): c for c in df.columns}
    def pick_col(keyword: str):
        for k, v in cols.items():
            if keyword in k:
                return v
        return None

    feature_cols = {
        "ph": pick_col("soil pH".lower()),
        "moisture": pick_col("soil moisture"),
        "n": pick_col("npk (n"),
        "p": pick_col("npk (p"),
        "k": pick_col("npk (k"),
        "om": pick_col("organic matter"),
        "rain": pick_col("rainfall"),
        "temp": pick_col("temperature"),
        "humidity": pick_col("humidity")
    }
    rec_cols = [pick_col("recommended crop 1"), pick_col("recommended crop 2"), pick_col("recommended crop 3")]

    scores = {}
    for _, row in df.iterrows():
        dist = 0.0
        weight = 0.0
        for key, col in feature_cols.items():
            if col is None:
                continue
            try:
                val = float(row[col])
                target = soil_map.get({
                    "ph": "pH",
                    "moisture": "moisture",
                    "n": "N",
                    "p": "P",
                    "k": "K",
                    "om": "organic_matter",
                    "rain": "rainfall",
                    "temp": "temperature",
                    "humidity": "humidity"
                }[key])
                dist += (val - target) ** 2
                weight += 1.0
            except Exception:
                continue
        if weight == 0:
            continue
        score = 1.0 / (1.0 + sqrt(dist / weight))
        for idx, col in enumerate(rec_cols):
            if not col:
                continue
            crop = str(row[col])
            if not crop or crop.lower() == "nan":
                continue
            crop_score = score * (1.0 if idx == 0 else 0.65 if idx == 1 else 0.45)
            scores[crop] = scores.get(crop, 0.0) + crop_score

    ranked = sorted(scores.items(), key=lambda kv: kv[1], reverse=True)
    best_crop, best_score = (ranked[0] if ranked else ("Rice", 0.5))
    top_k = [{"crop": c, "confidence": float(s)} for c, s in ranked[:3]]
    scsi = int(min(96, max(50, best_score * 100)))
    if scsi >= 85:
        scsi_text = "Excellent match (logic engine)."
    elif scsi >= 70:
        scsi_text = "Good match; consider mild soil corrections."
    else:
        scsi_text = "Moderate match; follow soil corrections before sowing."

    return {
        "status": "success",
        "recommended_crop": best_crop,
        "top_k": top_k,
        "model_confidence": None,
        "scsi": scsi,
        "scsi_text": scsi_text,
        "recommended_improvements": _logic_soil_improvements(soil_map),
        "engine_used": "logic"
    }

def _match_label(keyword: str) -> str:
    if not DISEASE_LABELS:
        return keyword
    normalized = keyword.lower().replace(" ", "").replace("_", "")
    for candidate in DISEASE_LABELS:
        cmp_norm = candidate.lower().replace("_", "")
        if normalized in cmp_norm or cmp_norm in normalized:
            return candidate
    return DISEASE_LABELS[0]


def _count_components(mask: np.ndarray, min_size: int = 12):
    visited = np.zeros(mask.shape, dtype=bool)
    height, width = mask.shape
    count = 0
    area = 0
    neighbors = [(1, 0), (-1, 0), (0, 1), (0, -1)]
    for y in range(height):
        for x in range(width):
            if not mask[y, x] or visited[y, x]:
                continue
            stack = [(y, x)]
            visited[y, x] = True
            size = 0
            while stack:
                yy, xx = stack.pop()
                size += 1
                for dy, dx in neighbors:
                    ny, nx = yy + dy, xx + dx
                    if 0 <= ny < height and 0 <= nx < width and mask[ny, nx] and not visited[ny, nx]:
                        visited[ny, nx] = True
                        stack.append((ny, nx))
            if size >= min_size:
                count += 1
                area += size
    total = mask.size
    return count, area / total if total else 0.0

def logic_disease_from_bytes(image_bytes: bytes, req_id: str = "logic-disease") -> dict:
    try:
        img = Image.open(io.BytesIO(image_bytes)).convert("RGB").resize((224, 224))
    except Exception:
        logging.exception("Logic disease fallback failed to read image")
        fallback_guidance = {
            "common_name": "Unknown (logic)",
            "bangladesh_notes": "Provide clear leaf photo for better match."
        }
        return {
            "status": "success",
            "disease": "Unknown",
            "confidence": 0.42,
            "severity": "mild",
            "description": "Image unreadable; provide clearer photo.",
            "cure": ["Retake photo in daylight", "Remove visibly infected leaves"],
            "prevention": ["Avoid overhead irrigation", "Use certified seed"],
            "top3": [],
            "predictions": [],
            "guide": fallback_guidance,
            "advice": "Provide a clearer leaf image under daylight.",
            "model_used": "logic",
            "used_fallback": True,
            "trace": "logic: unreadable image",
            "reasoning": "Image decoding issue"
        }

    arr = np.array(img)
    total = arr.shape[0] * arr.shape[1]
    green_mask = (arr[:, :, 1] > arr[:, :, 0]) & (arr[:, :, 1] > arr[:, :, 2])
    yellow_mask = (arr[:, :, 0] > 120) & (arr[:, :, 1] > 120) & (arr[:, :, 2] < 90)
    brown_mask = (arr[:, :, 0] > 140) & (arr[:, :, 1] < 120) & (arr[:, :, 2] < 120)
    dark_mask = np.sum(arr, axis=2) < 100
    white_mask = np.mean(arr, axis=2) > 220

    green_ratio = np.count_nonzero(green_mask) / total
    yellow_ratio = np.count_nonzero(yellow_mask) / total
    brown_ratio = np.count_nonzero(brown_mask) / total
    dark_ratio = np.count_nonzero(dark_mask) / total
    white_ratio = np.count_nonzero(white_mask) / total
    spot_count, spot_area_ratio = _count_components(brown_mask)

    if brown_ratio > 0.18 and yellow_ratio > 0.09 and spot_count >= 2:
        label = _match_label("Tomato_Early_blight")
        description = "Brown concentric spots with yellow halos; early blight signature."
        confidence = min(0.92, 0.65 + spot_area_ratio + brown_ratio)
    elif dark_ratio > 0.22 and green_ratio < 0.45:
        label = _match_label("Tomato_Late_blight")
        description = "Dark necrotic areas with low chlorophyll; late blight likely."
        confidence = min(0.9, 0.6 + dark_ratio + (spot_area_ratio * 0.4))
    elif white_ratio > 0.14:
        label = _match_label("Tomato_Leaf_Mold")
        description = "Pale powdery overlay with high white coverage."
        confidence = min(0.85, 0.5 + white_ratio)
    elif yellow_ratio > 0.15 and green_ratio < 0.6:
        label = _match_label("Tomato__Tomato_mosaic_virus")
        description = "Mottled yellow-green mosaic pattern."
        confidence = min(0.83, 0.55 + yellow_ratio)
    elif yellow_ratio > 0.12 and green_ratio > 0.45:
        label = _match_label("Tomato_Septoria_leaf_spot")
        description = "Scattered yellow lesions with ringed edges."
        confidence = min(0.78, 0.5 + brown_ratio + yellow_ratio)
    else:
        label = _match_label("Tomato_healthy")
        description = "No strong symptoms detected; possibly nutrient stress."
        confidence = 0.55

    severity = "severe" if (brown_ratio + yellow_ratio + dark_ratio) > 0.35 else "moderate" if (
        brown_ratio + yellow_ratio + dark_ratio) > 0.2 else "mild"
    guide = guide_for_label(label)
    advice = guide.get("type") or guide.get("common_name") or "Maintain sanitation and monitor field."
    prevention = guide.get("prevention") or [
        "Rotate with non-host crops",
        "Sanitize tools and avoid working when leaves are wet",
        "Monitor humidity and irrigate at soil level",
    ]

    fallback_top3 = [
        {"label": label, "confidence": round(confidence, 3)},
        {"label": _match_label("Tomato_Septoria_leaf_spot"), "confidence": round(max(0.05, 1 - confidence) * 0.5, 3)},
        {"label": _match_label("Tomato_healthy"), "confidence": round(max(0.05, 1 - confidence) * 0.5, 3)},
    ]

    reasoning = (
        f"Color ratios g={green_ratio:.2f} y={yellow_ratio:.2f} b={brown_ratio:.2f} "
        f"d={dark_ratio:.2f} spots={spot_count} area={spot_area_ratio:.2f}"
    )

    logging.info(f"[{req_id}] logic disease fallback reasoning: {reasoning}")

    return {
        "status": "success",
        "disease": label,
        "confidence": round(confidence, 3),
        "severity": severity,
        "description": description,
        "cure": guide.get("chemical_treatment") or guide.get("organic_treatment") or [],
        "prevention": prevention,
        "top3": fallback_top3,
        "predictions": fallback_top3,
        "guide": guide,
        "advice": advice,
        "model_used": "logic",
        "used_fallback": True,
        "trace": reasoning,
        "reasoning": reasoning,
        "timestamp": datetime.utcnow().isoformat() + "Z"
    }

def _water_threshold(crop: str) -> float:
    sensitivity = roadmap_service.CROP_CONFIG.get(crop, {}).get("water_sensitivity", "medium")
    return {"high": 65.0, "medium": 50.0, "low": 40.0}.get(sensitivity, 50.0)

def _estimate_liters(field_area_ha: float | None, crop: str) -> int:
    if field_area_ha is None:
        field_area_ha = 0.5
    sensitivity = roadmap_service.CROP_CONFIG.get(crop, {}).get("water_sensitivity", "medium")
    m3_per_ha = {"high": 6000.0, "medium": 4200.0, "low": 2800.0}.get(sensitivity, 4200.0)
    liters = int(m3_per_ha * field_area_ha)
    return max(0, min(liters, 2_000_000))

def _fetch_short_forecast(lat: float, lon: float) -> dict:
    """Lightweight 3-day forecast (precip only) using OpenWeather; tolerates failures."""
    if not OPENWEATHERMAP_API_KEY:
        return {"rain_next_3d": None, "rain_tomorrow": None}
    try:
        params = {
            "lat": lat,
            "lon": lon,
            "appid": OPENWEATHERMAP_API_KEY,
            "units": "metric",
        }
        resp = requests.get(
            "https://api.openweathermap.org/data/2.5/forecast",
            params=params,
            timeout=REQUEST_TIMEOUT,
        )
        resp.raise_for_status()
        body = resp.json()
        rain_next_3d = 0.0
        rain_tomorrow = 0.0
        now = datetime.utcnow()
        for entry in body.get("list", []):
            dt_val = entry.get("dt")
            if dt_val is None:
                continue
            ts = datetime.utcfromtimestamp(dt_val)
            delta_days = (ts.date() - now.date()).days
            if delta_days < 0 or delta_days > 2:
                continue
            precip = (entry.get("rain", {}).get("3h") or 0.0) + (entry.get("snow", {}).get("3h") or 0.0)
            rain_next_3d += precip
            if delta_days == 1:
                rain_tomorrow += precip
        return {
            "rain_next_3d": round(rain_next_3d, 2),
            "rain_tomorrow": round(rain_tomorrow, 2),
        }
    except Exception:
        logging.exception("short forecast fetch failed")
        return {"rain_next_3d": None, "rain_tomorrow": None}


def _safe_float(value, default=None):
    try:
        return float(value)
    except Exception:
        return default

def _assert_file_exists(path, name="file"):
    if not path:
        raise FileNotFoundError(f"{name} path is empty.")
    if not os.path.isfile(path):
        raise FileNotFoundError(f"{name} not found at: {path}")

print(f"[INFO] Loading crop recommendation model from: {CROP_JOBLIB_PATH}")
try:
    _assert_file_exists(CROP_JOBLIB_PATH, "Crop joblib model")
    crop_model = joblib.load(CROP_JOBLIB_PATH)
    print("[INFO] Crop model loaded.")
except Exception as e:
    logging.exception("Unable to load crop model")
    print("[ERROR] Unable to load crop model:", e)
    crop_model = None

class TrueDivide(tf.keras.layers.Layer):
    """Minimal layer to deserialize legacy 'TrueDivide' nodes saved to H5."""

    def call(self, inputs):
        if isinstance(inputs, (list, tuple)) and len(inputs) == 2:
            a, b = inputs
        else:
            a, b = inputs, 1.0
        return tf.math.truediv(a, b)

    def get_config(self):
        return {}

disease_model = None
tflite_interpreter = None
disease_model_info = {
    "backend": None,
    "variant": None,
    "path": None,
    "input_size": DISEASE_IMAGE_SIZE,
}

def _infer_input_size(shape):
    try:
        if shape is None:
            return DISEASE_IMAGE_SIZE
        if len(shape) >= 4:
            _, h, w, _ = shape
        elif len(shape) >= 3:
            h, w, _ = shape
        else:
            return DISEASE_IMAGE_SIZE
        if not h or not w:
            return DISEASE_IMAGE_SIZE
        return (int(h), int(w))
    except Exception:
        return DISEASE_IMAGE_SIZE

def _update_model_info(backend, variant, path, target_size):
    disease_model_info.update(
        {
            "backend": backend,
            "variant": variant,
            "path": str(path),
            "input_size": target_size,
        }
    )

def _load_tflite_candidates():
    candidates = []
    if DISEASE_TFLITE_PATH:
        candidates.append(("env", Path(DISEASE_TFLITE_PATH).resolve()))
    # Always prioritise the canonical default path to avoid mismatch with relative env overrides.
    candidates.append(("default", DEFAULT_DISEASE_TFLITE_PATH))
    candidates.extend(DISEASE_TFLITE_CANDIDATES)
    seen = set()
    filtered = []
    for variant, path in candidates:
        try:
            path_obj = Path(path).resolve()
        except Exception:
            continue
        if path_obj in seen:
            continue
        seen.add(path_obj)
        filtered.append((variant, path_obj))
    return filtered

if SKIP_DISEASE:
    print("[INFO] AGRI_SKIP_DISEASE=1 -> skipping disease model load to reduce startup time.")
else:
    try:
        for variant, path in _load_tflite_candidates():
            if not path.is_file():
                logging.info(f"[INFO] TFLite candidate missing: {path}")
                continue
            print(f"[INFO] Attempting to load TFLite model ({variant}) from: {path}")
            try:
                interpreter = tf.lite.Interpreter(model_path=str(path))
                interpreter.allocate_tensors()
                tflite_interpreter = interpreter
                input_size = _infer_input_size(interpreter.get_input_details()[0]["shape"])
                _update_model_info("tflite", variant, path, input_size)
                print(f"[INFO] TFLite interpreter ready ({variant}) input_size={input_size}")
                break
            except Exception as candidate_err:
                logging.exception(f"TFLite load failed for {path}")
                print(f"[ERROR] Failed to load TFLite {path}: {candidate_err}")
                tflite_interpreter = None
        if tflite_interpreter is None:
            for variant, path in DISEASE_KERAS_CANDIDATES:
                if not path.is_file():
                    logging.info(f"[INFO] Keras model missing: {path}")
                    continue
                print(f"[INFO] Loading disease Keras model ({variant}) from: {path}")
                _assert_file_exists(path, "Disease Keras model")
                disease_model = tf.keras.models.load_model(
                    str(path),
                    compile=False,
                    custom_objects={"TrueDivide": TrueDivide},
                )
                input_size = _infer_input_size(getattr(disease_model, "input_shape", None))
                _update_model_info("keras", variant, path, input_size)
                print("[INFO] Disease model loaded.")
                try:
                    print("[INFO] Model input shape:", disease_model.input_shape, "output shape:", disease_model.output_shape)
                except Exception:
                    pass
                break
        if tflite_interpreter is None and disease_model is None:
            raise RuntimeError("No disease model could be loaded.")
    except Exception as e:
        logging.exception("Unable to load disease model")
        print("[ERROR] Unable to load disease model:", e)
        disease_model = None
        tflite_interpreter = None

DISEASE_LABELS = []
# Preferred: load explicit labels.json produced at training time (ensures correct ordering)
if LABELS_JSON_PATH and os.path.isfile(LABELS_JSON_PATH):
    print(f"[INFO] Loading labels from labels.json: {LABELS_JSON_PATH}")
    try:
        with open(LABELS_JSON_PATH, "r", encoding="utf-8") as f:
            DISEASE_LABELS = json.load(f)
        if not isinstance(DISEASE_LABELS, list):
            raise ValueError("labels.json must contain a JSON array of label strings in model class order.")
    except Exception as e:
        logging.exception("Could not read labels.json")
        print("[ERROR] Could not read labels.json:", e)
        DISEASE_LABELS = []
else:
    # Fallback: scan dataset folder and use sorted folder names (deterministic but fragile)
    print("[WARN] No labels.json provided; auto-scanning dataset folder (class order may not match training).")
    try:
        if os.path.isdir(DISEASE_DATASET_DIR):
            for fn in sorted(os.listdir(DISEASE_DATASET_DIR)):
                p = os.path.join(DISEASE_DATASET_DIR, fn)
                if os.path.isdir(p):
                    DISEASE_LABELS.append(fn)
        else:
            print("[WARN] DISEASE_DATASET_DIR not found or not a directory:", DISEASE_DATASET_DIR)
    except Exception as e:
        logging.exception("Error scanning DISEASE_DATASET_DIR")
        print("[ERROR] Error scanning DISEASE_DATASET_DIR:", e)
        DISEASE_LABELS = []

print(f"[INFO] Final disease class count: {len(DISEASE_LABELS)}")
for i, lbl in enumerate(DISEASE_LABELS):
    print(f"  {i:03d}: {lbl}")

try:
    model_dir = os.path.dirname(DISEASE_MODEL_PATH) or "."
    save_labels_path = os.path.join(model_dir, "labels_autosaved.json")
    with open(save_labels_path, "w", encoding="utf-8") as fout:
        json.dump(DISEASE_LABELS, fout, ensure_ascii=False, indent=2)
    print("[INFO] Saved label list to", save_labels_path)
except Exception as e:
    logging.exception("Could not auto-save labels.json")
    print("[WARN] Could not auto-save labels.json:", e)

    "Corn__Common_Rust": {
        "common_name": "Common Rust (Maize)",
        "crop": "Maize",
        "type": "Fungal (Puccinia spp.)",
        "chemical_treatment": [
            {"name": "Azoxystrobin", "dosage": "0.05–0.08%", "frequency": "Apply at first sign; repeat every 14 days if needed", "notes": "Use early to protect new leaves."},
            {"name": "Propiconazole", "dosage": "Follow label (systemic)", "frequency": "1–2 applications", "notes": "Protective and curative activity."}
        ],
        "organic_treatment": [
            "Remove heavily infected residues after harvest.",
            "Use Bordeaux mixture as a foliar protectant if approved locally."
        ],
        "prevention": [
            "Plant resistant/ tolerant hybrids if available.",
            "Maintain adequate spacing for airflow to reduce leaf wetness.",
            "Avoid excessive nitrogen fertilizer that promotes lush growth."
        ],
        "bangladesh_notes": "Monitor during wet monsoon and late Kharif. Use hybrid seeds recommended by local seed companies and follow DAE guidelines."
    },

    "Corn__Gray_Leaf_Spot": {
        "common_name": "Gray Leaf Spot (Cercospora zeae-maydis)",
        "crop": "Maize",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Azoxystrobin + Difenoconazole mix", "dosage": "Per label", "frequency": "Apply at early symptom development", "notes": "Use alternation to prevent resistance."}
        ],
        "organic_treatment": [
            "Remove and burn crop residue (reduces inoculum).",
            "Apply neem or other biopesticide as a supportive measure."
        ],
        "prevention": [
            "Crop rotation with non-host crops (e.g., legumes).",
            "Residue management and deep ploughing."
        ],
        "bangladesh_notes": "Gray leaf spot severity increases with warm, humid weather. Manage residue and avoid continuous maize cropping."
    },

    "Corn__Healthy": {
        "common_name": "Healthy (Maize)",
        "crop": "Maize",
        "type": "none",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain recommended cultural practices; monitor routinely."],
        "prevention": ["Routine scouting, balanced nutrients, variety selection."],
        "bangladesh_notes": "Field appears healthy — maintain integrated crop management."
    },

    "Corn__Leaf_Blight": {
        "common_name": "Leaf Blight (Maize)",
        "crop": "Maize",
        "type": "Fungal/Bacterial depending on label",
        "chemical_treatment": [
            {"name": "Mancozeb or other multi-site protectant", "dosage": "Per label", "frequency": "Repeat every 7–10 days in wet weather", "notes": "Use as preventive spray during rainy season."}
        ],
        "organic_treatment": [
            "Ensure good drainage; remove affected leaves."
        ],
        "prevention": [
            "Avoid dense planting; crop rotation."
        ],
        "bangladesh_notes": "Monitor frequently during monsoon; consult Upazila office for specific spray recommendations."
    },

    "Corn__Northern_Leaf_Blight": {
        "common_name": "Northern Leaf Blight",
        "crop": "Maize",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Triazole fungicides (e.g., Tebuconazole)", "dosage": "Per label", "frequency": "Apply at first symptoms", "notes": "Systemic options work better as curatives."}
        ],
        "organic_treatment": [
            "Sanitation and residue management."
        ],
        "prevention": [
            "Plant resistant hybrids; rotate crops."
        ],
        "bangladesh_notes": "Common under high humidity; choose tolerant varieties in high-risk areas."
    },

    "Rice__blast": {
        "common_name": "Rice Blast",
        "crop": "Rice",
        "type": "Fungal (Magnaporthe oryzae)",
        "chemical_treatment": [
            {"name": "Tricyclazole", "dosage": "0.06–0.1% or per label", "frequency": "1–2 sprays at early outbreak", "notes": "Widely used in Bangladesh for blast control."},
            {"name": "Azoxystrobin", "dosage": "Per label", "frequency": "As directed", "notes": "Use alternation to reduce resistance risk."}
        ],
        "organic_treatment": [
            "Remove infected stubble; do not leave residues on land.",
            "Spray neem-based formulations as supportive control."
        ],
        "prevention": [
            "Use BRRI recommended blast-resistant varieties.",
            "Avoid excessive N fertilizer; maintain balanced nutrition.",
            "Ensure good field drainage to prevent prolonged leaf wetness."
        ],
        "bangladesh_notes": "Major epidemics occur in monsoon; report severe outbreaks to Upazila Agriculture Office (DAE) for guidance."
    },

    "Rice__bacterial_blight": {
        "common_name": "Bacterial Leaf Blight (BLB)",
        "crop": "Rice",
        "type": "Bacterial (Xanthomonas oryzae pv. oryzae)",
        "chemical_treatment": [
            {"name": "Copper-based bactericides (e.g., Copper oxychloride)", "dosage": "Follow label", "frequency": "Apply preventively when risk is high", "notes": "Limited curative effect; mainly protective."}
        ],
        "organic_treatment": [
            "Use clean seed and resistant varieties.",
            "Field sanitation and removal of infected plants."
        ],
        "prevention": [
            "Use BLB-resistant varieties recommended by BRRI.",
            "Avoid excess nitrogen; manage irrigation carefully."
        ],
        "bangladesh_notes": "BLB can be severe in lowland flooded paddies; consult DAE for resistant varieties and seed sources."
    },

    "Rice__Brown_Spot": {
        "common_name": "Brown Spot",
        "crop": "Rice",
        "type": "Fungal (Bipolaris oryzae)",
        "chemical_treatment": [
            {"name": "Mancozeb or Copper oxychloride", "dosage": "Per label", "frequency": "Repeat in wet conditions", "notes": "Mostly protective sprays."}
        ],
        "organic_treatment": [
            "Improve nutrient management (K and Zn deficiencies increase susceptibility).",
            "Seed treatment with beneficial microbes."
        ],
        "prevention": [
            "Ensure balanced fertilization, especially potassium and zinc.",
            "Maintain good field hygiene."
        ],
        "bangladesh_notes": "Brown spot often linked to poor nutrition or drought stress; soil testing beneficial."
    },

    "Rice__Healthy": {
        "common_name": "Healthy Rice",
        "crop": "Rice",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain balanced fertilization and good water management."],
        "prevention": ["Routine scouting, use certified seeds and DAE guidelines."],
        "bangladesh_notes": "Crop appears healthy; continue normal management."
    },

    "Rice__Leaf_Blast": {
        "common_name": "Leaf Blast (Rice)",
        "crop": "Rice",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Tricyclazole", "dosage": "Per label", "frequency": "Apply when lesions first appear", "notes": "Targeted sprays during early infection are most effective."}
        ],
        "organic_treatment": [
            "Destroy infected residues; use neem spray as supportive control."
        ],
        "prevention": [
            "Choose resistant varieties; control nitrogen application."
        ],
        "bangladesh_notes": "Blast risk increases in high humidity and wind-driven rain — monitor weather closely."
    },

    "Rice__leaf_scald": {
        "common_name": "Leaf Scald",
        "crop": "Rice",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Propiconazole or Triazoles", "dosage": "Per label", "frequency": "Apply at first sign", "notes": "Systemic fungicides may reduce spread."}
        ],
        "organic_treatment": [
            "Improve water and nutrient management; remove infected leaves."
        ],
        "prevention": [
            "Avoid high N fertilizer rates and stale water."
        ],
        "bangladesh_notes": "Occurs in warm and moist conditions; control via balanced inputs."
    },

    "Rice__Neck_Blast": {
        "common_name": "Neck Blast",
        "crop": "Rice",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Tricyclazole or Azoxystrobin", "dosage": "Per label", "frequency": "Spray at booting/panicle emergence", "notes": "Timing is critical to protect the panicle."}
        ],
        "organic_treatment": ["Field sanitation; choose resistant lines."],
        "prevention": ["Avoid heavy N at late stages; follow BRRI recommendations."],
        "bangladesh_notes": "Neck blast causes yield losses; alert DAE for area outbreaks."
    },

    "Rice__tungro": {
        "common_name": "Rice Tungro Virus",
        "crop": "Rice",
        "type": "Viral (transmitted by leafhoppers)",
        "chemical_treatment": [
            {"name": "Insecticide for vector control (e.g., imidacloprid/acephate - follow label)", "dosage": "Per label", "frequency": "Early season sprays to control leafhoppers", "notes": "Use preventive vector control at transplanting."}
        ],
        "organic_treatment": [
            "Use yellow sticky traps and biological control where possible.",
            "Maintain field sanitation to reduce vector habitats."
        ],
        "prevention": [
            "Use tungro-resistant varieties recommended by BRRI.",
            "Manage planting time and vector control around seedling stage."
        ],
        "bangladesh_notes": "Tungro outbreaks are serious; DAE has resistant varieties and advisories — contact local office."
    },

    "Rice__Hispa": {
        "common_name": "Rice Hispa (Leaf miner beetle)",
        "crop": "Rice",
        "type": "Insect/Pest",
        "chemical_treatment": [
            {"name": "Lambda-cyhalothrin or Carbaryl (per label and safety),", "dosage": "Per label", "frequency": "As required", "notes": "Target larvae stages early in infestation."}
        ],
        "organic_treatment": [
            "Handpicking in small fields, use of biopesticides like Beauveria bassiana.",
            "Encourage natural enemies and implement IPM."
        ],
        "prevention": [
            "Maintain balanced fertilization and reduce excessive nitrogen.",
            "Use light traps or pheromone traps if available."
        ],
        "bangladesh_notes": "Local scouting and early detection reduce yield losses; consult extension for specific control."
    },

    "Sheath_Blight": {
        "common_name": "Sheath Blight",
        "crop": "Rice",
        "type": "Fungal (Rhizoctonia solani)",
        "chemical_treatment": [
            {"name": "Validamycin A or Triazole group fungicides (per label)", "dosage": "Per label", "frequency": "Apply at early spread", "notes": "Often used in high-yielding irrigated systems."}
        ],
        "organic_treatment": [
            "Improve drainage and reduce humidity near ground level.",
            "Use biological fungicide products where available."
        ],
        "prevention": [
            "Avoid dense planting; manage nitrogen to avoid excessive canopy humidity.",
            "Rotate with non-host crops."
        ],
        "bangladesh_notes": "Common in lowland irrigated areas; manage water levels to reduce severity."
    },


    "Potato__Early_Blight": {
        "common_name": "Potato Early Blight",
        "crop": "Potato",
        "type": "Fungal (Alternaria solani)",
        "chemical_treatment": [
            {"name": "Mancozeb or Chlorothalonil", "dosage": "Per label", "frequency": "Repeat at 7–10 day intervals during favorable conditions", "notes": "Apply preventatively if disease history exists."}
        ],
        "organic_treatment": [
            "Remove and destroy infected foliage.",
            "Use copper sprays as an organic-friendly option."
        ],
        "prevention": [
            "Use certified seed to avoid seed-borne inoculum.",
            "Maintain crop rotation and avoid planting in consecutive seasons."
        ],
        "bangladesh_notes": "Ensure good drainage in potato beds; fungicide timing is critical."
    },

    "Potato__Late_Blight": {
        "common_name": "Potato Late Blight (Phytophthora infestans)",
        "crop": "Potato",
        "type": "Oomycete",
        "chemical_treatment": [
            {"name": "Mancozeb + Cymoxanil or Metalaxyl-M", "dosage": "Per label", "frequency": "Apply at first signs; repeat as advised", "notes": "Late blight can destroy potato crops quickly; rapid action required."}
        ],
        "organic_treatment": [
            "Remove and destroy infected plants immediately (do not compost).",
            "Use copper-based products to slow spread."
        ],
        "prevention": [
            "Use certified seed; avoid cull piles; good drainage.",
            "Plant in well-drained raised beds."
        ],
        "bangladesh_notes": "Late blight outbreaks escalate quickly after wet periods — monitor forecasts and act fast."
    },

    "Potato__Healthy": {
        "common_name": "Healthy Potato",
        "crop": "Potato",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain balanced fertilization and timely watering."],
        "prevention": ["Crop rotation and use of certified seed."],
        "bangladesh_notes": "Crop is healthy; continue good agronomy."
    },


    "Pepper__bell__Bacterial_spot": {
        "common_name": "Pepper Bacterial Spot",
        "crop": "Pepper (Bell)",
        "type": "Bacterial",
        "chemical_treatment": [
            {"name": "Copper-based bactericide (e.g., Copper oxychloride)", "dosage": "Per label", "frequency": "Apply preventively and at early infection", "notes": "Limited curative action; mainly protective."}
        ],
        "organic_treatment": [
            "Remove infected plant parts and avoid overhead irrigation.",
            "Use hot-water seed treatment for seeds to reduce seed-borne bacteria."
        ],
        "prevention": [
            "Use certified disease-free transplants.",
            "Rotate crops and sanitize tools."
        ],
        "bangladesh_notes": "Warm, wet conditions favor spread; use drip irrigation and protect transplants."
    },

    "Pepper__bell__healthy": {
        "common_name": "Healthy Pepper (Bell)",
        "crop": "Pepper",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Monitor and maintain recommended nutrient and water management."],
        "prevention": ["Use quality transplants and practice crop rotation."],
        "bangladesh_notes": "Crop looks healthy; follow IPM practices to keep pests and diseases low."
    },


    "Tomato_Early_blight": {
        "common_name": "Tomato Early Blight (Alternaria solani)",
        "crop": "Tomato",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Mancozeb", "dosage": "Per label (commonly 2.5 g/l)", "frequency": "7–10 days", "notes": "Alternate with a systemic fungicide to reduce resistance."},
            {"name": "Chlorothalonil", "dosage": "Per label", "frequency": "7–14 days", "notes": "Protective fungicide."}
        ],
        "organic_treatment": [
            "Remove infected leaves and burn them.",
            "Use copper sprays or neem as supportive measures."
        ],
        "prevention": [
            "Ensure wide spacing and good air flow.",
            "Keep lower foliage dry; stake plants if needed."
        ],
        "bangladesh_notes": "Common after rain events; DAE recommends sanitation and resistant varieties when available."
    },

    "Tomato__healthy": {
        "common_name": "Healthy Tomato",
        "crop": "Tomato",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain balanced nutrition and pest checks."],
        "prevention": ["Routine scouting and sanitation."],
        "bangladesh_notes": "Crop healthy — continue standard management."
    },

    "Tomato_Late_blight": {
        "common_name": "Tomato Late Blight",
        "crop": "Tomato",
        "type": "Fungal (Phytophthora infestans)",
        "chemical_treatment": [
            {"name": "Mancozeb or Metalaxyl-M formulations", "dosage": "Per label", "frequency": "Apply at first sign and repeat 7–10 days", "notes": "Late blight spreads rapidly under cool, wet conditions."}
        ],
        "organic_treatment": [
            "Remove and destroy infected plants immediately.",
            "Copper sprays may slow spread."
        ],
        "prevention": [
            "Avoid continuous tomato cropping and improve drainage.",
            "Use certified transplants."
        ],
        "bangladesh_notes": "Late blight can be devastating; rapid removal of infected plants recommended."
    },

    "Tomato_Bacterial_spot": {
        "common_name": "Tomato Bacterial Spot",
        "crop": "Tomato",
        "type": "Bacterial",
        "chemical_treatment": [
            {"name": "Copper-based bactericide", "dosage": "Per label", "frequency": "Preventive/early application", "notes": "Limited curative effect."}
        ],
        "organic_treatment": [
            "Sanitation; use disease-free seed and transplants.",
            "Copper alternatives may be used if approved."
        ],
        "prevention": [
            "Avoid overhead irrigation; maintain spacing.",
            "Avoid moving between fields when wet."
        ],
        "bangladesh_notes": "High humidity favors bacterial spread; sanitize tools and transplants."
    },

    "Tomato_Leaf_Mold": {
        "common_name": "Tomato Leaf Mold",
        "crop": "Tomato",
        "type": "Fungal (Passalora fulva)",
        "chemical_treatment": [
            {"name": "Copper oxychloride or protected fungicides", "dosage": "Per label", "frequency": "Apply preventively in humid conditions", "notes": "Greenhouse conditions often favor leaf mold."}
        ],
        "organic_treatment": [
            "Reduce humidity inside protected structures; remove infected leaves."
        ],
        "prevention": [
            "Improve air circulation; avoid overhead watering."
        ],
        "bangladesh_notes": "Common in poorly ventilated nurseries and greenhouses — focus on sanitation and ventilation."
    },

    "Tomato_Target_Spot": {
        "common_name": "Tomato Target Spot",
        "crop": "Tomato",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Azoxystrobin or Mancozeb", "dosage": "Per label", "frequency": "7–10 days", "notes": "Alternate chemistries to prevent resistance."}
        ],
        "organic_treatment": [
            "Remove and destroy infected material."
        ],
        "prevention": [
            "Good sanitation and adequate spacing."
        ],
        "bangladesh_notes": "Rotate crops and avoid planting susceptible varieties in high-risk seasons."
    },

    "Tomato_Tomato_mosaic_virus": {
        "common_name": "Tomato Mosaic Virus (ToMV)",
        "crop": "Tomato",
        "type": "Viral",
        "chemical_treatment": [],
        "organic_treatment": [
            "There is no chemical cure for viruses; control vectors and use resistant varieties."
        ],
        "prevention": [
            "Use virus-free seed and transplants, sanitize tools and hands frequently.",
            "Control insect vectors (aphids, thrips) that spread some viruses."
        ],
        "bangladesh_notes": "Seed and nursery hygiene are critical. Use certified seed and isolate new transplants."
    },

    "Tomato_Tomato_YellowLeaf_Curl_Virus": {
        "common_name": "Tomato Yellow Leaf Curl Virus (TYLCV)",
        "crop": "Tomato",
        "type": "Viral (whitefly-transmitted)",
        "chemical_treatment": [
            {"name": "Control whitefly vectors with insecticides (e.g., imidacloprid) - follow label", "dosage": "Per label", "frequency": "As needed to reduce vector populations", "notes": "Combine with trap crops and nets."}
        ],
        "organic_treatment": [
            "Use reflective mulches and yellow sticky traps to deter whiteflies.",
            "Introduce or conserve natural enemies."
        ],
        "prevention": [
            "Use TYLCV-resistant varieties and netting for nurseries.",
            "Sanitation of seedlings and isolation of infected plants."
        ],
        "bangladesh_notes": "TYLCV has high impact on yield; local extension may advise resistant hybrids and integrated vector management."
    },

    "Tomato_Septoria_leaf_spot": {
        "common_name": "Septoria Leaf Spot (Tomato)",
        "crop": "Tomato",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Copper fungicides or Mancozeb", "dosage": "Per label", "frequency": "Repeat 7–14 days during wet spells", "notes": "Protect new foliage."}
        ],
        "organic_treatment": ["Remove infected leaves; apply copper sprays under organic label allowance."],
        "prevention": ["Avoid water splashing, prune to improve airflow."],
        "bangladesh_notes": "Manage during monsoon, increase spacing and sanitation."
    },

    "Tomato_Spider_mites_Two_spotted_spider_mite": {
        "common_name": "Two-spotted Spider Mite",
        "crop": "Tomato (and others)",
        "type": "Arachnid (mite) pest",
        "chemical_treatment": [
            {"name": "Abamectin or Spiromesifen (miticides)", "dosage": "Per label", "frequency": "Apply at early infestation", "notes": "Rotate modes of action to prevent resistance."}
        ],
        "organic_treatment": [
            "Use biocontrol agents (predatory mites) where feasible.",
            "Apply neem oil or horticultural oils to suppress mites."
        ],
        "prevention": [
            "Avoid water stress and maintain humidity control (mites thrive in hot, dry conditions).",
            "Use predatory mite introductions in greenhouses."
        ],
        "bangladesh_notes": "Hot, dry spells favor mites — monitor under plastic tunnels and greenhouses."
    },

    "Sugarcane_Bacterial_Blight": {
        "common_name": "Sugarcane Bacterial Blight",
        "crop": "Sugarcane",
        "type": "Bacterial",
        "chemical_treatment": [
            {"name": "Copper bactericides (limited efficacy)", "dosage": "Per label", "frequency": "Preventive", "notes": "Mainly protective; manage agronomy."}
        ],
        "organic_treatment": ["Remove infected canes; maintain cleanliness."],
        "prevention": [
            "Use healthy setts, avoid mechanical wounds during planting.",
            "Rotate with non-hosts where possible."
        ],
        "bangladesh_notes": "Sugarcane production areas should source disease-free planting material from certified nurseries."
    },

    "Sugarcane_Healthy": {
        "common_name": "Healthy Sugarcane",
        "crop": "Sugarcane",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Continue balanced nutrient application and weed control."],
        "prevention": ["Use quality setts and manage irrigation."],
        "bangladesh_notes": "Healthy crop — follow recommended nutrition schedule."
    },

    "Sugarcane_Red_Rot": {
        "common_name": "Sugarcane Red Rot",
        "crop": "Sugarcane",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Carbendazim or other systemic fungicides (per label)", "dosage": "Per label", "frequency": "Apply at early signs if recommended", "notes": "Use certified material and field sanitation."}
        ],
        "organic_treatment": ["Burn or destroy infected canes; ensure clean setts."],
        "prevention": [
            "Avoid mono-cropping; use clean planting material.",
            "Timely harvest to avoid infection build-up."
        ],
        "bangladesh_notes": "Red rot can be severe in humid areas — source disease-free planting material."
    },

    "Wheat__Brown_Rust": {
        "common_name": "Brown Rust (Stripe/Puccinia spp.)",
        "crop": "Wheat",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Triazole fungicides (e.g., Tebuconazole)", "dosage": "Per label", "frequency": "Apply at early flag leaf stage if epidemic", "notes": "Protect yield-critical leaves."}
        ],
        "organic_treatment": ["Use resistant varieties and remove volunteer wheat."],
        "prevention": ["Plant resistant cultivars and rotate crops."],
        "bangladesh_notes": "Wheat rusts can spread rapidly; use resistant varieties recommended by local research institutes."
    },

    "Wheat__Yellow_Rust": {
        "common_name": "Yellow Rust (Stripe Rust)",
        "crop": "Wheat",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Azoxystrobin or Propiconazole", "dosage": "Per label", "frequency": "Apply at early symptoms", "notes": "Combine with resistant varieties."}
        ],
        "organic_treatment": ["No reliable organic cure; use preventive cultural measures."],
        "prevention": ["Use resistant varieties and timely fungicide when threshold exceeded."],
        "bangladesh_notes": "Monitor regional rust alerts and act on DAE advisories."
    },

    "Wheat__Healthy": {
        "common_name": "Healthy Wheat",
        "crop": "Wheat",
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain appropriate fertilization and irrigation."],
        "prevention": ["Use certified seed and follow disease advisory."],
        "bangladesh_notes": "Continue IPM and recommended agronomy."
    },

    # ---------- OTHER / MISC (as seen in dataset) ----------
    "Narrow_Brown_Leaf_Spot": {
        "common_name": "Narrow Brown Leaf Spot",
        "crop": "Various cereals/vegetables depending on host",
        "type": "Fungal",
        "chemical_treatment": [
            {"name": "Mancozeb or similar protectant", "dosage": "Per label", "frequency": "Repeat in wet conditions", "notes": "Protective sprays reduce spread."}
        ],
        "organic_treatment": ["Residue management and improved drainage."],
        "prevention": ["Avoid planting in infected fields consecutively."],
        "bangladesh_notes": "Local identification needed to confirm host crop; consult extension for specific control."
    },

    "Pepper__bell__Bacterial_spot": {
        "common_name": "Pepper Bacterial Spot",
        "crop": "Pepper",
        "type": "Bacterial",
        "chemical_treatment": [{"name":"Copper oxychloride","dosage":"Per label","frequency":"Preventive","notes":"Limited curative action."}],
        "organic_treatment":["Sanitation and use of clean transplants."],
        "prevention":["Seed and transplant hygiene."],
        "bangladesh_notes":"Monitor nursery hygiene; avoid overhead irrigation in humid seasons."
    },

    "Potato__Late_Blight": {
        "common_name": "Potato Late Blight",
        "crop": "Potato",
        "type": "Oomycete",
        "chemical_treatment": [{"name":"Cymoxanil+Mancozeb","dosage":"Per label","frequency":"As required","notes":"Quick action needed."}],
        "organic_treatment":["Remove infected plants; copper products as supportive."],
        "prevention":["Use certified seed; avoid cull piles."],
        "bangladesh_notes":"Severe in wet conditions; rapid response is critical."
    },

    "Rice__bacterial_blight": {
        "common_name": "Bacterial Leaf Blight",
        "crop": "Rice",
        "type": "Bacterial",
        "chemical_treatment":[{"name":"Copper oxychloride","dosage":"Per label","frequency":"Preventive","notes":"Limited curative action."}],
        "organic_treatment":["Use resistant varieties and sanitation."],
        "prevention":["Proper water and fertilizer management."],
        "bangladesh_notes":"Contact DAE for resistant varieties and local advisories."
    },

    "PlantVillage": {
        "common_name": "PlantVillage dataset label (mixed)",
        "crop": "Various",
        "type": "Mixed/metadata",
        "chemical_treatment": [],
        "organic_treatment": ["N/A - dataset label."],
        "prevention": ["N/A"],
        "bangladesh_notes": "Dataset helper folder - not a disease class."
    },

    "Tomato_Early_blight": {
        "common_name": "Tomato Early Blight",
        "crop": "Tomato",
        "type": "Fungal",
        "chemical_treatment": [{"name":"Mancozeb","dosage":"Per label","frequency":"7–10 days","notes":"Alternate chemistries."}],
        "organic_treatment":["Remove infected leaves; use neem."],
        "prevention":["Spacing and sanitation."],
        "bangladesh_notes":"Monitor after rain events; coordinate with local extension for resistant varieties."
    },

    "Healthy": {
        "common_name": "Healthy",
        "crop": None,
        "type": "None",
        "chemical_treatment": [],
        "organic_treatment": ["Maintain recommended nutrition and irrigation."],
        "prevention": ["Routine scouting, sanitation."],
        "bangladesh_notes": "No disease detected with high confidence; continue scouting."
    },

    "__DEFAULT__": {
        "common_name": "Unknown / Unmapped disease",
        "crop": None,
        "type": "Unknown",
        "chemical_treatment": [],
        "organic_treatment": ["Collect samples and contact local extension office for confirmation."],
        "prevention": ["Maintain crop hygiene and avoid excessive fertilization."],
        "bangladesh_notes": "If unsure, submit a sample to the nearest Upazila Agriculture Office or DAE lab."
    }
}

def guide_for_label(label):
    # exact match
    if label in DISEASE_GUIDE:
        return DISEASE_GUIDE[label]
    # try normalized forms
    n = label.strip().replace(" ", "_")
    if n in DISEASE_GUIDE:
        return DISEASE_GUIDE[n]
    for k in DISEASE_GUIDE.keys():
        if k.lower() == label.lower():
            return DISEASE_GUIDE[k]
    for k in DISEASE_GUIDE.keys():
        if k.lower().startswith(label.lower()):
            return DISEASE_GUIDE[k]
    return DISEASE_GUIDE["__DEFAULT__"]

def _load_image_bytes():
    """
    Supports:
    - multipart/form-data with key 'image'
    - JSON body with 'image_base64'
    Returns raw bytes.
    """
    max_len = app.config.get("MAX_CONTENT_LENGTH")
    if request.content_length and max_len and request.content_length > max_len:
        raise ValueError("Image payload exceeds 6MB limit.")

    if request.files:
        f = request.files.get("image") or next(iter(request.files.values()))
        if f is None:
            raise ValueError("Image file missing in multipart payload.")
        if f.mimetype and not f.mimetype.startswith("image/"):
            raise ValueError(f"Unsupported content type: {f.mimetype}. Upload an image file.")
        data = f.read()
        if not data:
            raise ValueError("Empty image file uploaded.")
        return data

    req_json = request.get_json(silent=True) or {}
    img_b64 = req_json.get("image_base64") or req_json.get("image_base64_str") or req_json.get("image_base64_string")
    if not img_b64:
        raise ValueError("No image provided. Send multipart 'image' or JSON 'image_base64'.")
    if "," in img_b64:
        img_b64 = img_b64.split(",")[-1]
    try:
        decoded = base64.b64decode(img_b64.strip())
    except Exception:
        raise ValueError("Invalid base64 image payload.")
    if max_len and len(decoded) > max_len:
        raise ValueError("Image payload exceeds 6MB limit.")
    return decoded

def preprocess_image_bytes(image_bytes: bytes, target_size):
    try:
        img = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        try:
            from PIL import ImageOps
            img = ImageOps.exif_transpose(img)
        except Exception:
            pass
        img = img.resize(target_size, Image.Resampling.BILINEAR if hasattr(Image, "Resampling") else Image.BILINEAR)
        arr = np.asarray(img, dtype=np.float32) / 255.0
        if arr.ndim != 3 or arr.shape[2] != 3:
            raise ValueError(f"Unexpected image shape after resize: {arr.shape}")
        tensor = np.expand_dims(arr, axis=0).astype(np.float32)
        return tensor
    except Exception as exc:
        raise ValueError(f"Failed to preprocess image: {exc}")

def _quantize_tensor(float_tensor: np.ndarray, scale: float, zero_point: int, dtype):
    if scale is None or scale == 0:
        scale = 1.0 / 255.0
    low = np.iinfo(dtype).min if np.issubdtype(dtype, np.integer) else 0
    high = np.iinfo(dtype).max if np.issubdtype(dtype, np.integer) else 255
    quant = np.round(float_tensor / float(scale) + float(zero_point))
    quant = np.clip(quant, low, high)
    return quant.astype(dtype)

def _model_snapshot():
    return {
        "backend": disease_model_info.get("backend"),
        "variant": disease_model_info.get("variant"),
        "path": disease_model_info.get("path"),
        "input_size": disease_model_info.get("input_size", DISEASE_IMAGE_SIZE),
    }

def _normalize_predictions(preds: np.ndarray) -> np.ndarray:
    arr = np.array(preds, dtype=np.float32).flatten()
    if arr.size == 0:
        raise RuntimeError("Disease model returned empty output.")
    if arr.max() > 1.0 or arr.min() < 0.0 or not np.isclose(arr.sum(), 1.0, atol=0.05):
        exps = np.exp(arr - np.max(arr))
        total = np.sum(exps)
        if total <= 0 or not np.isfinite(total):
            arr = np.full_like(arr, 1.0 / arr.size)
        else:
            arr = exps / total
    return arr

def _predict_with_tflite(image_bytes: bytes):
    interpreter = tflite_interpreter
    if interpreter is None:
        raise RuntimeError("TFLite interpreter not available.")
    input_details = interpreter.get_input_details()
    output_details = interpreter.get_output_details()
    target_size = disease_model_info.get("input_size", DISEASE_IMAGE_SIZE)
    tensor = preprocess_image_bytes(image_bytes, target_size)
    dtype = input_details[0]["dtype"]
    if np.issubdtype(dtype, np.integer):
        scale, zero_point = input_details[0].get("quantization", (1.0, 0))
        tensor = _quantize_tensor(tensor, scale, zero_point, dtype)
    else:
        tensor = tensor.astype(dtype)
    interpreter.resize_tensor_input(input_details[0]["index"], tensor.shape, strict=False)
    interpreter.allocate_tensors()
    interpreter.set_tensor(input_details[0]["index"], tensor)
    start = time.time()
    interpreter.invoke()
    output = interpreter.get_tensor(output_details[0]["index"])
    elapsed = time.time() - start
    preds = _normalize_predictions(output[0])
    source = _model_snapshot()
    source["dtype"] = str(dtype)
    source["inference_time"] = elapsed
    return preds, source

def _predict_with_keras(image_bytes: bytes):
    if disease_model is None:
        raise RuntimeError("Keras disease model not loaded.")
    target_size = disease_model_info.get("input_size", DISEASE_IMAGE_SIZE)
    tensor = preprocess_image_bytes(image_bytes, target_size)
    start = time.time()
    output = disease_model.predict(tensor, verbose=0)
    elapsed = time.time() - start
    source = _model_snapshot()
    source["dtype"] = "float32"
    source["inference_time"] = elapsed
    preds = _normalize_predictions(output[0])
    return preds, source

def _severity_from_confidence(confidence: float) -> str:
    if confidence >= 0.9:
        return "severe"
    if confidence >= 0.75:
        return "moderate"
    return "mild"

def _build_advice_text(guide: dict) -> str:
    advice_parts = []
    chem = guide.get("chemical_treatment") or []
    if chem:
        names = []
        for entry in chem:
            if isinstance(entry, dict):
                names.append(entry.get("name") or "")
            elif isinstance(entry, str):
                names.append(entry)
        names = [n for n in names if n]
        if names:
            advice_parts.append("Chemical: " + ", ".join(names))

    organic = guide.get("organic_treatment") or []
    if organic:
        if all(isinstance(o, str) for o in organic):
            advice_parts.append("Organic: " + ", ".join(organic))
        else:
            names = []
            for entry in organic:
                if isinstance(entry, dict):
                    names.append(entry.get("name") or "")
                elif isinstance(entry, str):
                    names.append(entry)
            names = [n for n in names if n]
            if names:
                advice_parts.append("Organic: " + ", ".join(names))

    if not advice_parts:
        safe_msg = guide.get("type") or guide.get("common_name") or "Monitor the field and isolate affected areas."
        advice_parts.append(safe_msg)
    return " | ".join(advice_parts)

def run_disease_inference(image_bytes: bytes):
    if DISEASE_LABELS is None or not DISEASE_LABELS:
        raise RuntimeError("Disease labels not available for inference.")
    if tflite_interpreter is not None:
        try:
            return _predict_with_tflite(image_bytes)
        except Exception:
            logging.exception("TFLite inference failed, falling back to Keras.")
    if disease_model is not None:
        return _predict_with_keras(image_bytes)
    raise RuntimeError("No disease model available for inference.")

def evaluate_disease_bytes(image_bytes: bytes, req_id: str = "local") -> dict:
    start = time.time()
    try:
        preds, source = run_disease_inference(image_bytes)
        elapsed = time.time() - start
        return build_disease_response(preds, source, req_id, elapsed)
    except Exception as exc:
        logging.exception(f"[{req_id}] evaluate_disease_bytes falling back to logic: {exc}")
        logic = logic_disease_from_bytes(image_bytes, req_id=req_id)
        logic["used_fallback"] = True
        logic.setdefault("model_used", "logic")
        if DEBUG_MODE:
            trace = logic.get("trace")
            logic["trace"] = f"{trace} | logic_fallback: {exc}" if trace else f"logic_fallback: {exc}"
        return logic


def build_disease_response(preds: np.ndarray, source: dict, req_id: str, inference_time: float):
    if not DISEASE_LABELS:
        raise RuntimeError("Disease labels missing from server.")
    if len(preds) != len(DISEASE_LABELS):
        raise ValueError(f"Model output length {len(preds)} does not match labels {len(DISEASE_LABELS)}.")

    sorted_idx = np.argsort(preds)[::-1][: min(len(preds), 3)]
    top_idx = int(sorted_idx[0])
    top_label = DISEASE_LABELS[top_idx]
    top_conf = float(preds[top_idx])

    severity = _severity_from_confidence(top_conf)
    guide = guide_for_label(top_label)
    description = guide.get("type") or guide.get("common_name") or "Plant health status"
    advice = _build_advice_text(guide)
    prevention = guide.get("prevention") or []
    prevention_list = prevention if isinstance(prevention, list) else [str(prevention)]
    top3 = [
        {"label": DISEASE_LABELS[idx], "confidence": round(float(preds[idx]), 4)}
        for idx in sorted_idx
    ]
    model_used = f"{source.get('backend')}_{source.get('variant')}" if source.get("backend") else "unknown"

    trace = None
    if DEBUG_MODE:
        trace = (
            f"req={req_id} model={model_used} path={source.get('path')} "
            f"dtype={source.get('dtype')} pix={source.get('input_size')} "
            f"inference_time={inference_time:.3f}s"
        )

    response = {
        # Required contract for Android client
        "disease": top_label,
        "confidence": round(top_conf, 4),
        "top3": top3,
        "advice": advice,
        "prevention": prevention_list,
        "used_fallback": False,
        # Additional rich details
        "status": "success",
        "severity": severity,
        "description": description,
        "cure": guide.get("chemical_treatment") or guide.get("organic_treatment") or [],
        "predictions": top3,
        "guide": guide,
        "model_used": model_used,
        "trace": trace,
        "timestamp": datetime.utcnow().isoformat() + "Z",
        "processing": {
            "input_size": source.get("input_size"),
            "request_id": req_id,
            "inference_time": inference_time,
        },
    }
    return response

@app.route("/api/predict_disease", methods=["POST"])
def predict_disease():
    start_time = time.time()
    req_id = datetime.utcnow().isoformat()
    image_bytes = None
    try:
        logging.info(f"[{req_id}] /api/predict_disease from {request.remote_addr}")
        image_bytes = _load_image_bytes()
        if len(image_bytes) > 5 * 1024 * 1024:
            return disease_error_response("Image too large", "Limit image size to under 5MB.", 400)

        if tflite_interpreter is None and disease_model is None:
            logging.warning(f"[{req_id}] Disease model unavailable - using logic fallback")
            fallback = logic_disease_from_bytes(image_bytes, req_id=req_id)
            fallback["used_fallback"] = True
            return jsonify(fallback)

        response = evaluate_disease_bytes(image_bytes, req_id=req_id)
        elapsed = time.time() - start_time
        logging.info(
            f"[{req_id}] /api/predict_disease processed in {elapsed:.3f}s "
            f"- label={response.get('disease')} conf={response.get('confidence'):.3f} "
            f"model={response.get('model_used')}"
        )
        return jsonify(response)
    except ValueError as ve:
        logging.warning(f"[{req_id}] Bad request: {ve}")
        return disease_error_response(str(ve), "Provide a valid image file or base64.", 400)
    except Exception as e:
        tb = traceback.format_exc()
        logging.exception(f"[{req_id}] predict_disease exception: {e}")
        if image_bytes:
            logic = logic_disease_from_bytes(image_bytes, req_id=req_id)
            logic["used_fallback"] = True
            logic_trace = f"inference_error: {str(e)}"
            logic["trace"] = logic.get("trace") or logic_trace
            return jsonify(logic)
        return disease_error_response(
            "Server error while processing image.",
            "Try again with a clearer image.",
            500,
            trace=tb if DEBUG_MODE else None,
        )

# Backward-compatible route name
@app.route("/api/detect_disease", methods=["POST"])
def detect_disease():
    return predict_disease()

crop_encoders = None
crop_scaler = None
crop_feature_map = None

if not os.path.isfile(ENCODERS_PATH) or not os.path.isfile(SCALER_PATH) or not os.path.isfile(FEATURE_MAP_PATH):
    logging.warning("Preprocessing artifacts missing - run generate_crop_preprocessing.py", exc_info=False)
    print("[WARN] Preprocessing artifacts missing - run generate_crop_preprocessing.py first.", ENCODERS_PATH, SCALER_PATH, FEATURE_MAP_PATH)
else:
    try:
        crop_encoders = joblib.load(ENCODERS_PATH)
        crop_scaler = joblib.load(SCALER_PATH)
        with open(FEATURE_MAP_PATH, "r", encoding="utf-8") as f:
            crop_feature_map = json.load(f)
        print("[INFO] Loaded crop preprocessing artifacts.")
    except Exception as e:
        logging.exception("Failed to load preprocessing artifacts")
        print("[ERROR] Failed to load preprocessing artifacts:", e)
        crop_encoders = None
        crop_scaler = None
        crop_feature_map = None

IDEALS_PATH = os.getenv("AGRI_CROP_IDEALS_PATH", os.path.join(os.path.dirname(__file__), "crop_ideals.json"))
crop_ideals = {}
try:
    if os.path.isfile(IDEALS_PATH):
        with open(IDEALS_PATH, "r", encoding="utf-8") as f:
            crop_ideals = json.load(f)
        print("[INFO] Loaded crop ideals from", IDEALS_PATH)
    else:
        print("[WARN] crop_ideals.json not found at", IDEALS_PATH, "- using embedded default fallbacks if available.")
except Exception as e:
    logging.exception("Failed to load crop_ideals.json")
    print("[WARN] Failed to load crop_ideals.json:", e)
    crop_ideals = {}

if not crop_ideals:
    crop_ideals = {
      "Rice": {"pH":[5.5,6.5],"N":[40,80],"P":[15,30],"K":[80,150],"organic_matter":[1.5,4.0],"moisture":[30,60]},
      "Wheat": {"pH":[6.0,7.5],"N":[50,100],"P":[20,35],"K":[80,140],"organic_matter":[1.5,3.5],"moisture":[20,45]},
      "Maize": {"pH":[5.8,7.0],"N":[60,120],"P":[18,40],"K":[100,200],"organic_matter":[1.5,4.0],"moisture":[25,55]},
      "Potato": {"pH":[5.0,6.5],"N":[80,160],"P":[30,50],"K":[150,300],"organic_matter":[2.0,5.0],"moisture":[20,60]},
      "Default": {"pH":[5.5,7.0],"N":[40,100],"P":[15,40],"K":[80,180],"organic_matter":[1.5,4.0],"moisture":[25,55]}
    }
    print("[INFO] Using embedded fallback crop_ideals for a few crops (add crop_ideals.json for full list).")

def agronomic_score_for_crop(crop_name, soil_map):
    """
    Returns tuple (score_0_1, breakdown_list, improvements_list)
    score_0_1: 0.0..1.0 agronomic suitability where 1.0 means ideal
    breakdown_list: list of dicts with per-feature info
    improvements_list: list of human friendly suggestions
    """
    crop_key = crop_name if crop_name in crop_ideals else ("Default" if "Default" in crop_ideals else None)
    if crop_key is None:
        # if no ideals defined, return neutral score
        return 0.5, [], ["No crop ideal data available on server."]
    ideals = crop_ideals[crop_key]
    # features we evaluate
    features = [
        ("pH", "pH"), ("N", "N"), ("P", "P"), ("K", "K"),
        ("organic_matter", "organic_matter"), ("moisture", "moisture")
    ]
    per = []
    total = 0.0
    weights = {"pH": 1.4, "N": 1.0, "P": 0.9, "K": 0.9, "organic_matter": 1.0, "moisture": 0.8}
    max_possible = sum(weights.values())
    improvements = []

    for key, payload_key in features:
        ideal = ideals.get(key if key in ideals else payload_key)
        raw_val = soil_map.get(payload_key) if isinstance(soil_map, dict) else None
        try:
            val = float(raw_val) if raw_val is not None else None
        except:
            val = None

        w = weights.get(payload_key, 1.0)
        if val is None or ideal is None:
            score = 0.5
            per.append({"feature": payload_key, "value": raw_val, "status": "unknown", "score": score})
            total += score * w
            continue

        lo, hi = ideal[0], ideal[1]
        if lo <= val <= hi:
            score = 1.0
            status = "ideal"
        else:
            # decreasing score the further from the nearest bound
            if val < lo:
                diff = lo - val
            else:
                diff = val - hi
            # fuzz factor: convert to score in (0.0..0.9)
            denom = max(abs(lo), abs(hi), 1.0)
            score = max(0.0, 1.0 - min(1.0, diff / (denom * 0.5)))  # conservative scaling
            status = "low" if val < lo else "high"
            # suggestion
            if payload_key == "pH":
                if val < lo:
                    improvements.append(f"pH is low ({val}). Apply lime as recommended to raise pH toward {lo}-{hi}.")
                else:
                    improvements.append(f"pH is high ({val}). Consider gypsum or acidifying amendments if recommended.")
            elif payload_key in ["N","P","K"]:
                if val < lo:
                    improvements.append(f"{payload_key} is low ({val}). Consider recommended fertilizer (increase {payload_key}).")
                else:
                    improvements.append(f"{payload_key} is high ({val}). Avoid excess application; follow soil-specific guidelines.")
            elif payload_key == "organic_matter":
                if val < lo:
                    improvements.append("Organic matter is low. Add compost/FYM to improve soil health.")
            elif payload_key == "moisture":
                if val < lo:
                    improvements.append("Soil moisture low. Irrigate or mulch to conserve moisture.")
                else:
                    improvements.append("Soil moisture high; avoid waterlogging and ensure drainage.")

        per.append({"feature": payload_key, "value": val, "status": status, "score": round(float(score), 3)})
        total += score * w

    # normalize
    overall = total / max_possible if max_possible > 0 else 0.5
    return float(overall), per, improvements

@app.route("/api/predict_crop", methods=["POST"])
def predict_crop():
    start_time = time.time()
    request_id = datetime.utcnow().isoformat()
    logging.info(f"[{request_id}] Received request at /api/predict_crop from {request.remote_addr}")
    try:
        payload = request.get_json(silent=True)
        if not isinstance(payload, dict) or not payload:
            return error_response("Empty or invalid JSON body", "Send JSON payload with soil and optional data fields.", 400, trace="No JSON parsed from body")

        logging.info(f"[{request_id}] /api/predict_crop incoming: {payload}")

        if crop_model is None or crop_encoders is None or crop_scaler is None or crop_feature_map is None:
            logging.warning(f"[{request_id}] Crop model/preprocessing unavailable - using logic fallback.")
            logic_resp = logic_crop_fallback(payload, req_id=request_id)
            return jsonify(logic_resp)

        # support both legacy keys and flattened payloads
        soil = payload.get("soil") or payload.get("soil_data") or {}
        if not isinstance(soil, dict):
            soil = {}
        if not soil:
            # allow flat inputs like {"nitrogen":10,"ph":6.5,"moisture":20}
            soil = {
                "pH": payload.get("pH") or payload.get("ph"),
                "moisture": payload.get("moisture"),
                "N": payload.get("N") or payload.get("nitrogen"),
                "P": payload.get("P") or payload.get("phosphorus"),
                "K": payload.get("K") or payload.get("potassium"),
                "organic_matter": payload.get("organic_matter") or payload.get("organicMatter")
            }
            soil = {k: v for k, v in soil.items() if v is not None}

        data = payload.get("data") or payload

        def _safe_float(v, default=None):
            try:
                return float(v)
            except Exception:
                return default

        # Build raw row vector following training column order
        feature_order = crop_feature_map.get("ordered_columns")
        cat_cols = set(crop_feature_map.get("categorical", []))
        defaults = crop_feature_map.get("defaults", {})
        unknown_token = crop_feature_map.get("unknown_token", "Unknown")

        if not feature_order:
            logging.warning(f"[{request_id}] Feature map missing ordered_columns; using logic fallback.")
            logic_resp = logic_crop_fallback(payload, req_id=request_id)
            logic_resp["engine_used"] = "logic_missing_feature_map"
            return jsonify(logic_resp)

        gps = payload.get("gps_coordinates") or payload.get("gps")
        if isinstance(gps, dict):
            gps = [gps.get("lat"), gps.get("lon")]

        row_vals = []

        def numeric_value(col_name):
            if col_name == "Latitude":
                return (gps[0] if isinstance(gps, (list, tuple)) and len(gps) == 2 else data.get("latitude") or data.get("lat"))
            if col_name == "Longitude":
                return (gps[1] if isinstance(gps, (list, tuple)) and len(gps) == 2 else data.get("longitude") or data.get("lon"))
            if col_name == "Soil pH":
                return soil.get("pH", soil.get("ph", data.get("ph")))
            if col_name == "Soil Moisture (%)":
                return soil.get("moisture", soil.get("Soil Moisture (%)", data.get("soil_moisture")))
            if col_name == "Water Table Depth (m)":
                return data.get("water_table_depth") or soil.get("water_table_depth")
            if col_name == "NPK (N)":
                return (soil.get("NPK", {}) or {}).get("N") or soil.get("N") or data.get("N") or data.get("nitrogen")
            if col_name == "NPK (P)":
                return (soil.get("NPK", {}) or {}).get("P") or soil.get("P") or data.get("P") or data.get("phosphorus")
            if col_name == "NPK (K)":
                return (soil.get("NPK", {}) or {}).get("K") or soil.get("K") or data.get("K") or data.get("potassium")
            if col_name == "Organic Matter (%)":
                return soil.get("organic_matter", soil.get("Organic Matter (%)", data.get("organic_matter")))
            if col_name == "Temperature (\u00b0C)":
                return data.get("temperature_c") or data.get("temperature") or soil.get("temperature")
            if col_name == "Rainfall (mm)":
                return data.get("rainfall_mm") or data.get("rainfall") or soil.get("rainfall")
            if col_name == "Humidity (%)":
                return data.get("humidity", soil.get("humidity"))
            if col_name == "Wind Speed (km/h)":
                return data.get("wind_speed_kmh") or data.get("wind_speed") or soil.get("wind_speed_kmh")
            if col_name == "Farm Size (acres)":
                return data.get("farm_size_acres") or data.get("farm_size")
            if col_name == "Historical Yield (kg/ha)":
                return data.get("historical_yield") or data.get("yield")
            if col_name == "Suitability Score":
                return data.get("suitability_score")
            if col_name == "Irrigation Frequency (per week)":
                return data.get("irrigation_frequency_per_week") or data.get("irrigation_frequency")
            return None

        def categorical_value(col_name):
            if col_name == "Soil Texture":
                return data.get("soil_texture", soil.get("soil_texture"))
            if col_name == "Irrigation Type":
                return data.get("irrigation_type", soil.get("irrigation_type"))
            if col_name == "Disease Prediction":
                return data.get("disease_prediction") or payload.get("disease_prediction")
            if col_name == "Roadmap Step 1":
                return data.get("roadmap_step_1")
            if col_name == "Roadmap Step 2":
                return data.get("roadmap_step_2")
            if col_name == "Roadmap Step 3":
                return data.get("roadmap_step_3")
            return None

        try:
            for col in feature_order:
                if col in cat_cols:
                    raw_cat = categorical_value(col)
                    sval = str(raw_cat) if raw_cat not in [None, ""] else unknown_token
                    le = crop_encoders.get(col)
                    if le is None:
                        encoded = 0
                    else:
                        try:
                            encoded = int(le.transform([sval])[0])
                        except Exception:
                            try:
                                encoded = int(le.transform([unknown_token])[0])
                            except Exception:
                                encoded = 0
                    row_vals.append(encoded)
                else:
                    val = numeric_value(col)
                    fallback = defaults.get(col, 0.0)
                    row_vals.append(_safe_float(val, fallback))
        except Exception:
            tb = traceback.format_exc()
            logging.exception("Failed to assemble feature vector")
            return error_response("Invalid input values", "Ensure numeric fields are valid numbers.", 400, trace=tb)

        expected_len = getattr(crop_model, "n_features_in_", None) or len(row_vals)
        if len(row_vals) != expected_len:
            logging.warning(f"[{request_id}] Feature length mismatch: built={len(row_vals)} expected={expected_len}. Padding/trimming with defaults.")
            if len(row_vals) < expected_len:
                # pad with mean defaults or zeros
                pad_count = expected_len - len(row_vals)
                row_vals.extend([0.0] * pad_count)
            else:
                row_vals = row_vals[:expected_len]

        logging.info(f"[{request_id}] feature_vector={row_vals}")

        # Convert to numpy and scale using crop_scaler
        X = np.array(row_vals, dtype=float).reshape(1, -1)
        try:
            X_scaled = crop_scaler.transform(X)
        except Exception:
            tb = traceback.format_exc()
            logging.exception("Scaling failed for crop prediction request")
            return error_response("Failed to scale input features", "Ensure scaler artifact matches model training columns.", 500, trace=tb)

        try:
            predicted = crop_model.predict(X_scaled)
        except Exception:
            tb = traceback.format_exc()
            logging.exception("Model prediction failed")
            return error_response("Prediction failed on server", "Model could not process the provided features.", 500, trace=tb)
        if hasattr(predicted, "__len__"):
            recommended = str(predicted[0])
        else:
            recommended = str(predicted)

        model_confidence = None
        top_k = None
        if hasattr(crop_model, "predict_proba"):
            try:
                proba = crop_model.predict_proba(X_scaled)[0]
                classes = list(getattr(crop_model, "classes_", []))
                if len(classes) == len(proba):
                    top_idx = np.argsort(proba)[::-1][:3]
                    top_k = [{"crop": classes[i], "confidence": float(proba[i])} for i in top_idx]
                    # find recommended index
                    if recommended in classes:
                        rec_idx = classes.index(recommended)
                        model_confidence = float(proba[rec_idx])
                    else:
                        model_confidence = float(proba[top_idx[0]])
            except Exception:
                model_confidence = None


        soil_map = {
            "pH": _safe_float(soil.get("pH", soil.get("ph", None)), None),
            "moisture": _safe_float(soil.get("moisture", None), None),
            "N": _safe_float(soil.get("N", None), None),
            "P": _safe_float(soil.get("P", None), None),
            "K": _safe_float(soil.get("K", None), None),
            "organic_matter": _safe_float(soil.get("organic_matter", None), None)
        }

        agr_score, agr_breakdown, improvements = agronomic_score_for_crop(recommended, soil_map)  # 0..1

        # Compose SCSI
        # Weighted formula: 60% model confidence (if available) + 40% agronomic suitability
        if model_confidence is None:
            # fallback: rely more on agronomic score
            scsi_score = 0.6 * agr_score + 0.4 * 0.5
        else:
            scsi_score = 0.6 * float(model_confidence) + 0.4 * float(agr_score)

        scsi_percent = int(round(max(0.0, min(1.0, scsi_score)) * 100))

        # human readable interpretation
        if scsi_percent >= 85:
            scsi_text = "Excellent match - high probability of success."
        elif scsi_percent >= 70:
            scsi_text = "Good match - consider small soil improvements."
        elif scsi_percent >= 50:
            scsi_text = "Moderate match - follow the improvement suggestions."
        else:
            scsi_text = "Low match - consider a different crop or make major improvements."

        elapsed = time.time() - start_time
        logging.info(f"[{request_id}] /api/predict_crop features={row_vals} -> recommended={recommended} scsi={scsi_percent}")
        logging.info(f"[{request_id}] /api/predict_crop processed in {elapsed:.3f}s")
        return jsonify({
            "status":"success",
            "recommended_crop": str(recommended),
            "top_k": top_k,
            "model_confidence": model_confidence,
            "scsi": scsi_percent,
            "scsi_text": scsi_text,
            "suitability_breakdown": agr_breakdown,
            "recommended_improvements": improvements,
            "engine_used": "model",
            "input_used": {"raw_features": row_vals, "processing_time_sec": elapsed, "request_id": request_id}
        })

    except Exception as e:
        tb = traceback.format_exc()
        logging.exception(f"predict_crop failed: {e}")
        try:
            payload = request.get_json(silent=True) or {}
            fallback = logic_crop_fallback(payload, req_id=request_id)
            fallback["engine_used"] = "logic_error_fallback"
            return jsonify(fallback)
        except Exception:
            return error_response("Unexpected server error", "Server encountered an error processing your request. Try again later.", 500, trace=tb)


@app.route("/api/generate_roadmap", methods=["POST"])
@app.route("/api/generate_roadmap_ai", methods=["POST"])
def generate_roadmap():
    try:
        payload = request.get_json(silent=True) or {}
        result = roadmap_service.generate(payload)
        return jsonify(result)
    except ValidationError as ve:
        return error_response(str(ve), "Provide crop, start_date, and gps_coordinates as JSON.", 400)
    except Exception as exc:
        logging.exception("generate_roadmap failed")
        return error_response("Generation failed", "Server error while generating roadmap.", 500, trace=str(exc))

@app.route("/api/get_roadmap", methods=["GET", "POST"])
def get_roadmap():
    return error_response("Not implemented on this service", "Use the roadmap service with Firestore for persistence.", 501)


# Backward-compatible alias for older clients
@app.route("/predict", methods=["POST"])
def predict_crop_alias():
    return predict_crop()

@app.route("/api/predict_irrigation", methods=["POST"])
def predict_irrigation():
    """Rule-based irrigation recommendation that can run offline-friendly in <3s."""
    request_id = f"irr-{int(time.time() * 1000)}"
    start_time = time.time()
    try:
        payload = request.get_json(force=True) or {}
        logging.info(f"[{request_id}] /api/predict_irrigation incoming={payload}")

        soil_moisture = _safe_float(payload.get("soil_moisture"), None)
        crop = (payload.get("crop") or payload.get("crop_name") or "Generic").strip() or "Generic"
        location = payload.get("location") or payload.get("gps_coordinates") or [23.8103, 90.4125]
        recent_rain = _safe_float(payload.get("recent_rain_mm"), 0.0) or 0.0
        field_area_ha = _safe_float(payload.get("field_area_ha"), None)
        crop_stage = payload.get("crop_stage") or "mid"

        if soil_moisture is None:
            return error_response("Missing soil_moisture", "Provide soil_moisture as a number.", 400)
        if not isinstance(location, (list, tuple)) or len(location) < 2:
            return error_response("Missing location", "Provide location as [lat, lon].", 400)

        try:
            lat, lon = float(location[0]), float(location[1])
        except Exception:
            return error_response("Invalid location", "Lat/Lon must be numeric.", 400)

        # Pull very short forecast (precip only)
        forecast = cached_weather_fetch(f"irr_{lat}_{lon}", lambda: _fetch_short_forecast(lat, lon))
        rain_tomorrow = forecast.get("rain_tomorrow") or 0.0
        rain_next_3d = forecast.get("rain_next_3d") or 0.0

        threshold = _water_threshold(crop)
        # Slightly raise threshold for sensitive early-stage crops
        if str(crop_stage).lower().startswith("early"):
            threshold += 5.0

        recommendation = "schedule"
        reason = "forecast_based"
        next_date = datetime.utcnow().date()
        suggested_liters = _estimate_liters(field_area_ha, crop)
        confidence = 0.78

        # 1) Immediate irrigation if moisture critically low
        if soil_moisture < threshold:
            recommendation = "irrigate_today"
            reason = "soil_moisture_low"
            next_date = datetime.utcnow().date()
            confidence = 0.9
        # 2) Delay if rain is imminent
        elif rain_tomorrow >= 5.0:
            recommendation = "delay"
            reason = "rain_expected"
            next_date = (datetime.utcnow() + timedelta(days=1)).date()
            suggested_liters = 0
            confidence = 0.82
        else:
            # 3) Schedule based on simple depletion minus expected rain
            depletion_per_day = 3.0 if threshold >= 60 else 2.0
            effective_moisture = soil_moisture + min(rain_next_3d * 0.6, 12.0)
            days_until_threshold = max(1, int((effective_moisture - threshold) / depletion_per_day))
            next_date = (datetime.utcnow() + timedelta(days=days_until_threshold)).date()
            recommendation = "schedule"
            reason = "evapotranspiration_estimate"
            confidence = 0.76

        elapsed = time.time() - start_time
        logging.info(f"[{request_id}] /api/predict_irrigation result={recommendation} next={next_date} rain_tmr={rain_tomorrow} elapsed={elapsed:.3f}s")

        return jsonify({
            "status": "success",
            "recommendation": recommendation,
            "next_irrigation_date": next_date.isoformat(),
            "reason": reason,
            "suggested_volume_liters": suggested_liters,
            "confidence": confidence,
            "forecast": {"rain_next_3d": rain_next_3d, "rain_tomorrow": rain_tomorrow},
            "inputs": {
                "soil_moisture": soil_moisture,
                "crop": crop,
                "field_area_ha": field_area_ha,
                "recent_rain_mm": recent_rain,
                "location": [lat, lon],
                "crop_stage": crop_stage
            }
        })
    except Exception as exc:
        tb = traceback.format_exc()
        logging.exception(f"[{request_id}] predict_irrigation failed: {exc}")
        return error_response("Prediction failed", "Unable to compute irrigation recommendation right now.", 500, trace=tb)

if __name__ == "__main__":
    print("[INFO] Starting AI microservice on port 5002.")
    app.run(host="127.0.0.1", port=5002, debug=True)
