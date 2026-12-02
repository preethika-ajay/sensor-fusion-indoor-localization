# Smartphone-Based Indoor Localization

An indoor localization system that leverages smartphone sensors, Wi-Fi fingerprinting, machine learning, and probabilistic filtering to estimate and track a user's position in indoor environments.

## Overview

GPS-based positioning is often unreliable in indoor environments due to signal attenuation and multipath interference. This project explores alternative localization techniques using sensors readily available on smartphones, without requiring dedicated positioning hardware.

The system combines Wi-Fi Received Signal Strength Indicator (RSSI) measurements with accelerometer-based activity recognition and probabilistic state estimation to perform indoor localization.

## System Architecture

```mermaid
flowchart TD
    A[Smartphone Sensors] --> B[Wi-Fi RSSI]
    A --> C[Accelerometer]

    B --> D[Wi-Fi Fingerprinting]
    C --> E[Feature Extraction]

    E --> F[KNN Activity Classification]
    D --> G[Bayesian Localization]

    G --> H[Particle Filter]
    F --> H

    H --> I[Estimated Indoor Position]
```

## Key Features

- Smartphone-based sensor data acquisition
- Wi-Fi RSSI fingerprinting and radio map construction
- Accelerometer-based activity recognition
- K-Nearest Neighbors (KNN) classification
- Sequential Bayesian localization
- Particle filter-based position tracking
- Sensor data analysis and visualization

## Methodology

### 1. Sensor Data Acquisition

Wi-Fi RSSI and inertial sensor measurements are collected using the SimpleSensor Android application. The collected data is used for fingerprint database construction, activity classification, and localization.

### 2. Wi-Fi Fingerprinting

- Collection of RSSI measurements from surrounding wireless access points.
- Construction of a location-dependent Wi-Fi fingerprint database.
- Estimation of indoor position by comparing observed signal strengths against reference fingerprints.
- Analysis of signal strength variability across indoor locations.

### 3. Activity Recognition

Accelerometer measurements are used to distinguish between walking and stationary states.

- Sensor data preprocessing and feature extraction.
- Construction of seven-dimensional feature vectors.
- Activity classification using K-Nearest Neighbors (KNN).
- Performance evaluation using confusion matrices.

### 4. Bayesian Localization

A probabilistic localization approach that estimates the user's position by sequentially updating location probabilities based on Wi-Fi observations.

### 5. Particle Filter Localization

Particle filtering is employed to estimate and track the user's position under sensor and motion uncertainty.

The localization process involves:

1. Initialization of particles representing possible user positions.
2. Propagation of particles according to a motion model.
3. Particle weight updates based on sensor observations.
4. Resampling based on particle weights.
5. Estimation of the user's position from the particle distribution.

## Evaluation

The system is evaluated across multiple aspects of indoor localization:

- Activity recognition performance
- Wi-Fi fingerprint distinguishability
- Localization accuracy
- Sequential position estimation
- Particle filter convergence
