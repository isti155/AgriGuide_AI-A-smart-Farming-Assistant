import os
import math
import json
import random
from glob import glob
from pathlib import Path
import numpy as np
import tensorflow as tf
from tensorflow import keras
from tensorflow.keras import layers
from PIL import Image

DATASET_DIR = r"C:\Users\GIGABYTE\OneDrive\Desktop\AgriAIGuide\Datasets\Diseases_Datasets"
OUTPUT_DIR = "outputs"
IMAGE_SIZE = (224, 224)
BATCH_SIZE = 32
AUTOTUNE = tf.data.AUTOTUNE
SEED = 123
INITIAL_EPOCHS = 8
FINE_TUNE_EPOCHS = 12
FINE_TUNE_AT = 100
LEARNING_RATE = 1e-3
FINE_TUNE_LEARNING_RATE = 1e-5
VALIDATION_SPLIT = 0.15
TEST_SPLIT = 0.05

SHUFFLE_BUFFER_SIZE = 200

CACHE_TO_DISK = False
CACHE_FILENAME = os.path.join(OUTPUT_DIR, "tf_dataset_cache")

os.makedirs(OUTPUT_DIR, exist_ok=True)

gpus = tf.config.list_physical_devices("GPU")
if gpus:
    try:
        for g in gpus:
            tf.config.experimental.set_memory_growth(g, True)
        print("Enabled GPU memory growth for", len(gpus), "GPU(s).")
    except Exception as e:
        print("Could not set GPU memory growth:", e)

print("Loading dataset from:", DATASET_DIR)
train_ds = tf.keras.preprocessing.image_dataset_from_directory(
    DATASET_DIR,
    labels="inferred",
    label_mode="int",
    batch_size=BATCH_SIZE,
    image_size=IMAGE_SIZE,
    shuffle=True,
    seed=SEED,
    validation_split=VALIDATION_SPLIT + TEST_SPLIT,
    subset="training",
)

val_test_ds = tf.keras.preprocessing.image_dataset_from_directory(
    DATASET_DIR,
    labels="inferred",
    label_mode="int",
    batch_size=BATCH_SIZE,
    image_size=IMAGE_SIZE,
    shuffle=True,
    seed=SEED,
    validation_split=VALIDATION_SPLIT + TEST_SPLIT,
    subset="validation",
)

val_batches = int(
    math.ceil(
        (VALIDATION_SPLIT / (VALIDATION_SPLIT + TEST_SPLIT))
        * tf.data.experimental.cardinality(val_test_ds).numpy()
    )
)
val_ds = val_test_ds.take(val_batches)
test_ds = val_test_ds.skip(val_batches)

class_names = train_ds.class_names
num_classes = len(class_names)
print("Found classes (count={}):".format(num_classes), class_names)

def prepare(ds, shuffle=False, cache_to_disk=False, cache_file=None):

    if shuffle:
        ds = ds.shuffle(buffer_size=SHUFFLE_BUFFER_SIZE, seed=SEED)
    if cache_to_disk and cache_file:
        ds = ds.cache(cache_file)  # caches to disk file if provided

    ds = ds.prefetch(buffer_size=AUTOTUNE)
    return ds


train_ds = prepare(train_ds, shuffle=True, cache_to_disk=CACHE_TO_DISK, cache_file=CACHE_FILENAME)
val_ds = prepare(val_ds, shuffle=False, cache_to_disk=False)
test_ds = prepare(test_ds, shuffle=False, cache_to_disk=False)

data_augmentation = keras.Sequential(
    [
        layers.RandomFlip("horizontal"),
        layers.RandomRotation(0.08),
        layers.RandomZoom(0.08),
        layers.RandomContrast(0.08),
    ],
    name="data_augmentation",
)

preprocess_input = tf.keras.applications.mobilenet_v2.preprocess_input

base_model = tf.keras.applications.MobileNetV2(
    input_shape=IMAGE_SIZE + (3,), include_top=False, weights="imagenet"
)
base_model.trainable = False

