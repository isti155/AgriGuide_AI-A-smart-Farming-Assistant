# roadmap_generator_tf_model.py
"""
Train a TensorFlow Keras model for the Roadmap Generator (multi-output regression)
Preprocessing mirrors Roadmap_generator_Model.py (numeric imputer + one-hot encoding for categories).
Saves: roadmap_generator.h5 and roadmap_generator.tflite
"""

import os
from pathlib import Path

import numpy as np
import pandas as pd
import tensorflow as tf
from sklearn.compose import ColumnTransformer
from sklearn.impute import SimpleImputer
from sklearn.model_selection import train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import OneHotEncoder, StandardScaler
from tensorflow.keras import callbacks, layers, models

# === CONFIG ===
PROJECT_ROOT = Path(__file__).resolve().parent.parent
DATA_PATH = Path(os.getenv("AGRI_ROADMAP_DATASET", PROJECT_ROOT / "ai_roadmap.csv"))
SAVE_DIR = Path(os.getenv("AGRI_ROADMAP_MODEL_DIR", PROJECT_ROOT / "saved_models_roadmap"))
SAVE_DIR.mkdir(parents=True, exist_ok=True)
RANDOM_SEED = 42

# === LOAD ===
df = pd.read_csv(DATA_PATH)
df = df.drop_duplicates().dropna(subset=["Crop"]).reset_index(drop=True)

# === FEATURES / TARGETS (from your original script) ===
target_cols = [
    "Land Prep Days", "Planting Days",
    "Fertilizer 1 Days", "Fertilizer 2 Days", "Harvest Days"
]
feature_cols = [
    "Crop", "Region", "AEZ Zone", "Season", "Soil Texture",
    "Irrigation Type", "Soil pH", "Soil Moisture (%)",
    "N (kg/ha)", "P (kg/ha)", "K (kg/ha)", "Organic Matter (%)",
    "Rainfall (mm)", "Temperature (°C)", "Humidity (%)"
]

X = df[feature_cols].copy()
y = df[target_cols].copy().astype(float)

# === PREPROCESSING ===
num_cols = [
    "Soil pH", "Soil Moisture (%)", "N (kg/ha)", "P (kg/ha)",
    "K (kg/ha)", "Organic Matter (%)", "Rainfall (mm)",
    "Temperature (°C)", "Humidity (%)"
]
cat_cols = ["Crop", "Region", "AEZ Zone", "Season", "Soil Texture", "Irrigation Type"]

num_transformer = Pipeline([
    ("imputer", SimpleImputer(strategy="median")),
    ("scaler", StandardScaler())
])
cat_transformer = Pipeline([
    ("imputer", SimpleImputer(strategy="most_frequent")),
    ("onehot", OneHotEncoder(handle_unknown="ignore", sparse=False))
])

preprocessor = ColumnTransformer([
    ("num", num_transformer, num_cols),
    ("cat", cat_transformer, cat_cols)
])

# Fit-preprocess
X_processed = preprocessor.fit_transform(X)
input_dim = X_processed.shape[1]

# Save preprocessing objects if needed (optional)
import joblib
joblib.dump(preprocessor, SAVE_DIR / "roadmap_preprocessor.joblib")

# === TRAIN/TEST SPLIT ===
X_train, X_test, y_train, y_test = train_test_split(
    X_processed, y.values, test_size=0.2, random_state=RANDOM_SEED, stratify=df["Crop"]
)

# === MODEL ARCHITECTURE (small dense net for multi-output regression) ===
def build_model(input_dim, output_dim):
    inp = layers.Input(shape=(input_dim,))
    x = layers.Dense(256, activation="relu")(inp)
    x = layers.BatchNormalization()(x)
    x = layers.Dense(128, activation="relu")(x)
    x = layers.Dropout(0.2)(x)
    x = layers.Dense(64, activation="relu")(x)
    out = layers.Dense(output_dim, activation="linear")(x)
    model = models.Model(inputs=inp, outputs=out)
    return model

model = build_model(input_dim=input_dim, output_dim=len(target_cols))
model.compile(optimizer=tf.keras.optimizers.Adam(learning_rate=1e-3), loss="mse", metrics=["mae"])

# === TRAIN ===
es = callbacks.EarlyStopping(monitor="val_loss", patience=8, restore_best_weights=True)
history = model.fit(
    X_train, y_train,
    validation_split=0.15,
    epochs=200,
    batch_size=64,
    callbacks=[es],
    verbose=2
)

# === EVALUATE ===
eval_res = model.evaluate(X_test, y_test, verbose=0)
print(f"Test loss (MSE), MAE: {eval_res}")

# === SAVE KERAS MODEL ===
h5_path = SAVE_DIR / "roadmap_generator.h5"
model.save(str(h5_path))
print("Saved Keras model to:", h5_path)

# === CONVERT TO TFLITE (float32) ===
converter = tf.lite.TFLiteConverter.from_keras_model(model)
tflite_model = converter.convert()
tflite_path = SAVE_DIR / "roadmap_generator.tflite"
with open(tflite_path, "wb") as f:
    f.write(tflite_model)
print("Saved TFLite model to:", tflite_path)

# === OPTIONAL: POST-TRAINING QUANTIZATION (reduce size & faster inference) ===
# Representative dataset generator for quantization
def representative_data_gen():
    for i in range(min(1000, X_train.shape[0])):
        yield [X_train[i : i+1].astype(np.float32)]

converter_q = tf.lite.TFLiteConverter.from_keras_model(model)
converter_q.optimizations = [tf.lite.Optimize.DEFAULT]
converter_q.representative_dataset = representative_data_gen
converter_q.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
# To use full integer quantization for input/output, uncomment:
# converter_q.inference_input_type = tf.uint8
# converter_q.inference_output_type = tf.uint8
tflite_quant_path = SAVE_DIR / "roadmap_generator_quant.tflite"
try:
    tflite_quant = converter_q.convert()
    with open(tflite_quant_path, "wb") as f:
        f.write(tflite_quant)
    print("Saved quantized TFLite model to:", tflite_quant_path)
except Exception as e:
    print("Quantization failed:", e)
