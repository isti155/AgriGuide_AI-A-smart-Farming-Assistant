import pandas as pd
import numpy as np
import joblib
import matplotlib.pyplot as plt
from sklearn.preprocessing import LabelEncoder, StandardScaler
from sklearn.metrics import mean_absolute_error, mean_squared_error, r2_score

DATASET_PATH = r"C:\Users\GIGABYTE\OneDrive\Desktop\AgriAIGuide\Datasets\crop_prediction_dataset.csv"
MODEL_PATH = r"C:\Users\GIGABYTE\OneDrive\Desktop\AgriAIGuide\AI Models\Crop Recommendation Model\crop_prediction_rf_model.joblib"

df = pd.read_csv(DATASET_PATH)

categorical_cols = [
    "Soil Texture", 
    "Irrigation Type", 
    "Disease Prediction",
    "Roadmap Step 1", 
    "Roadmap Step 2", 
    "Roadmap Step 3"
]

SOIL_TEXTURE_TRANSLITERATION_MAP = {
    # Bangla transliterations mapped to dataset class names
    "doash": "Loamy",
    "doash mati": "Loamy",
    "doyash": "Loamy",
    "balu": "Sandy",
    "balu mati": "Sandy",
    "kadamati": "Clay",
    "kada mati": "Clay",
    "kadi mati": "Clay",
    "domomati": "Silty",
    "domo mati": "Silty",
    "peat mati": "Peaty",
    "chuna pathor": "Chalky",
}

label_encoders = {}
for col in categorical_cols:
    le = LabelEncoder()
    df[col] = le.fit_transform(df[col])
    label_encoders[col] = le

X = df.drop(columns=[
    'Farm ID', 'Desired Crop', 'Recommended Crop 1', 'Recommended Crop 2',
    'Recommended Crop 3', 'Crop Rotation History'
])

y = df['Suitability Score']

scaler = StandardScaler()
X_scaled = scaler.fit_transform(X)

print("\nLoading trained crop model...")
model = joblib.load(MODEL_PATH)
print("Model loaded successfully.\n")

predictions = model.predict(X_scaled)

mae = mean_absolute_error(y, predictions)
mse = mean_squared_error(y, predictions)
r2 = r2_score(y, predictions)

print("=== MODEL EVALUATION METRICS ===")
print(f"MAE:  {mae}")
print(f"MSE:  {mse}")
print(f"R²:   {r2}")

plt.figure(figsize=(6,4))
plt.bar(["MAE", "MSE", "R²"], [mae, mse, r2])
plt.title("Model Evaluation Metrics")
plt.ylabel("Score")
plt.tight_layout()
plt.show()

importance = model.feature_importances_
feature_names = X.columns

plt.figure(figsize=(12, 7))
plt.barh(feature_names, importance)
plt.title("Feature Importance in Crop Prediction Model")
plt.xlabel("Importance")
plt.tight_layout()
plt.show()

print("\n=== USING BUILT-IN USER INPUT VALUES ===")

user_data = {
    "Soil pH": 7,
    "Soil Moisture (%)": 20,
    "NPK (N)": 123,
    "NPK (P)": 99,
    "NPK (K)": 87,
    "Organic Matter (%)": 3,
    "Temperature (°C)": 20,
    "Rainfall (mm)": 0,
    "Humidity (%)": 88,
    "Wind Speed (km/h)": 0,

    "Soil Texture": "Doash", 
    "Irrigation Type": "Drip",
    "Disease Prediction": "Healthy",
    "Roadmap Step 1": "Soil Preparation",
    "Roadmap Step 2": "Fertilizer Application",
    "Roadmap Step 3": "Irrigation Scheduling"
}

def translate_soil_texture(value, encoder):
    """Allow Bangla-in-English soil texture inputs and map them to dataset classes."""
    key = value.strip().lower()
    mapped_value = SOIL_TEXTURE_TRANSLITERATION_MAP.get(key)

    if mapped_value and mapped_value in encoder.classes_:
        print(f"[INFO] Interpreting soil texture '{value}' as '{mapped_value}'.")
        return mapped_value

    return value

for col in categorical_cols:
    encoder = label_encoders[col]
    value = user_data[col]

    if col == "Soil Texture":
        value = translate_soil_texture(value, encoder)
        user_data[col] = value

    if value not in encoder.classes_:
        print(f"[WARN] '{value}' not found in dataset classes for '{col}'. Using default.")
        user_data[col] = encoder.transform([encoder.classes_[0]])[0]
    else:
        user_data[col] = encoder.transform([value])[0]

final_input = pd.DataFrame([user_data], columns=X.columns)
scaled_input = scaler.transform(final_input)

predicted_score = model.predict(scaled_input)[0]

print("\n==============================")
print("PREDICTION RESULT")
print("==============================")
print(f"Predicted Suitability Score: {predicted_score:.2f}")

plt.figure(figsize=(5,4))
plt.bar(["Predicted Score"], [predicted_score], color="green")
plt.ylim(0, 100)
plt.title("Your Crop Suitability Score")
plt.ylabel("Score (0–100)")
plt.tight_layout()
plt.show()

print("\n=== FINDING BEST MATCHING CROPS ===")

crop_cols = ["Recommended Crop 1", "Recommended Crop 2", "Recommended Crop 3"]

df["score_diff"] = abs(df["Suitability Score"] - predicted_score)

closest_rows = df.sort_values(by="score_diff").head(5)

crop_counts = {}

for _, row in closest_rows.iterrows():
    for col in crop_cols:
        crop = row[col]
        if crop not in crop_counts:
            crop_counts[crop] = 0
        crop_counts[crop] += 1

top_crops = sorted(crop_counts.items(), key=lambda x: x[1], reverse=True)

predicted_crop = top_crops[0][0]
top_3_crops = [c[0] for c in top_crops[:3]]

print("\n=== CROP RECOMMENDATION RESULT ===")
print(f"Predicted Best Crop: {predicted_crop}")
print(f"Top 3 Suggested Crops: {top_3_crops}")