inputs = keras.Input(shape=IMAGE_SIZE + (3,))
x = data_augmentation(inputs)
x = preprocess_input(x)
x = base_model(x, training=False)
x = layers.GlobalAveragePooling2D()(x)
x = layers.Dropout(0.3)(x)
outputs = layers.Dense(num_classes, activation="softmax")(x)

model = keras.Model(inputs, outputs)

model.compile(
    optimizer=keras.optimizers.Adam(learning_rate=LEARNING_RATE),
    loss="sparse_categorical_crossentropy",
    metrics=["accuracy"],
)

model.summary()

def count_images_from_folders(dataset_dir, classes):
    counts = {}
    for i, cls in enumerate(classes):
        folder = os.path.join(dataset_dir, cls)
        if not os.path.isdir(folder):
            counts[i] = 0
            continue
        n = 0
        for root, _, files in os.walk(folder):
            for f in files:
                if f.lower().endswith((".jpg", ".jpeg", ".png", ".bmp")):
                    n += 1
        counts[i] = n
    return counts


print("Counting examples per class (fast, from disk)...")
counts = count_images_from_folders(DATASET_DIR, class_names)
total = sum(counts.values())
print("Total images counted:", total)
print("Example per-class counts (first 10):", dict(list(counts.items())[:10]))

class_weight = {i: (total / (num_classes * counts.get(i, 1))) for i in range(num_classes)}

for k, v in class_weight.items():
    if v > 100:
        class_weight[k] = 100.0

print("Class weights (sample):", dict(list(class_weight.items())[:10]))

checkpoint_path = os.path.join(OUTPUT_DIR, "best_model.h5")
callbacks = [
    keras.callbacks.ModelCheckpoint(checkpoint_path, monitor="val_accuracy", save_best_only=True, verbose=1),
    keras.callbacks.EarlyStopping(monitor="val_accuracy", patience=6, restore_best_weights=True, verbose=1),
    keras.callbacks.ReduceLROnPlateau(monitor="val_loss", factor=0.5, patience=3, verbose=1),
]

print(">>> Starting training now...")

history = model.fit(
    train_ds,
    epochs=INITIAL_EPOCHS,
    validation_data=val_ds,
    callbacks=callbacks,
    class_weight=class_weight,
)

base_model.trainable = True
if FINE_TUNE_AT is not None and FINE_TUNE_AT > 0:
    for layer in base_model.layers[:-FINE_TUNE_AT]:
        layer.trainable = False

model.compile(
    optimizer=keras.optimizers.Adam(learning_rate=FINE_TUNE_LEARNING_RATE),
    loss="sparse_categorical_crossentropy",
    metrics=["accuracy"],
)

history_fine = model.fit(
    train_ds,
    epochs=INITIAL_EPOCHS + FINE_TUNE_EPOCHS,
    initial_epoch=history.epoch[-1] if hasattr(history, "epoch") and len(history.epoch) > 0 else 0,
    validation_data=val_ds,
    callbacks=callbacks,
    class_weight=class_weight,
)

test_loss, test_acc = model.evaluate(test_ds)
print(f"Test accuracy: {test_acc:.4f}")

final_keras_path = os.path.join(OUTPUT_DIR, "model_keras.h5")
model.save(final_keras_path)
print("Saved Keras model to:", final_keras_path)

labels_path = os.path.join(OUTPUT_DIR, "labels.json")
with open(labels_path, "w", encoding="utf-8") as f:
    json.dump(class_names, f, ensure_ascii=False, indent=2)
print("Saved labels to:", labels_path)

try:
    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    tflite_model = converter.convert()
    tflite_fp32_path = os.path.join(OUTPUT_DIR, "model_fp32.tflite")
    with open(tflite_fp32_path, "wb") as f:
        f.write(tflite_model)
    print("Saved TFLite float32 model to:", tflite_fp32_path)
except Exception as e:
    print("Failed to convert float32 TFLite:", e)
    tflite_fp32_path = None

try:
    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.target_spec.supported_types = [tf.float16]
    tflite_fp16_path = os.path.join(OUTPUT_DIR, "model_fp16.tflite")
    tflite_model_fp16 = converter.convert()
    with open(tflite_fp16_path, "wb") as f:
        f.write(tflite_model_fp16)
    print("Saved TFLite float16 model to:", tflite_fp16_path)
