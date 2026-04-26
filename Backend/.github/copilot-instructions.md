## Quick context

- This repository contains a simple Flask backend (`app.py`) for an agriculture assistant.
- Key runtime pieces:
  - Flask app with a single POST endpoint `/predict` that accepts JSON with `soil_data` and `gps_coordinates`.
  - A trained model loaded with `joblib.load('crop_prediction_rf_model.joblib')`.
  - Firestore (Firebase Admin SDK) used for storing prediction results in the `crop_predictions` collection.
  - Weather data fetched from OpenWeatherMap via `weather_api_key`.

## What an AI coding agent should know (actionable)

1. Entrypoint and main flow
   - `app.py` is the main file. The `/predict` route expects JSON like:
     {
       "soil_data": {"pH": 6.5, "moisture": 30, "NPK": 25},
       "gps_coordinates": [lat, lon]
     }
   - The `preprocess_data` function constructs the model input array in this order: [pH, moisture, NPK, temperature, humidity]. Any code that mutates features must keep this ordering aligned with the trained model.

2. Config & secrets
   - Currently `firebase` credentials path and `weather_api_key` are inline strings in `app.py`:
     - `credentials.Certificate("path_to_your_firebase_credentials.json")`
     - `weather_api_key = 'your_openweathermap_api_key'`
   - Action: Use environment variables or a config file when modifying code. Search for these literal strings to find where to change.

3. External dependencies & integration points
   - Model: `crop_prediction_rf_model.joblib` (joblib) — ensure the model input shape/order matches `preprocess_data`.
   - Firestore: global `db = firestore.client()` and writes to `crop_predictions` collection via `store_in_firestore`.
   - OpenWeatherMap: called in `get_weather_data(gps_coordinates)` using `requests`.

4. Patterns and conventions in this repo
   - Simple, synchronous Flask handlers (no async code).
   - Global singletons for heavy resources (model, Firestore client) are loaded at module import time.
   - Minimal error handling: exceptions in `/predict` return a 400 with the exception string. When adding features, preserve the JSON response shape (use `{'error': '...'}` for errors).

5. Small, concrete examples for edits
   - To add a new weather feature (e.g., wind speed): update `preprocess_data` to append `weather_data['wind']['speed']` and then retrain the model or adapt input handling. Update any code that calls `model.predict` to pass the new-length array.
   - To change storage collection: edit `store_in_firestore` where `db.collection('crop_predictions')` is used.

6. Running & debugging
   - Dev run: `python app.py` (Flask runs with `debug=True`).
   - On Windows PowerShell, to set an env var for a single run:
     $env:OPENWEATHER_API_KEY = 'your_key'; python app.py
   - If Firestore initialization fails, check the credentials JSON path. Prefer replacing the hard-coded path with an env var holding the path.

7. Safety checks for automated edits
   - Do not commit real secrets. Replace placeholder API keys and credential paths with environment variable references and document them in README before committing.
   - When changing model input features, ensure unit tests or a small data-check script verifies input shape and types.

## Files to inspect when changing behavior
- `app.py` — main implementation (endpoints, preprocessing, external integrations).
- `crop_prediction_rf_model.joblib` — model binary (not present in repo; ensure path is correct).
- Firebase credentials JSON referenced inline — search for `path_to_your_firebase_credentials.json`.

## Quick checklist for PRs an AI agent might generate
- Keep config/secrets out of source code; use env vars.
- Preserve the input order expected by `preprocess_data` or update model accordingly.
- Add a small integration test that posts to `/predict` with a sample payload and validates response shape.
- Update README or add a short `docs/` note if you change the external contract (JSON keys/order).

If any of these areas are unclear I can expand examples or add a small test harness and a sample `.env` loader. What should I add or clarify next?
