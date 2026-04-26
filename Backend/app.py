import os
from flask import Flask, request, jsonify
import joblib
import json
import firebase_admin
from firebase_admin import credentials, firestore
import requests
import pandas as pd
import numpy as np
from dotenv import load_dotenv
from datetime import datetime
import time
import logging
import traceback
from google.cloud import firestore as gcf
from flask_cors import CORS
from pathlib import Path

load_dotenv()

PROJECT_ROOT = Path(os.getenv("AGRI_PROJECT_ROOT", Path(__file__).resolve().parent.parent)).resolve()
BASE_DIR = Path(__file__).resolve().parent
ROOT_DIR = PROJECT_ROOT

app = Flask(__name__)
CORS(app)

logging.basicConfig(
    filename="server.log",
    level=logging.INFO,
    format="%(asctime)s - %(levelname)s - %(message)s"
)

weather_cache = {}
CACHE_DURATION = 3600

MODEL_ROOT = PROJECT_ROOT / "AI Models" / "Crop Recommendation Model"
MODEL_PATH = str(Path(os.getenv("CROP_MODEL_PATH", MODEL_ROOT / "crop_prediction_rf_model.joblib")).resolve())
SCALER_PATH = str(Path(os.getenv("CROP_SCALER_PATH", BASE_DIR / "crop_scaler.joblib")).resolve())
ENCODERS_PATH = str(Path(os.getenv("CROP_ENCODERS_PATH", BASE_DIR / "crop_label_encoders.joblib")).resolve())
FEATURE_MAP_PATH = str(Path(os.getenv("CROP_FEATURE_MAP", BASE_DIR / "crop_feature_map.json")).resolve())

crop_model = None
crop_scaler = None
crop_encoders = None
crop_feature_map = None
LOGIC_CROP_DATASET = str(PROJECT_ROOT / "crop_prediction_dataset.csv")
logic_crop_df = None

def error_response(reason, suggestion="Please try again.", code=400):
    logging.error(f"{reason} | {suggestion}")
    return jsonify({
        "status": "error",
        "error": str(reason),
        "reason": str(reason),
        "suggestion": suggestion,
        "code": code
    }), code

def cached_weather(lat, lon):
    key = f"{lat}_{lon}"
    now = time.time()

    if key in weather_cache:
        entry = weather_cache[key]
        if now - entry["time"] < CACHE_DURATION:
            logging.info(f"Weather cache hit for {key}")
            return entry["data"]

    logging.info(f"Weather cache miss for {key}")
    try:
        data = get_weather_data((lat, lon))
    except Exception as exc:
        logging.warning(f"Weather fetch failed for {key}: {exc}")
        data = {}
    weather_cache[key] = {"time": now, "data": data}
    return data


def logic_crop_fallback(payload: dict) -> dict:
    global logic_crop_df
    if logic_crop_df is None:
        try:
            logic_crop_df = pd.read_csv(LOGIC_CROP_DATASET)
            logging.info(f"Loaded logic crop dataset rows={len(logic_crop_df)}")
        except Exception:
            logging.exception("Failed to load logic crop dataset")
            logic_crop_df = None

    soil_data = payload.get('soil_data') or payload.get('soil') or {}
    ph = float(soil_data.get('pH') or soil_data.get('ph') or 6.5)
    moisture = float(soil_data.get('moisture') or 35.0)

    if logic_crop_df is None:
        return {
            'status': 'success',
            'recommended_crop': 'Rice',
            'top_k': [{'crop': 'Rice', 'confidence': 0.55}, {'crop': 'Wheat', 'confidence': 0.35}],
            'scsi': 68,
            'scsi_text': 'Logic fallback (no model available)',
            'recommended_improvements': []
        }

    def find_col(keyword):
        for c in logic_crop_df.columns:
            if keyword.lower() in c.lower():
                return c
        return None

    ph_col = find_col("Soil pH")
    moisture_col = find_col("Soil Moisture")
    rec_cols = [find_col("Recommended Crop 1"), find_col("Recommended Crop 2"), find_col("Recommended Crop 3")]

    df = logic_crop_df.copy()
    if ph_col and moisture_col:
        df["logic_score"] = abs(df[ph_col].astype(float) - ph) + abs(df[moisture_col].astype(float) - moisture) / 10.0
    else:
        df["logic_score"] = 1.0

    top = df.nsmallest(30, "logic_score")
    score_map = {}
    for _, row in top.iterrows():
        for idx, col in enumerate(rec_cols):
            if not col:
                continue
            crop = str(row[col])
            if not crop or crop.lower() == "nan":
                continue
            weight = 1.0 if idx == 0 else 0.65 if idx == 1 else 0.45
            score_map[crop] = score_map.get(crop, 0.0) + weight

    ranked = sorted(score_map.items(), key=lambda kv: kv[1], reverse=True)
    best_crop, best_score = (ranked[0] if ranked else ("Rice", 0.5))
    scsi = int(min(96, max(52, best_score * 20)))
    scsi_text = "Logic fallback recommendation based on dataset proximity."
    top_k = [{'crop': c, 'confidence': float(s)} for c, s in ranked[:3]]

    return {
        'status': 'success',
        'recommended_crop': best_crop,
        'top_k': top_k,
        'model_confidence': None,
        'scsi': scsi,
        'scsi_text': scsi_text,
        'recommended_improvements': [],
        'engine_used': 'logic'
    }


