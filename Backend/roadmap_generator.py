"""
Roadmap generator utility module.

Responsibilities:
- Load the trained roadmap model once (joblib pipeline).
- Validate and normalize input payloads.
- Optionally fetch light weather snapshot (short timeouts, cached by caller).
- Produce a normalized roadmap schema:
  {
    "generation_date": "YYYY-MM-DD",
    "roadmap": [
      {
        "day_index": 1,
        "date": "YYYY-MM-DD",
        "tasks": [
          {
            "title": "...",
            "description": "...",
            "duration_minutes": 60,
            "priority": "high|medium|low",
            "materials": [...],
            "weather_sensitive": true|false,
            "time_window": "06:00-08:00",
            "ai_notes": "..."
          }
        ]
      }
    ],
    "predicted_offsets": {...},
    "forecast_daily": {...},
    "weather_snapshot": {...}
  }
"""

import os
import logging
import datetime as _dt
from collections import defaultdict
from pathlib import Path
from typing import Any, Dict, List, Tuple

import joblib
import pandas as pd
import requests

BASE_DIR = Path(__file__).resolve().parent

MODEL_PATH = os.getenv(
    "ROADMAP_MODEL_PATH",
    str(BASE_DIR / "Roadmap_generator_Model.joblib"),
)

OPENWEATHERMAP_API_KEY = os.getenv("OPENWEATHERMAP_API_KEY", "")
OPENWEATHER_TIMEOUT = float(os.getenv("OPENWEATHER_TIMEOUT", "4.0"))

logger = logging.getLogger(__name__)


class ValidationError(Exception):
    """Raised when incoming payload is invalid."""


def _safe_float(value: Any, default: float = None) -> float:
    try:
        return float(value)
    except Exception:
        return default


def _parse_date(value: Any) -> _dt.date | None:
    if not value:
        return None
    try:
        return _dt.datetime.strptime(str(value), "%Y-%m-%d").date()
    except Exception:
        return None


def _today() -> _dt.date:
    return _dt.datetime.utcnow().date()


def _ensure_list(obj: Any) -> List[Any]:
    return obj if isinstance(obj, list) else []


# Conservative defaults for crops; missing keys fall back to _default_
CROP_CONFIG: Dict[str, Dict[str, Any]] = {
    "Rice": {"water_sensitivity": "high"},
    "Wheat": {"water_sensitivity": "medium"},
    "Maize": {"water_sensitivity": "medium"},
    "Potatoes": {"water_sensitivity": "medium"},
    "Tomatoes": {"water_sensitivity": "high"},
    "Onions": {"water_sensitivity": "medium"},
    "Garlic": {"water_sensitivity": "low"},
    "Chili": {"water_sensitivity": "medium"},
    "Cabbage": {"water_sensitivity": "medium"},
    "Cauliflower": {"water_sensitivity": "medium"},
    "Pumpkins": {"water_sensitivity": "medium"},
    "Spinach": {"water_sensitivity": "high"},
    "Mustard": {"water_sensitivity": "low"},
    "Barley": {"water_sensitivity": "low"},
    "Lentils": {"water_sensitivity": "low"},
    "Chickpeas": {"water_sensitivity": "low"},
    "Peas": {"water_sensitivity": "low"},
    "Kidney beans": {"water_sensitivity": "medium"},
    "Mung beans": {"water_sensitivity": "low"},
    "Black gram": {"water_sensitivity": "low"},
    "Sunflower": {"water_sensitivity": "medium"},
    "Jute": {"water_sensitivity": "high"},
    "Sugarcane": {"water_sensitivity": "high"},
    "Ginger": {"water_sensitivity": "medium"},
    "Turmeric": {"water_sensitivity": "medium"},
    "Coriander": {"water_sensitivity": "low"},
    "Cucumbers": {"water_sensitivity": "medium"},
    "Carrots": {"water_sensitivity": "medium"},
    "Banana": {"water_sensitivity": "high"},
    "Papaya": {"water_sensitivity": "high"},
    "Mango": {"water_sensitivity": "medium"},
    "Guava": {"water_sensitivity": "medium"},
    "Lychee": {"water_sensitivity": "medium"},
    "Jackfruit": {"water_sensitivity": "high"},
    "Orange": {"water_sensitivity": "medium"},
    "Pineapple": {"water_sensitivity": "high"},
    "Watermelon": {"water_sensitivity": "high"},
    "Melon": {"water_sensitivity": "high"},
    "Okra": {"water_sensitivity": "medium"},
    "Eggplant": {"water_sensitivity": "medium"},
    "Sweet potatoes": {"water_sensitivity": "medium"},
    "Tobacco": {"water_sensitivity": "low"},
    "Green beans": {"water_sensitivity": "medium"},
    "Millet": {"water_sensitivity": "low"},
    "_default_": {"water_sensitivity": "medium"},
}


