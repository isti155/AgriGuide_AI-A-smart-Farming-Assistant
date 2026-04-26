import os
import json
import numpy as np
import tensorflow as tf
from PIL import Image
import matplotlib.pyplot as plt

IMAGE_SIZE = (224, 224)

TFLITE_MODELS = [
    "model_fp32.tflite",
    "model_fp16.tflite",
    "model_int8.tflite"
]

LABELS_FILE = "labels.json"

with open(LABELS_FILE, "r", encoding="utf-8") as f:
    LABELS = json.load(f)

print("Loaded labels:", len(LABELS))


def load_and_preprocess(img_path, input_dtype):
    img = Image.open(img_path).convert("RGB")
    img = img.resize(IMAGE_SIZE)
    arr = np.array(img)

    if input_dtype == np.uint8:
        return np.expand_dims(arr.astype(np.uint8), axis=0)

    arr = arr.astype("float32") / 255.0
    return np.expand_dims(arr, axis=0)


def plot_probabilities(probs, labels):
    plt.figure(figsize=(12, 7))
    plt.bar(range(len(probs)), probs)
    plt.xticks(range(len(probs)), labels, rotation=90)
    plt.title("Model Probability Distribution")
    plt.xlabel("Classes")
    plt.ylabel("Softmax Probability")
    plt.tight_layout()
    plt.show()


def predict_tflite(model_path, image_path):
    print("\n==============================")
    print("Testing:", model_path)
    print("==============================")

    interpreter = tf.lite.Interpreter(model_path=model_path)
    interpreter.allocate_tensors()

    input_details = interpreter.get_input_details()
    output_details = interpreter.get_output_details()

    input_dtype = input_details[0]["dtype"]
    output_dtype = output_details[0]["dtype"]

    img_tensor = load_and_preprocess(image_path, input_dtype)

    interpreter.set_tensor(input_details[0]["index"], img_tensor)
    interpreter.invoke()

    output = interpreter.get_tensor(output_details[0]["index"])[0]

    if output_dtype == np.uint8:
        scale, zero_point = output_details[0]["quantization"]
        output = scale * (output.astype(np.float32) - zero_point)

    probs = tf.nn.softmax(output).numpy()

    top3 = probs.argsort()[-3:][::-1]

    print("\nTop Prediction:")
    print(f"{LABELS[top3[0]]} ({probs[top3[0]]:.4f})")

    print("\nTop 3 Predictions:")
    for idx in top3:
        print(f"- {LABELS[idx]}: {probs[idx]:.4f}")

    plot_probabilities(probs, LABELS)

if __name__ == "__main__":
    TEST_IMAGE = r"C:\Users\GIGABYTE\OneDrive\Desktop\soybean-leaf-disease.jpg.webp"

    for model in TFLITE_MODELS:
        if os.path.exists(model):
            predict_tflite(model, TEST_IMAGE)
        else:
            print(f"Skipping {model} (not found)")
