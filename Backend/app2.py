import os
import joblib
import requests
import json
from datetime import datetime, timedelta
from dateutil import parser
from flask import Flask, request, jsonify
import pandas as pd
import time
import logging
from pathlib import Path
import firebase_admin
from firebase_admin import credentials, firestore
from google.cloud import firestore as gcf
from flask_cors import CORS

PROJECT_ROOT = Path(os.getenv("AGRI_PROJECT_ROOT", Path(__file__).resolve().parent.parent)).resolve()
BASE_DIR = Path(__file__).resolve().parent
MODEL_PATH = str(Path(os.getenv("ROADMAP_MODEL_PATH", PROJECT_ROOT / "Backend" / "Roadmap_generator_Model.joblib")).resolve())
FIREBASE_SA_PATH = str(Path(os.getenv("FIREBASE_SA_PATH", BASE_DIR / "agriguide-ai-firebase-adminsdk-fbsvc-c81be0e4df.json")).resolve())
FIRESTORE_ENABLED = True
LOGIC_ROADMAP_DATASET = str(PROJECT_ROOT / "ai_roadmap.csv")

OPENWEATHER_API_KEY = os.getenv("OPENWEATHERMAP_API_KEY", "")
OPENWEATHER_BASE = "https://api.openweathermap.org/data/2.5"
TIMEZONE = "Asia/Dhaka"
REQUEST_TIMEOUT = float(os.getenv("ROADMAP_REQ_TIMEOUT", "3.0"))

app = Flask(__name__)
CORS(app)

logging.basicConfig(
    filename="server.log",
    level=logging.INFO,
    format="%(asctime)s - %(levelname)s - %(message)s"
)

db = None
if FIRESTORE_ENABLED:
    try:
        if os.path.exists(FIREBASE_SA_PATH):
            if not firebase_admin._apps:
                cred = credentials.Certificate(FIREBASE_SA_PATH)
                firebase_admin.initialize_app(cred)
            db = firestore.client()
            logging.info("Firestore initialized successfully")
        else:
            logging.warning("Firestore service account file not found; Firestore disabled for app2")
            FIRESTORE_ENABLED = False
    except Exception:
        logging.exception("Firestore initialization failed")
        FIRESTORE_ENABLED = False

weather_cache = {}
CACHE_DURATION = 3600

def error_response(reason, suggestion="Please try again.", code=400):
    logging.error(f"{reason} | {suggestion}")
    return jsonify({"status": "error", "error": str(reason), "reason": str(reason), "suggestion": suggestion, "code": code}), code

logic_roadmap_df = None

def load_logic_roadmap_df():
    global logic_roadmap_df
    if logic_roadmap_df is None:
        try:
            logic_roadmap_df = pd.read_csv(LOGIC_ROADMAP_DATASET)
            logging.info(f"Loaded logic roadmap dataset rows={len(logic_roadmap_df)}")
        except Exception:
            logging.exception("Failed to load logic roadmap dataset")
            logic_roadmap_df = None
    return logic_roadmap_df

def logic_preds_from_dataset(crop, season, soil_texture, irrigation_type):
    df = load_logic_roadmap_df()
    if df is None:
        return [7, 14, 35, 60, 120]
    frame = df.copy()
    if crop:
        frame = frame[frame["Crop"].str.lower() == str(crop).lower()] if "Crop" in frame else frame
    if season and "Season" in frame:
        subset = frame[frame["Season"].str.lower() == str(season).lower()]
        if len(subset) > 0:
            frame = subset
    if soil_texture and "Soil Texture" in frame:
        subset = frame[frame["Soil Texture"].str.contains(str(soil_texture).split(" ")[0], case=False, na=False)]
        if len(subset) > 0:
            frame = subset

    def pick_mean(col_name, default):
        matches = [c for c in frame.columns if col_name.lower() in c.lower()]
        if not matches:
            return default
        try:
            return float(frame[matches[0]].astype(float).mean())
        except Exception:
            return default

    land = pick_mean("Land Prep Days", 7)
    plant = pick_mean("Planting Days", 14)
    f1 = pick_mean("Fertilizer 1 Days", 35)
    f2 = pick_mean("Fertilizer 2 Days", 60)
    harvest = pick_mean("Harvest Days", 120)
    return [land, plant, f1, f2, harvest]