# Target feature order matches training script
MODEL_NUM_COLS = [
    "Soil pH",
    "Soil Moisture (%)",
    "N (kg/ha)",
    "P (kg/ha)",
    "K (kg/ha)",
    "Organic Matter (%)",
    "Rainfall (mm)",
    "Temperature (°C)",
    "Humidity (%)",
]

MODEL_CAT_COLS = [
    "Crop",
    "Region",
    "AEZ Zone",
    "Season",
    "Soil Texture",
    "Irrigation Type",
]

MODEL_FEATURE_ORDER = MODEL_NUM_COLS + MODEL_CAT_COLS


class RoadmapGenerator:
    def __init__(self):
        self._model = None
        self._model_load_error = None

    def _load_model_once(self):
        if self._model is not None or self._model_load_error:
            return
        try:
            if not os.path.isfile(MODEL_PATH):
                raise FileNotFoundError(f"Model not found at {MODEL_PATH}")
            self._model = joblib.load(MODEL_PATH)
            logger.info("Roadmap model loaded from %s", MODEL_PATH)
        except Exception as exc:  # noqa: BLE001
            self._model_load_error = exc
            logger.exception("Failed to load roadmap model")

    def _build_feature_frame(
        self, payload: Dict[str, Any], weather_snapshot: Dict[str, Any]
    ) -> pd.DataFrame:
        soil = payload.get("soil_data") or {}

        def soil_val(key: str, fallback: float) -> float:
            return _safe_float(soil.get(key), fallback)

        row = {
            "Soil pH": soil_val("pH", 6.5),
            "Soil Moisture (%)": soil_val("moisture", 40.0),
            "N (kg/ha)": soil_val("N", 60.0),
            "P (kg/ha)": soil_val("P", 20.0),
            "K (kg/ha)": soil_val("K", 100.0),
            "Organic Matter (%)": soil_val("organic_matter", 2.0),
            "Rainfall (mm)": _safe_float(weather_snapshot.get("next7_rain_mm"), 0.0),
            "Temperature (°C)": _safe_float(weather_snapshot.get("avg_temp"), 26.0),
            "Humidity (%)": _safe_float(weather_snapshot.get("avg_humidity"), 70.0),
            "Crop": payload.get("crop") or "Unknown",
            "Region": payload.get("region") or "Unknown",
            "AEZ Zone": payload.get("aez_zone") or "Unknown",
            "Season": payload.get("season") or "Unknown",
            "Soil Texture": payload.get("soil_texture") or "Loam",
            "Irrigation Type": payload.get("irrigation_type") or "Surface",
        }

        return pd.DataFrame([row], columns=MODEL_FEATURE_ORDER)

    def _predict_offsets(
        self, feature_df: pd.DataFrame, crop: str
    ) -> Tuple[float, float, float, float, float]:
        self._load_model_once()
        # Defaults are conservative offsets (days from start)
        cfg = CROP_CONFIG.get(crop, CROP_CONFIG["_default_"])
        fallback_harvest = 90.0 if cfg["water_sensitivity"] != "high" else 100.0
        fallback = (5.0, 8.0, 18.0, 32.0, fallback_harvest)

        if self._model is None:
            logger.warning("Roadmap model unavailable; using fallback offsets.")
            return fallback

        try:
            preds = self._model.predict(feature_df)[0]
            if len(preds) < 5:
                raise ValueError("Model returned incomplete predictions")
            return tuple(float(x) for x in preds[:5])
        except Exception:  # noqa: BLE001
            logger.exception("Prediction failed; using fallback offsets.")
            return fallback

    def _fetch_weather_snapshot(
        self, lat: float, lon: float
    ) -> Tuple[Dict[str, Any], Dict[str, Any]]:
        if not OPENWEATHERMAP_API_KEY:
            return {}, {}

        snapshot: Dict[str, Any] = {}
        forecast_daily: Dict[str, Any] = {}

        # Current conditions
        try:
            resp = requests.get(
                "https://api.openweathermap.org/data/2.5/weather",
                params={"lat": lat, "lon": lon, "appid": OPENWEATHERMAP_API_KEY, "units": "metric"},
                timeout=OPENWEATHER_TIMEOUT,
            )
            resp.raise_for_status()
            data = resp.json()
            snapshot = {
                "temperature_c": data.get("main", {}).get("temp"),
                "humidity": data.get("main", {}).get("humidity"),
                "wind_speed": data.get("wind", {}).get("speed"),
                "weather_code": (data.get("weather") or [{}])[0].get("id"),
            }
        except Exception:  # noqa: BLE001
            logger.warning("Current weather fetch failed; continuing without it.", exc_info=True)

        # 5-day / 3-hour forecast aggregated to daily
        try:
            resp = requests.get(
                "https://api.openweathermap.org/data/2.5/forecast",
                params={"lat": lat, "lon": lon, "appid": OPENWEATHERMAP_API_KEY, "units": "metric"},
                timeout=OPENWEATHER_TIMEOUT,
            )
            resp.raise_for_status()
            raw = resp.json()
            daily: Dict[str, Dict[str, float]] = {}
            for entry in raw.get("list", []):
                dt_txt = entry.get("dt_txt")
                if not dt_txt:
                    continue
                date_key = dt_txt.split(" ")[0]
                rain = (entry.get("rain", {}) or {}).get("3h", 0.0)
                snow = (entry.get("snow", {}) or {}).get("3h", 0.0)
                precip = _safe_float(rain, 0.0) + _safe_float(snow, 0.0)
                tmax = _safe_float(entry.get("main", {}).get("temp_max"))
                tmin = _safe_float(entry.get("main", {}).get("temp_min"))

                if date_key not in daily:
                    daily[date_key] = {"precip": 0.0, "temp_max": tmax, "temp_min": tmin}
                daily[date_key]["precip"] += precip or 0.0
                if tmax is not None:
                    daily[date_key]["temp_max"] = (
                        tmax
                        if daily[date_key]["temp_max"] is None
                        else max(daily[date_key]["temp_max"], tmax)
                    )
                if tmin is not None:
                    daily[date_key]["temp_min"] = (
                        tmin
                        if daily[date_key]["temp_min"] is None
                        else min(daily[date_key]["temp_min"], tmin)
                    )

            forecast_daily = dict(sorted(daily.items())[:5])

            # derive summary for model inputs
            if forecast_daily:
                next7_rain = sum(v.get("precip", 0.0) or 0.0 for v in forecast_daily.values())
                temps = [v.get("temp_max") for v in forecast_daily.values() if v.get("temp_max") is not None]
                if temps:
                    snapshot.setdefault("avg_temp", sum(temps) / len(temps))
                snapshot.setdefault("next7_rain_mm", round(next7_rain, 2))
        except Exception:  # noqa: BLE001
            logger.warning("Forecast fetch failed; continuing without it.", exc_info=True)

        return snapshot, forecast_daily

    def _add_task(
        self,
        date_obj: _dt.date,
        generation_date: _dt.date,
        tasks_by_date: Dict[_dt.date, List[Dict[str, Any]]],
        *,
        title: str,
        description: str,
        duration_minutes: int,
        priority: str,
        materials: List[str] | None = None,
        weather_sensitive: bool = False,
        time_window: str = "06:00-09:00",
        ai_notes: str = "",
    ):
        # Enforce D+1 start rule
        min_start = generation_date + _dt.timedelta(days=1)
        target_date = date_obj if date_obj >= min_start else min_start
        tasks_by_date[target_date].append(
            {
                "title": title,
                "description": description,
                "duration_minutes": int(duration_minutes),
                "priority": priority,
                "materials": materials or [],
                "weather_sensitive": bool(weather_sensitive),
                "time_window": time_window,
                "ai_notes": ai_notes,
            }
        )

    def _build_roadmap_days(
        self,
        generation_date: _dt.date,
        anchor_date: _dt.date,
        crop: str,
        offsets: Tuple[float, float, float, float, float],
        forecast_daily: Dict[str, Any],
        soil_data: Dict[str, Any],
    ) -> List[Dict[str, Any]]:
        tasks_by_date: Dict[_dt.date, List[Dict[str, Any]]] = defaultdict(list)
        cfg = CROP_CONFIG.get(crop, CROP_CONFIG["_default_"])

        land_prep_offset, planting_offset, fert1_offset, fert2_offset, harvest_offset = (
            max(0, round(offsets[0])),
            max(0, round(offsets[1])),
            max(0, round(offsets[2])),
            max(0, round(offsets[3])),
            max(1, round(offsets[4])),
        )

        # Land prep
        self._add_task(
            anchor_date + _dt.timedelta(days=land_prep_offset),
            generation_date,
            tasks_by_date,
            title="Land preparation",
            description="Level field, remove residues, and incorporate compost before planting.",
            duration_minutes=120,
            priority="medium",
            materials=["Compost/FYM", "Plough/rotavator"],
            weather_sensitive=True,
            time_window="06:00-10:00",
            ai_notes="Avoid heavy rain windows to prevent soil compaction.",
        )

        # Soil correction if needed
        soil_ph = _safe_float(soil_data.get("pH"))
        if soil_ph is not None and soil_ph < 5.5:
            self._add_task(
                anchor_date,
                generation_date,
                tasks_by_date,
                title="Soil amendment (lime)",
                description="Apply agricultural lime to raise pH toward 6.0-6.5.",
                duration_minutes=45,
                priority="medium",
                materials=["Agricultural lime"],
                weather_sensitive=False,
                time_window="07:00-09:00",
                ai_notes="Recheck pH after amendment where possible.",
            )

        # Planting
        planting_date = anchor_date + _dt.timedelta(days=planting_offset)
        self._add_task(
            planting_date,
            generation_date,
            tasks_by_date,
            title="Planting",
            description="Use clean seed/seedlings; maintain recommended spacing and firm seedbed moisture.",
            duration_minutes=90,
            priority="high",
            materials=["Seeds/seedlings", "Line marker", "Starter fertilizer"],
            weather_sensitive=True,
            time_window="07:00-10:00",
            ai_notes="Delay if heavy rain (>10mm) forecast on planting day.",
        )

        # Fertilizer applications
        self._add_task(
            anchor_date + _dt.timedelta(days=fert1_offset),
            generation_date,
            tasks_by_date,
            title="Fertilizer dose 1",
            description="Apply basal NPK; incorporate lightly and irrigate if soil is dry.",
            duration_minutes=45,
            priority="medium",
            materials=["NPK blend", "Urea", "Phosphorus", "Potassium"],
            weather_sensitive=True,
            time_window="06:00-08:30",
            ai_notes="Skip if rain >10mm forecast to prevent runoff.",
        )
        self._add_task(
            anchor_date + _dt.timedelta(days=fert2_offset),
            generation_date,
            tasks_by_date,
            title="Fertilizer dose 2",
            description="Top-dress nitrogen and potassium near root zone; avoid touching stems.",
            duration_minutes=40,
            priority="medium",
            materials=["Urea", "Potash"],
            weather_sensitive=True,
            time_window="06:00-08:30",
            ai_notes="Water lightly afterward if soil is dry.",
        )

        # Irrigation schedule (lightweight, every 6-9 days depending on sensitivity)
        interval = 7
        if cfg["water_sensitivity"] == "high":
            interval = 6
        elif cfg["water_sensitivity"] == "low":
            interval = 9

        moisture = _safe_float(soil_data.get("moisture"))
        if moisture is not None:
            if moisture < 25:
                interval = max(5, interval - 2)
            elif moisture > 70:
                interval = interval + 2

        irrig_date = planting_date + _dt.timedelta(days=5)
        last_date = anchor_date + _dt.timedelta(days=harvest_offset)
        while irrig_date <= last_date:
            self._add_task(
                irrig_date,
                generation_date,
                tasks_by_date,
                title="Irrigation",
                description="Provide even moisture; avoid standing water. Reduce if rain forecast.",
                duration_minutes=30,
                priority="medium",
                materials=["Irrigation set", "Mulch (optional)"],
                weather_sensitive=True,
                time_window="06:00-08:00",
                ai_notes="Skip if forecast shows >=10mm rain expected within 24h.",
            )
            irrig_date += _dt.timedelta(days=interval)

        # Pest scouting
        self._add_task(
            planting_date + _dt.timedelta(days=25),
            generation_date,
            tasks_by_date,
            title="Pest & disease scouting",
            description="Inspect leaves/stems; remove infected parts; plan control if threshold exceeded.",
            duration_minutes=50,
            priority="medium",
            materials=["Hand lens", "Sticky traps"],
            weather_sensitive=False,
            time_window="08:00-10:00",
            ai_notes="Focus after humid/rainy periods when disease risk is higher.",
        )

        # Harvest window
        harvest_date = anchor_date + _dt.timedelta(days=harvest_offset)
        self._add_task(
            harvest_date,
            generation_date,
            tasks_by_date,
            title="Harvest",
            description=f"Harvest {crop} at maturity; ensure dry handling and clean storage.",
            duration_minutes=180,
            priority="high",
            materials=["Harvest tools", "Crates/Tarpaulin"],
            weather_sensitive=True,
            time_window="06:00-11:00",
            ai_notes="Plan drying/curing area if rain is forecast.",
        )

        # Build normalized roadmap list
        roadmap_days: List[Dict[str, Any]] = []
        for date_key in sorted(tasks_by_date.keys()):
            day_index = (date_key - generation_date).days
            roadmap_days.append(
                {"day_index": int(day_index), "date": date_key.isoformat(), "tasks": tasks_by_date[date_key]}
            )

        return roadmap_days

    def generate(self, payload: Dict[str, Any]) -> Dict[str, Any]:
        if not isinstance(payload, dict) or not payload:
            raise ValidationError("JSON body is required.")

        crop = (payload.get("crop") or "").strip()
        if not crop:
            raise ValidationError("Field 'crop' is required.")

        gps = payload.get("gps_coordinates") or payload.get("gps") or []
        if not (isinstance(gps, (list, tuple)) and len(gps) == 2):
            raise ValidationError("gps_coordinates must be [lat, lon].")

        try:
            lat, lon = float(gps[0]), float(gps[1])
        except Exception:
            raise ValidationError("gps_coordinates must contain numeric lat/lon.")  # noqa: B904

        generation_date = _today()
        preferred_start = _parse_date(payload.get("start_date"))
        anchor_date = preferred_start or (generation_date + _dt.timedelta(days=1))
        if anchor_date <= generation_date:
            anchor_date = generation_date + _dt.timedelta(days=1)

        weather_snapshot, forecast_daily = self._fetch_weather_snapshot(lat, lon)
        features_df = self._build_feature_frame(payload, weather_snapshot)
        offsets = self._predict_offsets(features_df, crop)
        roadmap_days = self._build_roadmap_days(
            generation_date, anchor_date, crop, offsets, forecast_daily, payload.get("soil_data") or {}
        )

        predicted_offsets = {
            "Land Prep Days": float(offsets[0]),
            "Planting Days": float(offsets[1]),
            "Fertilizer 1 Days": float(offsets[2]),
            "Fertilizer 2 Days": float(offsets[3]),
            "Harvest Days": float(offsets[4]),
        }

        return {
            "status": "success",
            "generation_date": generation_date.isoformat(),
            "start_date": anchor_date.isoformat(),
            "crop": crop,
            "gps_coordinates": [lat, lon],
            "predicted_offsets": predicted_offsets,
            "weather_snapshot": weather_snapshot,
            "forecast_daily": forecast_daily,
            "roadmap": roadmap_days,
        }


# Convenience singleton
generator = RoadmapGenerator()