def extract_weather_snapshot(weather_data):
    """Normalize weather block into lightweight fields used by the crop model."""
    snapshot = {}
    try:
        main = weather_data.get("main", {}) if isinstance(weather_data, dict) else {}
        rain_block = weather_data.get("rain", {}) if isinstance(weather_data, dict) else {}
        snow_block = weather_data.get("snow", {}) if isinstance(weather_data, dict) else {}

        snapshot["temperature_c"] = main.get("temp")
        snapshot["humidity"] = main.get("humidity")
        snapshot["rainfall_mm"] = rain_block.get("1h") or rain_block.get("3h") or snow_block.get("1h") or snow_block.get("3h") or 0.0
        snapshot["wind_speed_kmh"] = weather_data.get("wind", {}).get("speed") if isinstance(weather_data, dict) else None
    except Exception:
        logging.exception("Failed to extract weather snapshot")
    return snapshot


def build_feature_row(payload, soil_data, gps_coordinates, weather_snapshot):
    """Construct feature vector in the exact order the joblib model expects."""
    if not crop_feature_map:
        return None, "Feature map missing"

    feature_order = crop_feature_map.get("ordered_columns") or []
    cat_cols = set(crop_feature_map.get("categorical", []))
    defaults = crop_feature_map.get("defaults", {})
    unknown_token = crop_feature_map.get("unknown_token", "Unknown")

    row_vals = []
    gps = gps_coordinates if isinstance(gps_coordinates, (list, tuple)) else None

    def numeric_value(col_name):
        if col_name == "Latitude":
            return gps[0] if gps and len(gps) == 2 else payload.get("latitude") or payload.get("lat")
        if col_name == "Longitude":
            return gps[1] if gps and len(gps) == 2 else payload.get("longitude") or payload.get("lon")
        if col_name == "Soil pH":
            return soil_data.get("pH") or soil_data.get("ph")
        if col_name == "Soil Moisture (%)":
            return soil_data.get("moisture") or soil_data.get("Soil Moisture (%)")
        if col_name == "Water Table Depth (m)":
            return payload.get("water_table_depth") or soil_data.get("water_table_depth")
        if col_name == "NPK (N)":
            return (soil_data.get("NPK", {}) or {}).get("N") or soil_data.get("N") or payload.get("N")
        if col_name == "NPK (P)":
            return (soil_data.get("NPK", {}) or {}).get("P") or soil_data.get("P") or payload.get("P")
        if col_name == "NPK (K)":
            return (soil_data.get("NPK", {}) or {}).get("K") or soil_data.get("K") or payload.get("K")
        if col_name == "Organic Matter (%)":
            return soil_data.get("organic_matter") or soil_data.get("Organic Matter (%)")
        if col_name == "Temperature (\u00b0C)":
            return payload.get("temperature_c") or soil_data.get("temperature") or weather_snapshot.get("temperature_c")
        if col_name == "Rainfall (mm)":
            return payload.get("rainfall_mm") or soil_data.get("rainfall") or weather_snapshot.get("rainfall_mm")
        if col_name == "Humidity (%)":
            return payload.get("humidity") or soil_data.get("humidity") or weather_snapshot.get("humidity")
        if col_name == "Wind Speed (km/h)":
            return payload.get("wind_speed_kmh") or soil_data.get("wind_speed_kmh") or weather_snapshot.get("wind_speed_kmh")
        if col_name == "Farm Size (acres)":
            return payload.get("farm_size_acres") or payload.get("farm_size")
        if col_name == "Historical Yield (kg/ha)":
            return payload.get("historical_yield") or payload.get("yield")
        if col_name == "Suitability Score":
            return payload.get("suitability_score")
        if col_name == "Irrigation Frequency (per week)":
            return payload.get("irrigation_frequency_per_week") or payload.get("irrigation_frequency")
        return None

    def categorical_value(col_name):
        if col_name == "Soil Texture":
            return payload.get("soil_texture") or soil_data.get("soil_texture")
        if col_name == "Irrigation Type":
            return payload.get("irrigation_type") or soil_data.get("irrigation_type")
        if col_name == "Disease Prediction":
            return payload.get("disease_prediction")
        if col_name == "Roadmap Step 1":
            return payload.get("roadmap_step_1")
        if col_name == "Roadmap Step 2":
            return payload.get("roadmap_step_2")
        if col_name == "Roadmap Step 3":
            return payload.get("roadmap_step_3")
        return None

    try:
        for col in feature_order:
            if col in cat_cols:
                raw_cat = categorical_value(col)
                sval = str(raw_cat) if raw_cat not in [None, ""] else unknown_token
                le = crop_encoders.get(col) if isinstance(crop_encoders, dict) else None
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
                try:
                    row_vals.append(float(val))
                except Exception:
                    row_vals.append(float(defaults.get(col, 0.0)))
    except Exception:
        logging.exception("Failed to assemble feature vector for crop model")
        return None, "Invalid input values"

    expected_len = getattr(crop_model, "n_features_in_", None) or len(feature_order)
    if len(row_vals) < expected_len:
        row_vals.extend([0.0] * (expected_len - len(row_vals)))
    elif len(row_vals) > expected_len:
        row_vals = row_vals[:expected_len]

    return row_vals, None