except Exception as e:
    print("Failed to convert float16 TFLite:", e)
    tflite_fp16_path = None

def representative_data_gen_disk(dataset_dir, classes, image_size=IMAGE_SIZE, samples=200):

    all_files = []
    for cls in classes:
        p = os.path.join(dataset_dir, cls)
        if os.path.isdir(p):
   
            all_files.extend(glob(os.path.join(p, "*.*")))
    if len(all_files) == 0:
        return
    random.shuffle(all_files)
    taken = 0
    for fp in all_files:
        if taken >= samples:
            break
        if not fp.lower().endswith((".jpg", ".jpeg", ".png", ".bmp")):
            continue
        try:
            img = Image.open(fp).convert("RGB").resize(image_size)
            arr = np.array(img).astype(np.float32)
            arr = tf.keras.applications.mobilenet_v2.preprocess_input(arr)
            arr = np.expand_dims(arr, axis=0)
            yield [arr]
            taken += 1
        except Exception:
            continue

try:
    if tflite_fp16_path is not None:
     
        converter = tf.lite.TFLiteConverter.from_keras_model(model)
        converter.optimizations = [tf.lite.Optimize.DEFAULT]
        rep_ds = lambda: representative_data_gen_disk(DATASET_DIR, class_names, IMAGE_SIZE, samples=200)
        converter.representative_dataset = rep_ds
        converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    
        converter.inference_input_type = tf.uint8
        converter.inference_output_type = tf.uint8

        tflite_int8 = converter.convert()
        tflite_int8_path = os.path.join(OUTPUT_DIR, "model_int8.tflite")
        with open(tflite_int8_path, "wb") as f:
            f.write(tflite_int8)
        print("Saved TFLite int8 model to:", tflite_int8_path)
    else:
        print("Skipping int8 conversion because base tflite conversion failed.")
        tflite_int8_path = None
except Exception as e:
    print("Integer quantization failed (may require modifications). Error:", e)
    tflite_int8_path = None

def predict_image_tflite(tflite_path, image_path, top_k=3):
    if not os.path.exists(tflite_path):
        raise FileNotFoundError(f"TFLite model not found: {tflite_path}")

    with open(labels_path, "r", encoding="utf-8") as f:
        labels = json.load(f)

    interpreter = tf.lite.Interpreter(model_path=tflite_path)
    interpreter.allocate_tensors()
    input_details = interpreter.get_input_details()
    output_details = interpreter.get_output_details()

  
    img = Image.open(image_path).convert("RGB").resize(IMAGE_SIZE)
    arr = np.array(img)

    if input_details[0]["dtype"] == np.uint8:
    
        input_data = np.expand_dims(arr.astype(np.uint8), axis=0)
    else:
      
        inp = tf.keras.applications.mobilenet_v2.preprocess_input(arr.astype(np.float32))
        input_data = np.expand_dims(inp, axis=0)

    interpreter.set_tensor(input_details[0]["index"], input_data)
    interpreter.invoke()
    output_data = interpreter.get_tensor(output_details[0]["index"])

    if output_details[0]["dtype"] == np.uint8:
        scale, zero_point = output_details[0]["quantization"]
        output_data = scale * (output_data.astype(np.float32) - zero_point)

    probs = tf.nn.softmax(output_data[0])
    top_indices = probs.numpy().argsort()[-top_k:][::-1]
    return [(labels[i], float(probs[i])) for i in top_indices]

sample_img = r"C:\Users\GIGABYTE\OneDrive\Desktop\tomato.png"

candidate_paths = [
    os.path.join(OUTPUT_DIR, "model_fp16.tflite"),
    os.path.join(OUTPUT_DIR, "model_fp32.tflite"),
    os.path.join(OUTPUT_DIR, "model_int8.tflite"),
]
chosen = None
for p in candidate_paths:
    if os.path.exists(p):
        chosen = p
        break

if chosen:
    try:
        print("Running sample inference with:", chosen)
        print(predict_image_tflite(chosen, sample_img))
    except Exception as e:
        print("Sample inference failed:", e)
else:
    print("No .tflite model found to run sample inference.")