def cached_weather(key, fetch_fn):
    now = time.time()
    if key in weather_cache and now - weather_cache[key]["time"] < CACHE_DURATION:
        logging.info(f"Weather cache hit: {key}")
        return weather_cache[key]["data"]
    logging.info(f"Weather cache miss: {key}")
    data = fetch_fn()
    weather_cache[key] = {"time": now, "data": data}
    return data

def fetch_openweather_forecast(lat, lon, days):
    """
    Use OpenWeather 5-day/3-hour forecast, aggregate to daily + keep hourly (3h) slices.
    """
    try:
        params = {
            "lat": lat,
            "lon": lon,
            "appid": OPENWEATHER_API_KEY,
            "units": "metric"
        }
        url = f"{OPENWEATHER_BASE}/forecast"
        r = requests.get(url, params=params, timeout=REQUEST_TIMEOUT)
        r.raise_for_status()
        raw = r.json()

        hourly = {}
        daily = {}
        for entry in raw.get("list", []):
            dt_txt = entry.get("dt_txt")
            if not dt_txt:
                continue
            # hourly (actually 3-hour) entries
            precip = 0.0
            rain = entry.get("rain", {})
            snow = entry.get("snow", {})
            if isinstance(rain, dict) and "3h" in rain:
                precip += float(rain["3h"])
            if isinstance(snow, dict) and "3h" in snow:
                precip += float(snow["3h"])
            hourly[dt_txt] = {"precip": precip}

            date_str = dt_txt.split(" ")[0]
            temp = entry.get("main", {})
            tmax = temp.get("temp_max")
            tmin = temp.get("temp_min")
            if date_str not in daily:
                daily[date_str] = {"precip": 0.0, "temp_max": tmax, "temp_min": tmin}
            daily[date_str]["precip"] += precip
            if tmax is not None:
                if daily[date_str]["temp_max"] is None or tmax > daily[date_str]["temp_max"]:
                    daily[date_str]["temp_max"] = tmax
            if tmin is not None:
                if daily[date_str]["temp_min"] is None or tmin < daily[date_str]["temp_min"]:
                    daily[date_str]["temp_min"] = tmin

        # limit days
        daily = dict(list(sorted(daily.items()))[:days])
        return {"hourly": hourly, "daily": daily}
    except Exception:
        logging.exception("OpenWeather forecast failed")
        return {"hourly": {}, "daily": {}}

def fetch_current_conditions(lat, lon):
    """
    Current conditions from OpenWeather.
    """
    try:
        params = {
            "lat": lat,
            "lon": lon,
            "appid": OPENWEATHER_API_KEY,
            "units": "metric"
        }
        url = f"{OPENWEATHER_BASE}/weather"
        r = requests.get(url, params=params, timeout=REQUEST_TIMEOUT)
        r.raise_for_status()
        data = r.json()
        return {
            "temperature_c": data.get("main", {}).get("temp"),
            "humidity": data.get("main", {}).get("humidity"),
            "precipitation": (data.get("rain", {}) or {}).get("1h", 0.0) or 0.0,
            "wind_speed": data.get("wind", {}).get("speed"),
            "apparent_temperature": data.get("main", {}).get("feels_like"),
            "weather_code": (data.get("weather") or [{}])[0].get("id"),
            "observed_at": datetime.utcfromtimestamp(data.get("dt", 0)).isoformat() + "Z"
        }
    except Exception:
        logging.exception("Current weather fetch failed")
        return {}

model_pipeline = None
try:
    if os.path.exists(MODEL_PATH):
        model_pipeline = joblib.load(MODEL_PATH)
        logging.info("Model pipeline loaded for app2")
    else:
        logging.warning("Roadmap model file not found; app2 will run but some features may be limited.")
except Exception:
    logging.exception("Model load failed for app2")
    model_pipeline = None

MODEL_NUM_COLS = ["Soil pH", "Soil Moisture (%)", "N (kg/ha)", "P (kg/ha)", "K (kg/ha)",
                  "Organic Matter (%)", "Rainfall (mm)", "Temperature (°C)", "Humidity (%)"]

MODEL_CAT_COLS = ["Crop", "Region", "AEZ Zone", "Season", "Soil Texture", "Irrigation Type"]