firebase_initialized = False
try:
    FIREBASE_SA = os.getenv("FIREBASE_SA_PATH") or r"C:\Users\GIGABYTE\OneDrive\Desktop\AgriAIGuide\Backend\agriguide-ai-firebase-adminsdk-fbsvc-c81be0e4df.json"
    if os.path.exists(FIREBASE_SA):
        cred = credentials.Certificate(FIREBASE_SA)
        if not firebase_admin._apps:
            firebase_admin.initialize_app(cred)
        db = firestore.client()
        firebase_initialized = True
        logging.info("Firebase initialized")
    else:
        db = None
        logging.warning("Firebase service account file not found; Firestore disabled for this run.")
except Exception:
    db = None
    logging.exception("Failed to initialize Firebase; Firestore disabled.")

def _safe_load_joblib(path, label):
    try:
        if os.path.exists(path):
            obj = joblib.load(path)
            logging.info(f"Loaded {label} from {path}")
            return obj
        logging.warning(f"{label} not found at {path}")
    except Exception:
        logging.exception(f"Failed to load {label} from {path}")
    return None

crop_model = _safe_load_joblib(MODEL_PATH, "crop model")
crop_scaler = _safe_load_joblib(SCALER_PATH, "crop scaler")
crop_encoders = _safe_load_joblib(ENCODERS_PATH, "crop label encoders")

try:
    if os.path.exists(FEATURE_MAP_PATH):
        with open(FEATURE_MAP_PATH, "r", encoding="utf-8") as f:
            crop_feature_map = json.load(f)
            logging.info("Loaded crop feature map")
    else:
        logging.warning(f"Crop feature map not found at {FEATURE_MAP_PATH}")
except Exception:
    logging.exception("Failed to load crop feature map")
    crop_feature_map = None

weather_api_key = os.getenv('OPENWEATHERMAP_API_KEY', '')
WEATHER_TIMEOUT = float(os.getenv("CROP_WEATHER_TIMEOUT", "3.0"))

