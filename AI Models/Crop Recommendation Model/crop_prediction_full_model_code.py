import pandas as pd
from sklearn.model_selection import train_test_split
from sklearn.ensemble import RandomForestRegressor
from sklearn.preprocessing import LabelEncoder, StandardScaler
from sklearn.metrics import mean_absolute_error, mean_squared_error
import joblib
import numpy as np

# Load the dataset
df = pd.read_csv(r"C:\Users\GIGABYTE\OneDrive\Desktop\AgriAIGuide\Datasets\crop_prediction_full_detailed_dataset.csv")

# Preprocessing the data
label_encoder = LabelEncoder()

# Encoding categorical columns
df['Soil Texture'] = label_encoder.fit_transform(df['Soil Texture'])
df['Irrigation Type'] = label_encoder.fit_transform(df['Irrigation Type'])
df['Disease Prediction'] = label_encoder.fit_transform(df['Disease Prediction'])
df['Roadmap Step 1'] = label_encoder.fit_transform(df['Roadmap Step 1'])
df['Roadmap Step 2'] = label_encoder.fit_transform(df['Roadmap Step 2'])
df['Roadmap Step 3'] = label_encoder.fit_transform(df['Roadmap Step 3'])

# Dropping non-numeric columns and setting the target variable
X = df.drop(columns=['Farm ID', 'Desired Crop', 'Recommended Crop 1', 'Recommended Crop 2', 
                     'Recommended Crop 3', 'Crop Rotation History'])
y = df['Suitability Score']

# Scaling numerical features
scaler = StandardScaler()
X_scaled = scaler.fit_transform(X)

# Splitting the dataset into training and testing sets (80% training, 20% testing)
X_train, X_test, y_train, y_test = train_test_split(X_scaled, y, test_size=0.2, random_state=42)

# Initialize and train the Random Forest Regressor model
rf_regressor = RandomForestRegressor(n_estimators=100, random_state=42)
rf_regressor.fit(X_train, y_train)

# Evaluating the model's performance on the test set
mae = mean_absolute_error(y_test, rf_regressor.predict(X_test))
mse = mean_squared_error(y_test, rf_regressor.predict(X_test))
r_squared = rf_regressor.score(X_test, y_test)  # R-squared

# Print evaluation metrics
print(f"Training completed successfully!")
print(f"Mean Absolute Error (MAE): {mae}")
print(f"Mean Squared Error (MSE): {mse}")
print(f"R-squared: {r_squared}")

# Verify the model by testing it with a random unseen value from the test set
random_index = np.random.randint(0, X_test.shape[0])  # Select a random index from the test set
random_test_input = X_test[random_index].reshape(1, -1)  # Reshaping the input for the model
actual_value = y_test.iloc[random_index]  # Actual value from the test set

# Make a prediction
predicted_value = rf_regressor.predict(random_test_input)

print(f"\nTesting with a random unseen value (index {random_index}):")
print(f"Actual Suitability Score: {actual_value}")
print(f"Predicted Suitability Score: {predicted_value[0]}")

# Saving the trained model using joblib (to avoid any binary compatibility issues)
joblib.dump(rf_regressor, 'crop_prediction_rf_model.joblib')
print("\nModel saved as 'crop_prediction_rf_model.joblib'")