MODEL_FEATURE_ORDER = MODEL_NUM_COLS + MODEL_CAT_COLS

CROP_CONFIG = {
    "Rice": {"durations": {"land_prep": 10, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Wheat": {"durations": {"land_prep": 7, "planting": 5, "fert1": 1, "fert2": 1, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Maize": {"durations": {"land_prep": 7, "planting": 6, "fert1": 2, "fert2": 2, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Potatoes": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Tomatoes": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Onions": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Garlic": {"durations": {"land_prep": 6, "planting": 5, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Chili": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Cabbage": {"durations": {"land_prep": 6, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Cauliflower": {"durations": {"land_prep": 6, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Pumpkins": {"durations": {"land_prep": 8, "planting": 7, "fert1": 2, "fert2": 2, "harvest_window": 12}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Spinach": {"durations": {"land_prep": 5, "planting": 5, "fert1": 1, "fert2": 0, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Mustard": {"durations": {"land_prep": 7, "planting": 5, "fert1": 1, "fert2": 1, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Barley": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Lentils": {"durations": {"land_prep": 6, "planting": 5, "fert1": 1, "fert2": 0, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Chickpeas": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 0, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Peas": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Kidney beans": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Mung beans": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 0, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Black gram": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 0, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Sunflower": {"durations": {"land_prep": 7, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Jute": {"durations": {"land_prep": 8, "planting": 7, "fert1": 2, "fert2": 2, "harvest_window": 15}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Sugarcane": {"durations": {"land_prep": 10, "planting": 8, "fert1": 2, "fert2": 2, "harvest_window": 30}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Ginger": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 10}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Turmeric": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 20}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Coriander": {"durations": {"land_prep": 5, "planting": 5, "fert1": 1, "fert2": 0, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Cucumbers": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Carrots": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Banana": {"durations": {"land_prep": 10, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 60}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Papaya": {"durations": {"land_prep": 9, "planting": 9, "fert1": 2, "fert2": 2, "harvest_window": 40}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Mango": {"durations": {"land_prep": 12, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 90}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Guava": {"durations": {"land_prep": 12, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 80}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Lychee": {"durations": {"land_prep": 15, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 100}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Jackfruit": {"durations": {"land_prep": 15, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 100}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Orange": {"durations": {"land_prep": 10, "planting": 10, "fert1": 2, "fert2": 2, "harvest_window": 90}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Pineapple": {"durations": {"land_prep": 8, "planting": 8, "fert1": 2, "fert2": 2, "harvest_window": 60}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Watermelon": {"durations": {"land_prep": 7, "planting": 7, "fert1": 2, "fert2": 2, "harvest_window": 12}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Melon": {"durations": {"land_prep": 7, "planting": 7, "fert1": 2, "fert2": 2, "harvest_window": 12}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "high"},
    "Okra": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Eggplant": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Sweet potatoes": {"durations": {"land_prep": 8, "planting": 8, "fert1": 1, "fert2": 1, "harvest_window": 14}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Tobacco": {"durations": {"land_prep": 10, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 15}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "Green beans": {"durations": {"land_prep": 6, "planting": 6, "fert1": 1, "fert2": 1, "harvest_window": 8}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"},
    "Millet": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 9}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "low"},
    "_default_": {"durations": {"land_prep": 7, "planting": 7, "fert1": 1, "fert2": 1, "harvest_window": 7}, "icon": {"land_prep": "plough","planting":"seedling","fert":"fertilizer","irrigation":"water","harvest":"harvest"}, "water_sensitivity": "medium"}
}

def build_input_df(crop, region, aez, season, soil_texture, irrigation_type, soil_data, weather_snapshot):
    row = {
        "Soil pH": soil_data.get("pH", 6.5),
        "Soil Moisture (%)": soil_data.get("moisture", 40),
        "N (kg/ha)": soil_data.get("N", 60),
        "P (kg/ha)": soil_data.get("P", 20),
        "K (kg/ha)": soil_data.get("K", 100),
        "Organic Matter (%)": soil_data.get("organic_matter", 2.0),
        "Rainfall (mm)": weather_snapshot.get("next7_rain_mm", 0.0),
        "Temperature (°C)": weather_snapshot.get("avg_temp"),
        "Humidity (%)": weather_snapshot.get("avg_humidity"),
        "Crop": crop,
        "Region": region or "Unknown",
        "AEZ Zone": aez or "Unknown",
        "Season": season or "Unknown",
        "Soil Texture": soil_texture or "Loam",
        "Irrigation Type": irrigation_type or "Surface"
    }
    return pd.DataFrame([row], columns=MODEL_FEATURE_ORDER)

def should_delay_planting(plant_start_date, hourly_forecast_iso, lookahead_hours=48, precip_threshold_mm=5.0):
    plant_dt = datetime.combine(plant_start_date, datetime.min.time()) + timedelta(hours=9)
    total_precip = 0.0
    hours_checked = 0

    for h in range(lookahead_hours):
        t = plant_dt + timedelta(hours=h)
        iso1 = t.strftime("%Y-%m-%dT%H:%M")
        iso2 = t.strftime("%Y-%m-%dT%H:00")

        precip = None
        if iso1 in hourly_forecast_iso:
            precip = hourly_forecast_iso.get(iso1, {}).get("precip")
        elif iso2 in hourly_forecast_iso:
            precip = hourly_forecast_iso.get(iso2, {}).get("precip")

        if precip is not None:
            total_precip += precip
            hours_checked += 1

    if hours_checked == 0:
        return 0, "No hourly forecast available"

    threshold_scaled = precip_threshold_mm * (lookahead_hours / 24.0)

    if total_precip >= threshold_scaled * 2:
        return 3, f"Heavy rain ({total_precip:.1f} mm) upcoming"
    if total_precip >= threshold_scaled:
        return 1, f"Moderate rain ({total_precip:.1f} mm) upcoming"

    return 0, "No delay needed"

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

@app.route("/api/weather_summary", methods=["GET", "POST"])
def weather_summary():
    try:
        payload = request.get_json(silent=True) or {}
        lat = request.args.get("lat") or payload.get("lat")
        lon = request.args.get("lon") or payload.get("lon")
        days = int(request.args.get("days") or payload.get("days") or 7)

        if lat is None or lon is None:
            return error_response("lat and lon are required", "Include lat/lon query params or JSON body", 400)

        lat = float(lat)
        lon = float(lon)

        cache_key = f"ow_{lat}_{lon}_{days}"
        forecast = cached_weather(cache_key, lambda: fetch_openweather_forecast(lat, lon, days))
        daily = normalize_forecast(forecast.get("daily") or {})
        hourly = forecast.get("hourly") or {}
        current = fetch_current_conditions(lat, lon)

        warnings = []
        for _, d in daily.items():
            if d.get("precip", 0) >= 20:
                warnings.append("Heavy rain expected in the next few days")
                break

        response = {
            "lat": lat,
            "lon": lon,
            "current": current,
            "daily": daily,
            "hourly": hourly,
            "warnings": warnings
        }
        return jsonify(response)
    except Exception as e:
        logging.exception("weather_summary failed")
        return error_response(str(e), "Unable to fetch weather summary", 500)

def build_visual_roadmap(preds, start_date_str, daily_forecast, hourly_forecast, soil_data, crop_name):
    cfg = CROP_CONFIG.get(crop_name, CROP_CONFIG["_default_"])
    durations = cfg["durations"]
    icons = cfg["icon"]

    start_date = parser.parse(start_date_str).date()

    offsets = [int(max(0, round(v))) for v in preds]
    off_map = {
        "land_prep": offsets[0] if len(offsets) > 0 else 0,
        "planting": offsets[1] if len(offsets) > 1 else 0,
        "fert1": offsets[2] if len(offsets) > 2 else 0,
        "fert2": offsets[3] if len(offsets) > 3 else 0,
        "harvest": offsets[4] if len(offsets) > 4 else durations.get("harvest_window", 0)
    }

    tasks = []

    # Soil amendments
    if soil_data.get("pH", 7) < 5.5:
        tasks.append({
            "icon": icons.get("soil_amend", "soil"),
            "name": "Soil Amendment - Lime",
            "start": start_date.strftime("%Y-%m-%d"),
            "end": (start_date + timedelta(days=2)).strftime("%Y-%m-%d"),
            "details": "Apply agricultural lime to raise pH toward 6.0-6.5.",
            "duration_minutes": 45,
            "priority": "medium",
            "materials": ["Agricultural lime"],
            "weather_sensitive": False,
            "time_window": "07:00-09:00",
            "ai_notes": "Recheck pH after amendment where possible."
        })

    if soil_data.get("organic_matter", 3) < 2.0:
        tasks.append({
            "icon": icons.get("soil_amend", "soil"),
            "name": "Add Organic Matter",
            "start": start_date.strftime("%Y-%m-%d"),
            "end": (start_date + timedelta(days=4)).strftime("%Y-%m-%d"),
            "details": "Add compost to raise organic matter.",
            "duration_minutes": 60,
            "priority": "medium",
            "materials": ["Compost/FYM"],
            "weather_sensitive": False,
            "time_window": "07:00-09:00",
            "ai_notes": "Blend 1.5-2.0 t/acre well-rotted compost."
        })

    # Land prep
    lp_start = start_date + timedelta(days=off_map["land_prep"])
    tasks.append({
        "icon": icons.get("land_prep"),
        "name": "Land Preparation",
        "start": lp_start.strftime("%Y-%m-%d"),
        "end": (lp_start + timedelta(days=durations.get("land_prep"))).strftime("%Y-%m-%d"),
        "details": "Level field, remove residues, set drains.",
        "duration_minutes": 120,
        "priority": "medium",
        "materials": ["Plough/rotavator"],
        "weather_sensitive": True,
        "time_window": "06:00-10:00",
        "ai_notes": "Avoid heavy rain windows to prevent compaction."
    })

    # Planting (with delay logic)
    plant_candidate = start_date + timedelta(days=off_map["planting"])
    delay, _reason = should_delay_planting(plant_candidate, hourly_forecast)
    plant_final = plant_candidate + timedelta(days=delay)

    tasks.append({
        "icon": icons.get("planting"),
        "name": "Planting",
        "start": plant_final.strftime("%Y-%m-%d"),
        "end": (plant_final + timedelta(days=durations.get("planting"))).strftime("%Y-%m-%d"),
        "details": "Use clean seed/seedlings; ensure firm seedbed moisture.",
        "duration_minutes": 90,
        "priority": "high",
        "materials": ["Seeds/seedlings", "Starter fertilizer"],
        "weather_sensitive": True,
        "time_window": "07:00-10:00",
        "ai_notes": "Delay if heavy rain (>10mm) is forecast on planting day."
    })

    # Fertilizers
    for label in ["fert1", "fert2"]:
        fert_start = start_date + timedelta(days=off_map[label])
        tasks.append({
            "icon": icons.get("fert"),
            "name": f"Fertilizer - {1 if label=='fert1' else 2}",
            "start": fert_start.strftime("%Y-%m-%d"),
            "end": fert_start.strftime("%Y-%m-%d"),
            "details": "Apply NPK split dose; water lightly after if soil is dry.",
            "duration_minutes": 45,
            "priority": "medium",
            "materials": ["Urea", "Potash"],
            "weather_sensitive": True,
            "time_window": "06:00-08:30",
            "ai_notes": "Skip if rain >10mm forecast to prevent runoff."
        })

    # Irrigation
    moisture = soil_data.get("moisture", 40)
    base_interval = 7
    if moisture < 25:
        base_interval = 3
    elif moisture < 45:
        base_interval = 5
    else:
        base_interval = 8

    if cfg["water_sensitivity"] == "high":
        base_interval = max(3, int(base_interval * 0.8))
    elif cfg["water_sensitivity"] == "low":
        base_interval = int(base_interval * 1.2) + 1

    irrig_dt = plant_final
    harvest_date = start_date + timedelta(days=off_map["harvest"])

    while irrig_dt <= harvest_date:
        skip = False
        for i in range(2):
            check = (irrig_dt + timedelta(days=i)).strftime("%Y-%m-%d")
            if daily_forecast.get(check, {}).get("precip", 0) >= 10:
                skip = True
                break
        if not skip:
            tasks.append({
                "icon": icons.get("irrigation"),
                "name": "Irrigation",
                "start": irrig_dt.strftime("%Y-%m-%d"),
                "end": irrig_dt.strftime("%Y-%m-%d"),
                "details": "Provide even moisture; avoid standing water.",
                "duration_minutes": 30,
                "priority": "medium",
                "materials": ["Irrigation set"],
                "weather_sensitive": True,
                "time_window": "06:00-08:00",
                "ai_notes": "Skip if >=10mm rain expected within 24h."
            })
        irrig_dt += timedelta(days=base_interval)

    # Pest scouting
    pest_day = (plant_final + timedelta(days=30)).strftime("%Y-%m-%d")
    tasks.append({
        "icon": "pest",
        "name": "Pest & Disease Scouting",
        "start": pest_day,
        "end": pest_day,
        "details": "Inspect leaves/stems; remove infected parts.",
        "duration_minutes": 50,
        "priority": "medium",
        "materials": ["Hand lens", "Sticky traps"],
        "weather_sensitive": False,
        "time_window": "08:00-10:00",
        "ai_notes": "Focus after humid/rainy periods."
    })

    # Harvest
    tasks.append({
        "icon": icons.get("harvest"),
        "name": "Harvest",
        "start": harvest_date.strftime("%Y-%m-%d"),
        "end": (harvest_date + timedelta(days=durations.get("harvest_window", 7))).strftime("%Y-%m-%d"),
        "details": f"Harvest {crop_name} at maturity; ensure dry handling.",
        "duration_minutes": 180,
        "priority": "high",
        "materials": ["Harvest tools", "Crates"],
        "weather_sensitive": True,
        "time_window": "06:00-11:00",
        "ai_notes": "Plan drying/curing area if rain is forecast."
    })

    return sorted(tasks, key=lambda x: x["start"])

@app.route("/api/generate_roadmap_ai", methods=["POST"])
def generate_roadmap_ai():
    logging.info("POST /api/generate_roadmap_ai")

    try:
        payload = request.get_json(force=True)
        crop = payload.get("crop")
        start_date = payload.get("start_date")
        gps = payload.get("gps_coordinates")

        region = payload.get("region", "Unknown")
        aez = payload.get("aez_zone", "Unknown")
        season = payload.get("season", "Unknown")
        soil_texture = payload.get("soil_texture", "Loam")
        irrigation_type = payload.get("irrigation_type", "Surface")
        soil_data = payload.get("soil_data", {})

        logging.info(f"Payload crop={crop} start_date={start_date} gps={gps}")

        if not (crop and start_date and gps):
            return error_response("Missing required fields", "Provide crop, start_date, gps_coordinates", 400)

        try:
            lat, lon = float(gps[0]), float(gps[1])
        except Exception:
            return error_response("Invalid gps_coordinates", "Send [lat, lon] as numbers", 400)

        try:
            start_date_iso = parser.parse(start_date).date().isoformat()
        except Exception:
            logging.warning("start_date parsing failed; defaulting to today+1 for roadmap anchor")
            start_date_iso = (datetime.utcnow().date() + timedelta(days=1)).isoformat()

        # Weather (OpenWeather)
        forecast = cached_weather(f"ow_gen_{lat}_{lon}", lambda: fetch_openweather_forecast(lat, lon, 5))
        daily = normalize_forecast(forecast.get("daily") or {})
        hourly = forecast.get("hourly") or {}

        next_days = sorted(list(daily.keys()))[:5]
        next_rain = sum(daily[d].get("precip", 0.0) for d in next_days) if next_days else 0.0
        temps = [daily[d].get("temp_max") for d in next_days if daily[d].get("temp_max") is not None]
        avg_temp = (sum(temps) / len(temps)) if temps else None

        weather_snapshot = {
            "next7_rain_mm": round(next_rain, 2),
            "avg_temp": round(avg_temp, 2) if avg_temp is not None else None,
            "avg_humidity": payload.get("humidity") or payload.get("avg_humidity") or 72.0
        }

        input_df = build_input_df(
            crop, region, aez, season,
            soil_texture, irrigation_type,
            soil_data, weather_snapshot
        )

        if model_pipeline is None:
            logging.warning("Model pipeline not loaded for roadmap generation")
            preds = logic_preds_from_dataset(crop, season, soil_texture, irrigation_type)
        else:
            try:
                preds = model_pipeline.predict(input_df)[0]
            except Exception:
                logging.exception("Roadmap model prediction failed; using dataset-driven logic")
                preds = logic_preds_from_dataset(crop, season, soil_texture, irrigation_type)

        roadmap = build_visual_roadmap(preds, start_date_iso, daily, hourly, soil_data, crop)

        generation_date = datetime.utcnow().date().isoformat()
        roadmap_days = []
        gen_date_obj = datetime.fromisoformat(generation_date).date()
        for task in roadmap:
            date_obj = parser.parse(task["start"]).date()
            roadmap_days.append({
                "day_index": (date_obj - gen_date_obj).days,
                "date": task["start"],
                "tasks": [{
                    "title": task["name"],
                    "description": task.get("details", ""),
                    "duration_minutes": task.get("duration_minutes", 60),
                    "priority": task.get("priority", "medium"),
                    "materials": task.get("materials", []),
                    "weather_sensitive": task.get("weather_sensitive", False),
                    "time_window": task.get("time_window", ""),
                    "ai_notes": task.get("ai_notes", "")
                }]
            })

        response = {
            "status": "success",
            "crop": crop,
            "start_date": start_date_iso,
            "generation_date": generation_date,
            "predicted_offsets": {
                "Land Prep Days": float(preds[0]) if len(preds) > 0 else 0.0,
                "Planting Days": float(preds[1]) if len(preds) > 1 else 0.0,
                "Fertilizer 1 Days": float(preds[2]) if len(preds) > 2 else 0.0,
                "Fertilizer 2 Days": float(preds[3]) if len(preds) > 3 else 0.0,
                "Harvest Days": float(preds[4]) if len(preds) > 4 else 0.0,
            },
            "weather_snapshot": weather_snapshot,
            "forecast_daily": daily,
            "gps_coordinates": [lat, lon],
            "roadmap": roadmap,
            "roadmap_days": roadmap_days
        }

        if FIRESTORE_ENABLED and db:
            try:
                doc_ref = db.collection("ai_roadmaps").document()
                save_doc = {
                    "docId": doc_ref.id,
                    "input": payload,
                    "output": response,
                    "roadmap": response.get("roadmap", []),
                    "tasks": response.get("roadmap", []),
                    "crop": crop,
                    "start_date": start_date,
                    "generation_date": generation_date,
                    "createdAt": gcf.SERVER_TIMESTAMP
                }
                doc_ref.set(save_doc)
            except Exception:
                logging.exception("Firestore save failed for roadmap")

        return jsonify(response)

    except Exception as e:
        logging.exception("Error in generate_roadmap_ai")
        return error_response(str(e), "Generation failed", 500)

@app.route("/api/regenerate_roadmap", methods=["POST"])
def regenerate_roadmap():
    logging.info("POST /api/regenerate_roadmap")

    try:
        payload = request.get_json(force=True)

        if payload.get("roadmap_doc_id") and FIRESTORE_ENABLED and db:
            doc_id = payload["roadmap_doc_id"]
            doc_ref = db.collection("ai_roadmaps").document(doc_id)
            doc = doc_ref.get()

            if not doc.exists:
                return error_response("Document not found", "Invalid roadmap_doc_id", 404)

            stored_input = doc.to_dict().get("input")
            if not stored_input:
                return error_response("Stored input missing", "Document incomplete", 400)

            call_payload = stored_input
        else:
            call_payload = payload.get("payload") or payload

        TARGET_PORT = 5001
        target_url = f"http://127.0.0.1:{TARGET_PORT}/api/generate_roadmap_ai"
        res = requests.post(target_url, json=call_payload, timeout=30)
        res.raise_for_status()

        new_output = res.json()

        if payload.get("roadmap_doc_id") and FIRESTORE_ENABLED and db:
            db.collection("ai_roadmaps").document(payload["roadmap_doc_id"]).update({
                "last_regeneratedAt": gcf.SERVER_TIMESTAMP,
                "output": new_output,
                "roadmap": new_output.get("roadmap", [])
            })

        return jsonify({"regenerated": new_output})

    except Exception as e:
        logging.exception("Error in regenerate_roadmap")
        return error_response("Regeneration failed", str(e), 500)

if __name__ == "__main__":
    app.run(host="127.0.0.1", port=5001, debug=True)