@app.route('/predict', methods=['POST'])
def predict_crop():
    logging.info("POST /predict")
    try:
        data = request.get_json(force=True) or {}
        if crop_model is None or crop_feature_map is None or crop_scaler is None or crop_encoders is None:
            logging.warning("Model/preprocess missing - using logic fallback")
            logic = logic_crop_fallback(data)
            return jsonify(logic)
        soil_data = data.get('soil_data') or data.get('soil') or {}
        gps_coordinates = data.get('gps_coordinates') or data.get('gps')

        logging.info(f"Payload received: soil_keys={list(soil_data.keys()) if hasattr(soil_data, 'keys') else soil_data} gps={gps_coordinates}")

        if not soil_data or gps_coordinates is None:
            logging.warning("Missing soil_data or gps_coordinates; serving logic fallback")
            logic = logic_crop_fallback(data)
            logic["engine_used"] = "logic_missing_fields"
            return jsonify(logic)

        try:
            lat, lon = float(gps_coordinates[0]), float(gps_coordinates[1])
            gps_coordinates = [lat, lon]
        except Exception:
            logging.warning("Invalid gps_coordinates provided; defaulting to Dhaka loopback coords")
            gps_coordinates = [23.8103, 90.4125]

        weather_data = cached_weather(lat, lon)
        weather_snapshot = extract_weather_snapshot(weather_data)

        merged_payload = {**data, **weather_snapshot}
        feature_row, err = build_feature_row(merged_payload, soil_data, gps_coordinates, weather_snapshot)
        if err:
            return error_response(err, "Ensure numeric fields are valid", 400)

        features_np = np.array(feature_row, dtype=float).reshape(1, -1)
        try:
            if crop_scaler is not None:
                features_np = crop_scaler.transform(features_np)
        except Exception:
            logging.exception("Scaling failed in /predict; proceeding without scaler")

        crop_prediction = crop_model.predict(features_np)
        predicted_crop = crop_prediction[0] if hasattr(crop_prediction, "__len__") else crop_prediction

        top_k = None
        model_confidence = None
        if hasattr(crop_model, "predict_proba"):
            try:
                proba = crop_model.predict_proba(features_np)[0]
                classes = list(getattr(crop_model, "classes_", []))
                if classes and len(classes) == len(proba):
                    order = list(np.argsort(proba)[::-1][:3])
                    top_k = [{"crop": str(classes[i]), "confidence": float(proba[i])} for i in order]
                    if str(predicted_crop) in classes:
                        model_confidence = float(proba[classes.index(str(predicted_crop))])
            except Exception:
                logging.exception("predict_proba failed; continuing without confidence")

        advice = give_soil_improvement_advice(soil_data)
        suitability_flag = check_crop_suitability(predicted_crop, soil_data)
        scsi = None
        scsi_text = None
        if suitability_flag is not None:
            scsi = 85 if suitability_flag else 55
            scsi_text = "Good match for current soil" if suitability_flag else "Soil needs improvements for this crop"
        improvements = advice.splitlines() if isinstance(advice, str) else []

        try:
            if db:
                store_in_firestore(data, predicted_crop, advice)
        except Exception:
            logging.exception("Failed to store to Firestore (non-fatal)")

        logging.info(f"Prediction result: {predicted_crop}")
        return jsonify({
            'status': 'success',
            'recommended_crop': str(predicted_crop),
            'predicted_crop': str(predicted_crop),
            'top_k': top_k,
            'model_confidence': model_confidence,
            'scsi': scsi,
            'scsi_text': scsi_text,
            'recommended_improvements': improvements,
            'advice': advice,
            'input_used': {
                'features': feature_row,
                'gps_coordinates': gps_coordinates,
                'weather': weather_snapshot
            },
            'timestamp': datetime.now().strftime('%Y-%m-%d %H:%M:%S')
        })

    except Exception as e:
        logging.exception("Error in /predict")
        try:
            logic = logic_crop_fallback(request.get_json(silent=True) or {})
            logic["engine_used"] = "logic_error_fallback"
            return jsonify(logic)
        except Exception:
            return error_response("Prediction failed", str(e), 500)

def get_weather_data(gps_coordinates):
    lat, lon = gps_coordinates
    try:
        if not weather_api_key:
            return {}

        url = f'https://api.openweathermap.org/data/2.5/weather'
        params = {
            "lat": lat,
            "lon": lon,
            "appid": weather_api_key,
            "units": "metric"
        }
        response = requests.get(url, params=params, timeout=WEATHER_TIMEOUT)
        response.raise_for_status()
        weather_info = response.json()

        if "main" not in weather_info:
            raise Exception("Weather data unavailable for the provided coordinates.")

        return weather_info

    except Exception as e:
        logging.exception("Weather fetch failed")
        raise Exception(f"Error processing weather data: {e}")

def preprocess_data(soil_data, weather_data):
    # safe retrieval with defaults
    temperature = float(weather_data.get('main', {}).get('temp', 25.0))
    humidity = float(weather_data.get('main', {}).get('humidity', 50.0))
    # Expect soil_data structure: includes NPK dict
    n_val = soil_data.get('NPK', {}).get('N') if soil_data.get('NPK') else soil_data.get('N') or 0.0
    return np.array([soil_data.get('pH', 6.5), soil_data.get('moisture', 40.0), n_val, temperature, humidity])

def check_crop_suitability(predicted_crop, soil_data):
    crop_conditions = {
        'Rice': {'pH': (5.5, 7.5), 'moisture': (50, 80), 'soil_texture': ['Clay', 'Loam'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Rice', 'Sugarcane']},
        'Orange': {'pH': (5.5, 7.5), 'moisture': (50, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Citrus', 'Legumes']},
        'Melon': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Melon', 'Legumes']},
        'Garlic': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Garlic', 'Onions']},
        'Mung beans': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Mung beans', 'Rice']},
        'Watermelon': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Watermelon', 'Cucumber']},
        'Onions': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Onions', 'Garlic']},
        'Eggplant': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Eggplant', 'Tomatoes']},
        'Black gram': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Black gram', 'Rice']},
        'Wheat': {'pH': (6.0, 7.0), 'moisture': (20, 50), 'soil_texture': ['Loam', 'Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Wheat', 'Legumes']},
        'Mustard': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loam', 'Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Mustard', 'Rice', 'Wheat']},
        'Cauliflower': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Cauliflower', 'Legumes']},
        'Jackfruit': {'pH': (5.5, 7.0), 'moisture': (50, 70), 'soil_texture': ['Loam', 'Clay'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Jackfruit', 'Sugarcane']},
        'Pumpkins': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Pumpkins', 'Legumes']},
        'Spinach': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Spinach', 'Legumes']},
        'Tobacco': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loamy'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Tobacco', 'Rice']},
        'Lychee': {'pH': (5.5, 7.0), 'moisture': (50, 70), 'soil_texture': ['Loamy'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Lychee', 'Sugarcane']},
        'Papaya': {'pH': (5.5, 6.5), 'moisture': (50, 70), 'soil_texture': ['Loam', 'Sandy Loam'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Papaya', 'Legumes']},
        'Jute': {'pH': (5.5, 7.0), 'moisture': (70, 90), 'soil_texture': ['Clay', 'Loam'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Rice', 'Sugarcane']},
        'Ginger': {'pH': (6.0, 7.5), 'moisture': (60, 80), 'soil_texture': ['Loam'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Ginger', 'Rice']},
        'Okra': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Okra', 'Tomatoes']},
        'Sunflower': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Sunflower', 'Wheat']},
        'Potatoes': {'pH': (5.5, 6.5), 'moisture': (40, 60), 'soil_texture': ['Loamy', 'Sandy Loam'], 'irrigation_type': 'Sprinkler', 'crop_rotation_history': ['Potatoes', 'Rice']},
        'Mango': {'pH': (5.5, 7.0), 'moisture': (60, 80), 'soil_texture': ['Loam'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Mango', 'Sugarcane']},
        'Cabbage': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Cabbage', 'Tomatoes']},
        'Chickpeas': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Chickpeas', 'Wheat']},
        'Pineapple': {'pH': (5.5, 6.5), 'moisture': (50, 70), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Pineapple', 'Rice']},
        'Coriander': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Coriander', 'Tomatoes']},
        'Sweet potatoes': {'pH': (5.5, 6.5), 'moisture': (40, 60), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Sweet potatoes', 'Rice']},
        'Barley': {'pH': (6.0, 7.0), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Barley', 'Legumes']},
        'Guava': {'pH': (5.5, 7.0), 'moisture': (50, 70), 'soil_texture': ['Loamy'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Guava', 'Sugarcane']},
        'Maize': {'pH': (5.5, 7.0), 'moisture': (40, 60), 'soil_texture': ['Loam', 'Clay Loam'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Maize', 'Rice']},
        'Tomatoes': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loamy'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Tomatoes', 'Legumes']},
        'Millet': {'pH': (5.5, 7.0), 'moisture': (30, 50), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Millet', 'Rice']},
        'Peas': {'pH': (6.0, 7.5), 'moisture': (40, 60), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Peas', 'Rice']},
        'Chili': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Chili', 'Wheat']},
        'Kidney beans': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Kidney beans', 'Legumes']},
        'Green beans': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loamy'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Green beans', 'Legumes']},
        'Banana': {'pH': (5.5, 7.0), 'moisture': (70, 90), 'soil_texture': ['Loam', 'Clay'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Banana', 'Sugarcane']},
        'Turmeric': {'pH': (6.0, 7.5), 'moisture': (60, 80), 'soil_texture': ['Loam'], 'irrigation_type': 'Flooded', 'crop_rotation_history': ['Turmeric', 'Rice']},
        'Lentils': {'pH': (6.0, 7.5), 'moisture': (30, 50), 'soil_texture': ['Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Lentils', 'Rice']},
        'Carrots': {'pH': (6.0, 7.0), 'moisture': (40, 60), 'soil_texture': ['Sandy Loam'], 'irrigation_type': 'Surface', 'crop_rotation_history': ['Carrots', 'Wheat']},
        'Cucumbers': {'pH': (6.0, 7.5), 'moisture': (50, 70), 'soil_texture': ['Loamy'], 'irrigation_type': 'Drip', 'crop_rotation_history': ['Cucumbers', 'Legumes']}
    }

    conditions = crop_conditions.get(predicted_crop)
    if not conditions:
        return False

    try:
        if not (conditions['pH'][0] <= soil_data.get('pH', 7.0) <= conditions['pH'][1]):
            return False
        if not (conditions['moisture'][0] <= soil_data.get('moisture', 50) <= conditions['moisture'][1]):
            return False
        if soil_data.get('soil_texture') not in conditions['soil_texture']:
            return False
        if soil_data.get('irrigation_type') != conditions['irrigation_type']:
            return False
        if soil_data.get('crop_rotation_history') not in conditions['crop_rotation_history']:
            return False
    except Exception:
        return False

    return True

def give_soil_improvement_advice(soil_data):
    advice = []

    if soil_data.get('pH', 7.0) < 5.5:
        advice.append("Soil is strongly acidic. Apply 2-3 tons of lime per hectare.")
    elif soil_data.get('pH', 7.0) > 7.5:
        advice.append("Soil is alkaline. Add organic matter.")

    n_val = soil_data.get('NPK', {}).get('N') if soil_data.get('NPK') else soil_data.get('N', 0)
    p_val = soil_data.get('NPK', {}).get('P') if soil_data.get('NPK') else soil_data.get('P', 0)
    k_val = soil_data.get('NPK', {}).get('K') if soil_data.get('NPK') else soil_data.get('K', 0)

    if n_val < 50:
        advice.append("Nitrogen low. Apply 100-150 kg/ha urea.")
    elif n_val > 200:
        advice.append("Excess nitrogen. Reduce urea application.")

    if p_val < 20:
        advice.append("Phosphorus low. Apply 50-60 kg/ha TSP.")
    elif p_val > 100:
        advice.append("High phosphorus. Avoid extra application.")

    if k_val < 100:
        advice.append("Potassium low. Apply 80-100 kg/ha MOP.")
    elif k_val > 300:
        advice.append("Potassium high. Reduce MOP application.")

    if soil_data.get('organic_matter', 3) < 2:
        advice.append("Organic matter low. Apply compost.")

    if soil_data.get('moisture', 50) < 20:
        advice.append("Low soil moisture. Irrigate immediately.")
    elif soil_data.get('moisture', 50) > 80:
        advice.append("High soil moisture. Improve drainage.")

    return "\n".join(advice) if advice else "Soil nutrient levels are adequate."

def store_in_firestore(data, predicted_crop, advice):
    if not db:
        logging.warning("Firestore not initialized; skipping store_in_firestore")
        return
    try:
        doc_ref = db.collection('crop_predictions').document()
        doc_data = {
            'soil_data': data.get('soil_data'),
            'gps_coordinates': data.get('gps_coordinates'),
            'predicted_crop': predicted_crop,
            'advice': advice,
            'createdAt': gcf.SERVER_TIMESTAMP,
            'docId': doc_ref.id
        }
        doc_ref.set(doc_data)
    except Exception:
        logging.exception("Failed to store prediction in Firestore")
        raise

def normalize_forecast(forecast):
    norm = {}
    for date, data in (forecast or {}).items():
        if "precip" in data:
            precip = data["precip"]
        elif "rain" in data:
            precip = data["rain"]
        else:
            precip = 0.0
        tmax = data.get("temp_max") or data.get("temperature_2m_max")
        tmin = data.get("temp_min") or data.get("temperature_2m_min")
        norm[date] = {
            "precip": float(precip),
            "temp_max": float(tmax) if tmax is not None else None,
            "temp_min": float(tmin) if tmin is not None else None
        }
    return norm

if __name__ == '__main__':
    # Bind to localhost for adb reverse during development.
    app.run(host="127.0.0.1", port=5000, debug=True)
